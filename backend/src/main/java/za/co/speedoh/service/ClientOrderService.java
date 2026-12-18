package za.co.speedoh.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import za.co.speedoh.dto.ClientOrderDetailResponse;
import za.co.speedoh.dto.ClientOrderResponse;
import za.co.speedoh.dto.CreateClientOrderRequest;
import za.co.speedoh.entity.DeliveryAddress;
import za.co.speedoh.entity.DeliveryStatus;
import za.co.speedoh.entity.DeliveryZone;
import za.co.speedoh.entity.Fee;
import za.co.speedoh.entity.Order;
import za.co.speedoh.entity.OrderImage;
import za.co.speedoh.entity.OrderPaymentStatus;
import za.co.speedoh.entity.OrderStop;
import za.co.speedoh.entity.PackageType;
import za.co.speedoh.entity.PackageTypePricing;
import za.co.speedoh.entity.PaymentMethod;
import za.co.speedoh.entity.User;
import za.co.speedoh.exceptions.InvalidBookingDateException;
import za.co.speedoh.exceptions.PricingUnavailableException;
import za.co.speedoh.exceptions.ResourceNotFoundException;
import za.co.speedoh.mapper.OrderMapper;
import za.co.speedoh.repository.DeliveryAddressRepository;
import za.co.speedoh.repository.DeliveryZoneRepository;
import za.co.speedoh.repository.FeeRepository;
import za.co.speedoh.repository.OrderImageRepository;
import za.co.speedoh.repository.OrderRepository;
import za.co.speedoh.repository.OrderStopRepository;
import za.co.speedoh.repository.PackageTypePricingRepository;
import za.co.speedoh.repository.PackageTypeRepository;
import za.co.speedoh.repository.PaymentMethodRepository;
import za.co.speedoh.repository.UserRepository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

@Service
public class ClientOrderService {

    private static final String CASH_ON_DELIVERY_SLUG = "cash-on-delivery";
    private static final BigDecimal ZERO_MONEY = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final PackageTypeRepository packageTypeRepository;
    private final DeliveryZoneRepository deliveryZoneRepository;
    private final PackageTypePricingRepository packageTypePricingRepository;
    private final PaymentMethodRepository paymentMethodRepository;
    private final FeeRepository feeRepository;
    private final DeliveryAddressRepository deliveryAddressRepository;
    private final OrderStopRepository orderStopRepository;
    private final OrderImageRepository orderImageRepository;
    private final OrderImageService orderImageService;

    public ClientOrderService(OrderRepository orderRepository,
                              UserRepository userRepository,
                              PackageTypeRepository packageTypeRepository,
                              DeliveryZoneRepository deliveryZoneRepository,
                              PackageTypePricingRepository packageTypePricingRepository,
                              PaymentMethodRepository paymentMethodRepository,
                              FeeRepository feeRepository,
                              DeliveryAddressRepository deliveryAddressRepository,
                              OrderStopRepository orderStopRepository,
                              OrderImageRepository orderImageRepository,
                              OrderImageService orderImageService) {
        this.orderRepository = orderRepository;
        this.userRepository = userRepository;
        this.packageTypeRepository = packageTypeRepository;
        this.deliveryZoneRepository = deliveryZoneRepository;
        this.packageTypePricingRepository = packageTypePricingRepository;
        this.paymentMethodRepository = paymentMethodRepository;
        this.feeRepository = feeRepository;
        this.deliveryAddressRepository = deliveryAddressRepository;
        this.orderStopRepository = orderStopRepository;
        this.orderImageRepository = orderImageRepository;
        this.orderImageService = orderImageService;
    }

    @Transactional
    public ClientOrderDetailResponse create(Long clientId,
                                           CreateClientOrderRequest request,
                                           List<MultipartFile> images) {
        var uploads = Objects.isNull(images) ? List.<MultipartFile>of() : images;
        orderImageService.validateUploads(uploads);
        var packageType = resolvePackageType(request.packageTypeId());
        var deliveryZone = resolveDeliveryZone(request.deliveryZoneId());
        var pricing = resolvePricing(deliveryZone.getId(), packageType.getId());
        validateBookingWindow(request, pricing);
        var paymentMethod = resolveCashOnDelivery();
        var client = resolveClient(clientId);
        var orderPricing = calculatePricing(pricing, request);
        var contactDetails = extractContactDetails(request);
        var order = buildOrder(
                request,
                orderPricing,
                packageType,
                paymentMethod,
                client
        );
        var savedOrder = orderRepository.saveAndFlush(order);
        var savedStops = persistStops(savedOrder, client, contactDetails);
        var imageUrls = orderImageService.store(savedOrder.getId(), savedOrder, uploads);
        return OrderMapper.toClientOrderDetailResponse(savedOrder, savedStops, imageUrls);
    }

    @Transactional(readOnly = true)
    public List<ClientOrderResponse> findHistory(Long clientId) {
        return orderRepository.findClientOrders(clientId)
                .stream()
                .map(OrderMapper::toClientOrderResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public ClientOrderDetailResponse findOrder(Long clientId, Long orderId) {
        var order = orderRepository.findDetailedByIdAndUserId(orderId, clientId)
                .orElseThrow(() -> new ResourceNotFoundException("Order", orderId));
        var stops = orderStopRepository.findByOrderId(orderId);
        var imageUrls = orderImageRepository.findByOrderIdOrderByIdAsc(orderId)
                .stream()
                .map(OrderImage::getUrl)
                .toList();
        return OrderMapper.toClientOrderDetailResponse(order, stops, imageUrls);
    }

    private PackageType resolvePackageType(Long packageTypeId) {
        return packageTypeRepository.findByIdAndActiveTrueAndDeletedAtIsNull(packageTypeId)
                .orElseThrow(() -> new ResourceNotFoundException("Package type", packageTypeId));
    }

    private DeliveryZone resolveDeliveryZone(Long deliveryZoneId) {
        return deliveryZoneRepository.findByIdAndActiveTrue(deliveryZoneId)
                .orElseThrow(() -> new ResourceNotFoundException("Delivery zone", deliveryZoneId));
    }

    private PackageTypePricing resolvePricing(Long deliveryZoneId, Long packageTypeId) {
        return packageTypePricingRepository
                .findFirstByDeliveryZone_IdAndPackageType_IdAndActiveTrueAndDeletedAtIsNullOrderByIdAsc(
                        deliveryZoneId,
                        packageTypeId
                )
                .orElseThrow(PricingUnavailableException::new);
    }

    private PaymentMethod resolveCashOnDelivery() {
        return paymentMethodRepository.findBySlugAndActiveTrueAndDeletedAtIsNull(CASH_ON_DELIVERY_SLUG)
                .orElseThrow(() -> new ResourceNotFoundException("Payment method", CASH_ON_DELIVERY_SLUG));
    }

    private User resolveClient(Long clientId) {
        return userRepository.findById(clientId)
                .orElseThrow(() -> new ResourceNotFoundException("User", clientId));
    }

    private void validateBookingWindow(CreateClientOrderRequest request, PackageTypePricing pricing) {
        var today = LocalDate.now();
        var maxBookingDays = Objects.isNull(pricing.getMaxBookingDays()) ? 0 : pricing.getMaxBookingDays();
        var latestPickupDate = today.plusDays(maxBookingDays);
        if (request.pickupDate().isBefore(today) || request.pickupDate().isAfter(latestPickupDate)) {
            throw new InvalidBookingDateException(
                    "Pickup date must be between " + today + " and " + latestPickupDate
            );
        }
    }

    private OrderPricing calculatePricing(PackageTypePricing pricing, CreateClientOrderRequest request) {
        var weightCharge = pricing.isPricePerKg()
                ? request.weight().multiply(pricing.getDistancePrice())
                : BigDecimal.ZERO;
        var subTotal = pricing.getBasePrice()
                .add(weightCharge)
                .setScale(2, RoundingMode.HALF_UP);
        var discount = ZERO_MONEY;
        var deliveryFee = pricing.getSizePrice()
                .setScale(2, RoundingMode.HALF_UP);
        var total = subTotal
                .add(deliveryFee)
                .subtract(discount)
                .setScale(2, RoundingMode.HALF_UP);
        var adminFeePercentage = feeRepository.findFirstByForAdminTrueAndActiveTrueAndDeletedAtIsNullOrderByIdAsc()
                .map(Fee::getValue)
                .orElse(BigDecimal.ZERO);
        var commission = total.multiply(adminFeePercentage)
                .divide(HUNDRED, 2, RoundingMode.HALF_UP);
        return new OrderPricing(
                subTotal,
                discount,
                deliveryFee,
                total,
                commission
        );
    }

    private ContactDetails extractContactDetails(CreateClientOrderRequest request) {
        return new ContactDetails(
                request.pickupContactName().trim(),
                request.pickupPhone().trim(),
                request.pickupAddress().trim(),
                trimToNull(request.pickupNote()).orElse(null),
                request.deliveryContactName().trim(),
                request.deliveryPhone().trim(),
                request.deliveryAddress().trim(),
                trimToNull(request.deliveryNote()).orElse(null)
        );
    }

    private Order buildOrder(CreateClientOrderRequest request,
                             OrderPricing orderPricing,
                             PackageType packageType,
                             PaymentMethod paymentMethod,
                             User client) {
        var order = new Order();
        order.setCode(String.format(Locale.ROOT, "SH%04d", orderRepository.nextOrderCodeValue()));
        order.setPaymentStatus(OrderPaymentStatus.PENDING);
        order.setDeliveryStatus(DeliveryStatus.PENDING);
        order.setSubTotal(orderPricing.subTotal());
        order.setDiscount(orderPricing.discount());
        order.setDeliveryFee(orderPricing.deliveryFee());
        order.setCommission(orderPricing.commission());
        order.setTotal(orderPricing.total());
        order.setPickupDate(request.pickupDate());
        order.setPickupTime(request.pickupTime());
        order.setDeliveryDate(request.deliveryDate());
        order.setDeliveryTime(request.deliveryTime());
        order.setPackageType(packageType);
        order.setWeight(request.weight());
        order.setWidth(request.width());
        order.setLength(request.length());
        order.setHeight(request.height());
        order.setPayer(true);
        order.setPaymentMethod(paymentMethod);
        order.setUser(client);
        order.setDriver(null);
        order.setNote(trimToNull(request.note()).orElse(null));
        order.setReason(null);
        order.setVerificationCode(null);
        order.setCompletedAt(null);
        return order;
    }

    private List<OrderStop> persistStops(Order order,
                                         User client,
                                         ContactDetails contactDetails) {
        var pickupDeliveryAddress = buildDeliveryAddress(
                client,
                contactDetails.pickupContactName(),
                contactDetails.pickupNote(),
                contactDetails.pickupAddress()
        );
        var deliveryDeliveryAddress = buildDeliveryAddress(
                client,
                contactDetails.deliveryContactName(),
                contactDetails.deliveryNote(),
                contactDetails.deliveryAddress()
        );
        var savedAddresses = deliveryAddressRepository.saveAllAndFlush(
                List.of(pickupDeliveryAddress, deliveryDeliveryAddress)
        );
        var savedPickupAddress = savedAddresses.get(0);
        var savedDeliveryAddress = savedAddresses.get(1);
        var pickupStop = buildOrderStop(
                order,
                savedPickupAddress,
                true,
                contactDetails.pickupContactName(),
                contactDetails.pickupPhone(),
                contactDetails.pickupNote()
        );
        var deliveryStop = buildOrderStop(
                order,
                savedDeliveryAddress,
                false,
                contactDetails.deliveryContactName(),
                contactDetails.deliveryPhone(),
                contactDetails.deliveryNote()
        );
        return orderStopRepository.saveAllAndFlush(List.of(pickupStop, deliveryStop));
    }

    private DeliveryAddress buildDeliveryAddress(User client,
                                                 String contactName,
                                                 String note,
                                                 String address) {
        var deliveryAddress = new DeliveryAddress();
        deliveryAddress.setName(contactName);
        deliveryAddress.setDescription(note);
        deliveryAddress.setAddress(address);
        deliveryAddress.setDefaultAddress(false);
        deliveryAddress.setUser(client);
        return deliveryAddress;
    }

    private OrderStop buildOrderStop(Order order,
                                     DeliveryAddress address,
                                     boolean first,
                                     String name,
                                     String phone,
                                     String note) {
        var orderStop = new OrderStop();
        orderStop.setFirst(first);
        orderStop.setPrice(ZERO_MONEY);
        orderStop.setOrder(order);
        orderStop.setStop(address);
        orderStop.setName(name);
        orderStop.setPhone(phone);
        orderStop.setNote(note);
        orderStop.setVerified(false);
        return orderStop;
    }

    private Optional<String> trimToNull(String value) {
        return Optional.ofNullable(value)
                .map(String::trim)
                .filter(trimmed -> !trimmed.isEmpty());
    }

    private record OrderPricing(
            BigDecimal subTotal,
            BigDecimal discount,
            BigDecimal deliveryFee,
            BigDecimal total,
            BigDecimal commission) {
    }

    private record ContactDetails(
            String pickupContactName,
            String pickupPhone,
            String pickupAddress,
            String pickupNote,
            String deliveryContactName,
            String deliveryPhone,
            String deliveryAddress,
            String deliveryNote) {
    }
}
