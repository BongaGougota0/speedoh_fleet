package za.co.speedoh;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import za.co.speedoh.entity.DeliveryStatus;
import za.co.speedoh.entity.Fee;
import za.co.speedoh.entity.OrderPaymentStatus;
import za.co.speedoh.repository.DeliveryZoneRepository;
import za.co.speedoh.repository.FeeRepository;
import za.co.speedoh.repository.OrderRepository;
import za.co.speedoh.repository.PackageTypePricingRepository;
import za.co.speedoh.repository.PackageTypeRepository;
import za.co.speedoh.repository.PaymentMethodRepository;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@AutoConfigureMockMvc
@Transactional
class ClientOrderControllerIntegrationTest extends AbstractIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    private final MockMvc mockMvc;
    private final ObjectMapper objectMapper;
    private final JdbcTemplate jdbcTemplate;
    private final OrderRepository orderRepository;
    private final PackageTypeRepository packageTypeRepository;
    private final DeliveryZoneRepository deliveryZoneRepository;
    private final PackageTypePricingRepository packageTypePricingRepository;
    private final PaymentMethodRepository paymentMethodRepository;
    private final FeeRepository feeRepository;
    private String customerAuthorization;

    @Autowired
    ClientOrderControllerIntegrationTest(MockMvc mockMvc,
                                          ObjectMapper objectMapper,
                                          JdbcTemplate jdbcTemplate,
                                          OrderRepository orderRepository,
                                          PackageTypeRepository packageTypeRepository,
                                          DeliveryZoneRepository deliveryZoneRepository,
                                          PackageTypePricingRepository packageTypePricingRepository,
                                          PaymentMethodRepository paymentMethodRepository,
                                          FeeRepository feeRepository) {
        this.mockMvc = mockMvc;
        this.objectMapper = objectMapper;
        this.jdbcTemplate = jdbcTemplate;
        this.orderRepository = orderRepository;
        this.packageTypeRepository = packageTypeRepository;
        this.deliveryZoneRepository = deliveryZoneRepository;
        this.packageTypePricingRepository = packageTypePricingRepository;
        this.paymentMethodRepository = paymentMethodRepository;
        this.feeRepository = feeRepository;
    }

    @BeforeEach
    void authenticate() throws Exception {
        var token = AuthTestSupport.loginAsCustomer(mockMvc, objectMapper);
        customerAuthorization = AuthTestSupport.bearer(token);
    }

    @Test
    void createMinimalOrderPersistsRowsAndReturnsDetail() throws Exception {
        var today = LocalDate.now();
        var payload = validOrderPayload();
        payload.remove("width");
        payload.remove("length");
        payload.remove("height");
        payload.remove("deliveryDate");
        payload.remove("deliveryTime");

        var result = performCreate(payload)
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn();
        var json = objectMapper.readTree(result.getResponse().getContentAsString());
        var orderId = json.get("id").asLong();
        var code = json.get("code").asText();
        assertThat(orderId).isGreaterThan(5L);
        assertThat(code).matches("SH\\d{4,}");
        assertThat(Integer.parseInt(code.substring(2))).isGreaterThanOrEqualTo(6);
        assertThat(json.get("status").asText()).isEqualTo("pending");
        assertThat(json.get("deliveryStatus").asText()).isEqualTo("pending");
        assertThat(json.get("packageTypeId").asLong()).isEqualTo(2L);
        assertThat(json.get("packageTypeName").asText()).isEqualTo("Parcel");
        assertThat(json.get("paymentMethodName").asText()).isEqualTo("Cash on Delivery");
        assertThat(json.get("subTotal").decimalValue()).isEqualByComparingTo("103.00");
        assertThat(json.get("discount").decimalValue()).isEqualByComparingTo("0.00");
        assertThat(json.get("deliveryFee").decimalValue()).isEqualByComparingTo("10.00");
        assertThat(json.get("total").decimalValue()).isEqualByComparingTo("113.00");
        assertThat(json.get("pickupDate").asText()).isEqualTo(today.toString());
        assertThat(LocalTime.parse(json.get("pickupTime").asText())).isEqualTo(LocalTime.of(9, 0));
        assertThat(json.get("deliveryDate").isNull()).isTrue();
        assertThat(json.get("deliveryTime").isNull()).isTrue();
        assertThat(json.get("weight").decimalValue()).isEqualByComparingTo("5.50");
        assertThat(json.get("width").isNull()).isTrue();
        assertThat(json.get("length").isNull()).isTrue();
        assertThat(json.get("height").isNull()).isTrue();
        assertThat(json.get("payer").asBoolean()).isTrue();
        assertThat(json.get("note").asText()).isEqualTo("Order note");
        assertThat(json.get("pickupStop").get("name").asText()).isEqualTo("Sender Name");
        assertThat(json.get("pickupStop").get("phone").asText()).isEqualTo("+27831234567");
        assertThat(json.get("pickupStop").get("address").asText()).isEqualTo("1 Pickup Street, Johannesburg");
        assertThat(json.get("pickupStop").get("note").asText()).isEqualTo("Pickup note");
        assertThat(json.get("deliveryStop").get("name").asText()).isEqualTo("Receiver Name");
        assertThat(json.get("deliveryStop").get("phone").asText()).isEqualTo("+27831234568");
        assertThat(json.get("deliveryStop").get("address").asText()).isEqualTo("2 Delivery Road, Johannesburg");
        assertThat(json.get("deliveryStop").get("note").asText()).isEqualTo("Delivery note");
        assertThat(json.get("images").isArray()).isTrue();
        assertThat(json.get("images").size()).isZero();
        assertThat(json.get("completedAt").isNull()).isTrue();
        assertThat(json.get("createdAt").asText()).isNotBlank();
        assertThat(json.get("updatedAt").asText()).isNotBlank();

        var orderRow = jdbcTemplate.queryForMap(
                "SELECT code, payment_status, delivery_status, completed_at, note, reason, "
                        + "verification_code, sub_total, discount, delivery_fee, commission, total, "
                        + "pickup_date, pickup_time, delivery_date, delivery_time, package_type_id, "
                        + "weight, width, length, height, payer, payment_method_id, user_id, driver_id "
                        + "FROM orders WHERE id = ?",
                orderId
        );
        assertThat(orderRow.get("code")).isEqualTo(code);
        assertThat(orderRow.get("payment_status")).isEqualTo("pending");
        assertThat(orderRow.get("delivery_status")).isEqualTo("pending");
        assertThat(orderRow.get("completed_at")).isNull();
        assertThat(orderRow.get("note")).isEqualTo("Order note");
        assertThat(orderRow.get("reason")).isNull();
        assertThat(orderRow.get("verification_code")).isNull();
        assertThat((BigDecimal) orderRow.get("sub_total")).isEqualByComparingTo("103.00");
        assertThat((BigDecimal) orderRow.get("discount")).isEqualByComparingTo("0.00");
        assertThat((BigDecimal) orderRow.get("delivery_fee")).isEqualByComparingTo("10.00");
        assertThat((BigDecimal) orderRow.get("commission")).isEqualByComparingTo("16.95");
        assertThat((BigDecimal) orderRow.get("total")).isEqualByComparingTo("113.00");
        assertThat(orderRow.get("pickup_date").toString()).isEqualTo(today.toString());
        assertThat(LocalTime.parse(orderRow.get("pickup_time").toString()))
                .isEqualTo(LocalTime.of(9, 0));
        assertThat(orderRow.get("delivery_date")).isNull();
        assertThat(orderRow.get("delivery_time")).isNull();
        assertThat(((Number) orderRow.get("package_type_id")).longValue()).isEqualTo(2L);
        assertThat((BigDecimal) orderRow.get("weight")).isEqualByComparingTo("5.50");
        assertThat(orderRow.get("width")).isNull();
        assertThat(orderRow.get("length")).isNull();
        assertThat(orderRow.get("height")).isNull();
        assertThat(orderRow.get("payer")).isEqualTo(true);
        assertThat(((Number) orderRow.get("payment_method_id")).longValue()).isEqualTo(1L);
        assertThat(((Number) orderRow.get("user_id")).longValue()).isEqualTo(5L);
        assertThat(orderRow.get("driver_id")).isNull();

        var addresses = jdbcTemplate.queryForList(
                "SELECT id, name, description, address, latitude, longitude, city, state, country, "
                        + "is_default, user_id FROM delivery_addresses "
                        + "WHERE address IN (?, ?) ORDER BY id",
                "1 Pickup Street, Johannesburg",
                "2 Delivery Road, Johannesburg"
        );
        assertThat(addresses).hasSize(2);
        assertThat(addresses)
                .allSatisfy(row -> {
                    assertThat(row.get("latitude")).isNull();
                    assertThat(row.get("longitude")).isNull();
                    assertThat(row.get("city")).isNull();
                    assertThat(row.get("state")).isNull();
                    assertThat(row.get("country")).isNull();
                    assertThat(row.get("is_default")).isEqualTo(false);
                    assertThat(((Number) row.get("user_id")).longValue()).isEqualTo(5L);
                });
        var pickupAddressRow = addresses.stream()
                .filter(row -> "1 Pickup Street, Johannesburg".equals(row.get("address")))
                .findFirst()
                .orElseThrow();
        assertThat(pickupAddressRow.get("name")).isEqualTo("Sender Name");
        assertThat(pickupAddressRow.get("description")).isEqualTo("Pickup note");
        var deliveryAddressRow = addresses.stream()
                .filter(row -> "2 Delivery Road, Johannesburg".equals(row.get("address")))
                .findFirst()
                .orElseThrow();
        assertThat(deliveryAddressRow.get("name")).isEqualTo("Receiver Name");
        assertThat(deliveryAddressRow.get("description")).isEqualTo("Delivery note");

        var stops = jdbcTemplate.queryForList(
                "SELECT id, is_first, price, order_id, stop_id, name, phone, note, verified "
                        + "FROM order_stops WHERE order_id = ? ORDER BY id",
                orderId
        );
        assertThat(stops).hasSize(2);
        var pickupStopRow = stops.stream()
                .filter(row -> Boolean.TRUE.equals(row.get("is_first")))
                .findFirst()
                .orElseThrow();
        var deliveryStopRow = stops.stream()
                .filter(row -> Boolean.FALSE.equals(row.get("is_first")))
                .findFirst()
                .orElseThrow();
        assertThat((BigDecimal) pickupStopRow.get("price")).isEqualByComparingTo("0.00");
        assertThat(pickupStopRow.get("name")).isEqualTo("Sender Name");
        assertThat(pickupStopRow.get("phone")).isEqualTo("+27831234567");
        assertThat(pickupStopRow.get("note")).isEqualTo("Pickup note");
        assertThat(pickupStopRow.get("verified")).isEqualTo(false);
        assertThat(((Number) pickupStopRow.get("stop_id")).longValue())
                .isEqualTo(((Number) pickupAddressRow.get("id")).longValue());
        assertThat((BigDecimal) deliveryStopRow.get("price")).isEqualByComparingTo("0.00");
        assertThat(deliveryStopRow.get("name")).isEqualTo("Receiver Name");
        assertThat(deliveryStopRow.get("phone")).isEqualTo("+27831234568");
        assertThat(deliveryStopRow.get("note")).isEqualTo("Delivery note");
        assertThat(deliveryStopRow.get("verified")).isEqualTo(false);
        assertThat(((Number) deliveryStopRow.get("stop_id")).longValue())
                .isEqualTo(((Number) deliveryAddressRow.get("id")).longValue());
        assertThat(((Number) pickupStopRow.get("order_id")).longValue()).isEqualTo(orderId);
        assertThat(((Number) deliveryStopRow.get("order_id")).longValue()).isEqualTo(orderId);
    }

    @Test
    void createTrimsRequiredFieldsAndBlankOptionalNotesToNull() throws Exception {
        var payload = validOrderPayload();
        payload.put("pickupNote", "   ");
        payload.put("deliveryNote", "");
        payload.put("note", "   ");
        payload.put("pickupContactName", "  Sender Name  ");

        var json = createOrder(payload);
        assertThat(json.get("note").isNull()).isTrue();
        assertThat(json.get("pickupStop").get("note").isNull()).isTrue();
        assertThat(json.get("deliveryStop").get("note").isNull()).isTrue();

        var orderId = json.get("id").asLong();
        var orderRow = jdbcTemplate.queryForMap(
                "SELECT note FROM orders WHERE id = ?",
                orderId
        );
        assertThat(orderRow.get("note")).isNull();
        var addressRow = jdbcTemplate.queryForMap(
                "SELECT name, description FROM delivery_addresses WHERE address = ?",
                "1 Pickup Street, Johannesburg"
        );
        assertThat(addressRow.get("name")).isEqualTo("Sender Name");
        assertThat(addressRow.get("description")).isNull();
        var stopNotes = jdbcTemplate.queryForList(
                "SELECT note FROM order_stops WHERE order_id = ? ORDER BY id",
                orderId
        );
        assertThat(stopNotes).hasSize(2);
        assertThat(stopNotes).allSatisfy(row -> assertThat(row.get("note")).isNull());
    }

    @Test
    void createPersistsOptionalDimensions() throws Exception {
        var payload = validOrderPayload();
        payload.put("width", new BigDecimal("30.00"));
        payload.put("length", new BigDecimal("40.00"));
        payload.put("height", new BigDecimal("20.00"));

        var json = createOrder(payload);
        assertThat(json.get("width").decimalValue()).isEqualByComparingTo("30.00");
        assertThat(json.get("length").decimalValue()).isEqualByComparingTo("40.00");
        assertThat(json.get("height").decimalValue()).isEqualByComparingTo("20.00");

        var stored = jdbcTemplate.queryForMap(
                "SELECT width, length, height FROM orders WHERE id = ?",
                json.get("id").asLong()
        );
        assertThat((BigDecimal) stored.get("width")).isEqualByComparingTo("30.00");
        assertThat((BigDecimal) stored.get("length")).isEqualByComparingTo("40.00");
        assertThat((BigDecimal) stored.get("height")).isEqualByComparingTo("20.00");
    }

    @Test
    void createComputesPricingForDocumentsWithSmallWeight() throws Exception {
        var payload = validOrderPayload();
        payload.put("packageTypeId", 1L);
        payload.put("weight", new BigDecimal("0.01"));

        var json = createOrder(payload);
        assertThat(json.get("packageTypeName").asText()).isEqualTo("Documents / Envelope");
        assertThat(json.get("subTotal").decimalValue()).isEqualByComparingTo("45.05");
        assertThat(json.get("discount").decimalValue()).isEqualByComparingTo("0.00");
        assertThat(json.get("deliveryFee").decimalValue()).isEqualByComparingTo("5.00");
        assertThat(json.get("total").decimalValue()).isEqualByComparingTo("50.05");

        var commission = jdbcTemplate.queryForObject(
                "SELECT commission FROM orders WHERE id = ?",
                BigDecimal.class,
                json.get("id").asLong()
        );
        assertThat(commission).isEqualByComparingTo("7.51");
    }

    @Test
    void createSkipsWeightChargeWhenPricePerKgDisabled() throws Exception {
        var pricing = packageTypePricingRepository.findById(1L).orElseThrow();
        pricing.setPricePerKg(false);
        packageTypePricingRepository.saveAndFlush(pricing);

        var payload = validOrderPayload();
        payload.put("packageTypeId", 1L);
        payload.put("weight", new BigDecimal("10.00"));

        var json = createOrder(payload);
        assertThat(json.get("subTotal").decimalValue()).isEqualByComparingTo("45.00");
        assertThat(json.get("deliveryFee").decimalValue()).isEqualByComparingTo("5.00");
        assertThat(json.get("total").decimalValue()).isEqualByComparingTo("50.00");

        var commission = jdbcTemplate.queryForObject(
                "SELECT commission FROM orders WHERE id = ?",
                BigDecimal.class,
                json.get("id").asLong()
        );
        assertThat(commission).isEqualByComparingTo("7.50");
    }

    @Test
    void createUsesZeroCommissionWhenNoActiveAdminFee() throws Exception {
        var adminFee = feeRepository.findFirstByForAdminTrueAndActiveTrueAndDeletedAtIsNullOrderByIdAsc()
                .orElseThrow();
        adminFee.setActive(false);
        feeRepository.saveAndFlush(adminFee);

        var json = createOrder(validOrderPayload());
        assertThat(json.get("total").decimalValue()).isEqualByComparingTo("113.00");

        var commission = jdbcTemplate.queryForObject(
                "SELECT commission FROM orders WHERE id = ?",
                BigDecimal.class,
                json.get("id").asLong()
        );
        assertThat(commission).isEqualByComparingTo("0.00");
    }

    @Test
    void createUsesFirstActiveAdminFeeOrderedById() throws Exception {
        var extraFee = new Fee();
        extraFee.setName("Admin Commission Extra");
        extraFee.setValue(new BigDecimal("20.00"));
        extraFee.setPercentage(true);
        extraFee.setActive(true);
        extraFee.setForAdmin(true);
        feeRepository.saveAndFlush(extraFee);

        var firstOrder = createOrder(validOrderPayload());
        var firstCommission = jdbcTemplate.queryForObject(
                "SELECT commission FROM orders WHERE id = ?",
                BigDecimal.class,
                firstOrder.get("id").asLong()
        );
        assertThat(firstCommission).isEqualByComparingTo("16.95");

        var firstFee = feeRepository.findById(1L).orElseThrow();
        firstFee.setDeletedAt(LocalDateTime.now());
        feeRepository.saveAndFlush(firstFee);

        var secondOrder = createOrder(validOrderPayload());
        var secondCommission = jdbcTemplate.queryForObject(
                "SELECT commission FROM orders WHERE id = ?",
                BigDecimal.class,
                secondOrder.get("id").asLong()
        );
        assertThat(secondCommission).isEqualByComparingTo("22.60");
    }

    @Test
    void createAcceptsPickupAtWindowBoundary() throws Exception {
        var payload = validOrderPayload();
        payload.put("pickupDate", LocalDate.now().plusDays(7).toString());

        performCreate(payload)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.pickupDate").value(LocalDate.now().plusDays(7).toString()));

        var todayPayload = validOrderPayload();
        todayPayload.put("pickupDate", LocalDate.now().toString());
        performCreate(todayPayload)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.pickupDate").value(LocalDate.now().toString()));
    }

    @Test
    void createRejectsPickupOutsideBookingWindow() throws Exception {
        var today = LocalDate.now();
        var latest = today.plusDays(7);
        var expectedDetail = "Pickup date must be between " + today + " and " + latest;

        for (var pickupDate : List.of(today.minusDays(1), today.plusDays(8))) {
            var payload = validOrderPayload();
            payload.put("pickupDate", pickupDate.toString());
            var result = performCreate(payload)
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.title").value("Bad Request"))
                    .andExpect(jsonPath("$.status").value(400))
                    .andExpect(jsonPath("$.detail").value(expectedDetail))
                    .andReturn();
            assertNoInternals(result.getResponse().getContentAsString());
        }
    }

    @Test
    void createRespectsPricingMaxBookingDays() throws Exception {
        var pricing = packageTypePricingRepository.findById(2L).orElseThrow();
        pricing.setMaxBookingDays(3);
        packageTypePricingRepository.saveAndFlush(pricing);
        var today = LocalDate.now();

        var acceptedPayload = validOrderPayload();
        acceptedPayload.put("pickupDate", today.plusDays(3).toString());
        performCreate(acceptedPayload)
                .andExpect(status().isCreated());

        var rejectedPayload = validOrderPayload();
        rejectedPayload.put("pickupDate", today.plusDays(4).toString());
        performCreate(rejectedPayload)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.detail").value(
                        "Pickup date must be between " + today + " and " + today.plusDays(3)
                ));
    }

    @Test
    void createValidatesDeliveryScheduleCrossFields() throws Exception {
        var today = LocalDate.now();
        var sameDayPayload = validOrderPayload();
        sameDayPayload.put("pickupDate", today.toString());
        sameDayPayload.put("pickupTime", "09:00");
        sameDayPayload.put("deliveryDate", today.toString());
        sameDayPayload.put("deliveryTime", "10:00");
        performCreate(sameDayPayload)
                .andExpect(status().isCreated());

        var sameTimePayload = validOrderPayload();
        sameTimePayload.put("deliveryDate", today.toString());
        sameTimePayload.put("deliveryTime", "09:00");
        performCreate(sameTimePayload)
                .andExpect(status().isCreated());

        var nextDayPayload = validOrderPayload();
        nextDayPayload.put("pickupDate", today.toString());
        nextDayPayload.put("pickupTime", "09:00");
        nextDayPayload.put("deliveryDate", today.plusDays(1).toString());
        nextDayPayload.put("deliveryTime", "08:00");
        performCreate(nextDayPayload)
                .andExpect(status().isCreated());

        var noDeliveryTimePayload = validOrderPayload();
        noDeliveryTimePayload.put("deliveryDate", today.plusDays(1).toString());
        performCreate(noDeliveryTimePayload)
                .andExpect(status().isCreated());

        var timeWithoutDate = validOrderPayload();
        timeWithoutDate.put("deliveryTime", "10:00");
        assertValidationFailed(timeWithoutDate);

        var dateBeforePickup = validOrderPayload();
        dateBeforePickup.put("pickupDate", today.toString());
        dateBeforePickup.put("deliveryDate", today.minusDays(1).toString());
        assertValidationFailed(dateBeforePickup);

        var timeBeforePickup = validOrderPayload();
        timeBeforePickup.put("pickupDate", today.toString());
        timeBeforePickup.put("pickupTime", "09:00");
        timeBeforePickup.put("deliveryDate", today.toString());
        timeBeforePickup.put("deliveryTime", "08:59");
        assertValidationFailed(timeBeforePickup);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidCreatePayloads")
    void createRejectsInvalidPayloads(String scenario, Map<String, Object> payload) throws Exception {
        performCreate(payload)
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Validation failed"));
    }

    @Test
    void createRejectsUnknownPackageType() throws Exception {
        var payload = validOrderPayload();
        payload.put("packageTypeId", 9999L);
        performCreate(payload)
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Package type not found: 9999"));
    }

    @Test
    void createRejectsInactiveOrDeletedPackageType() throws Exception {
        var packageType = packageTypeRepository.findById(2L).orElseThrow();
        packageType.setActive(false);
        packageTypeRepository.saveAndFlush(packageType);
        performCreate(validOrderPayload())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Package type not found: 2"));

        packageType.setActive(true);
        packageType.setDeletedAt(LocalDateTime.now());
        packageTypeRepository.saveAndFlush(packageType);
        performCreate(validOrderPayload())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Package type not found: 2"));
    }

    @Test
    void createRejectsUnknownDeliveryZone() throws Exception {
        var payload = validOrderPayload();
        payload.put("deliveryZoneId", 9999L);
        performCreate(payload)
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Delivery zone not found: 9999"));
    }

    @Test
    void createRejectsInactiveDeliveryZone() throws Exception {
        var zone = deliveryZoneRepository.findById(1L).orElseThrow();
        zone.setActive(false);
        deliveryZoneRepository.saveAndFlush(zone);
        performCreate(validOrderPayload())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.detail").value("Delivery zone not found: 1"));
    }

    @Test
    void createRejectsUnavailablePricing() throws Exception {
        var pricing = packageTypePricingRepository.findById(2L).orElseThrow();
        pricing.setActive(false);
        packageTypePricingRepository.saveAndFlush(pricing);
        performCreate(validOrderPayload())
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value(
                        "No active pricing available for the selected delivery zone and package type"
                ));

        pricing.setActive(true);
        pricing.setDeletedAt(LocalDateTime.now());
        packageTypePricingRepository.saveAndFlush(pricing);
        performCreate(validOrderPayload())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(
                        "No active pricing available for the selected delivery zone and package type"
                ));
    }

    @Test
    void createRejectsMissingPaymentMethod() throws Exception {
        var paymentMethod = paymentMethodRepository.findById(1L).orElseThrow();
        paymentMethod.setActive(false);
        paymentMethodRepository.saveAndFlush(paymentMethod);
        performCreate(validOrderPayload())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.detail").value("Payment method not found: cash-on-delivery"));
    }

    @Test
    void createRejectsMalformedRequests() throws Exception {
        var image = new MockMultipartFile(
                "images",
                "photo.jpg",
                MediaType.IMAGE_JPEG_VALUE,
                new byte[]{1, 2, 3}
        );
        var missingOrderResult = mockMvc.perform(multipart("/api/client/orders")
                        .file(image)
                        .header(HttpHeaders.AUTHORIZATION, customerAuthorization))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Malformed or invalid request"))
                .andReturn();
        assertNoInternals(missingOrderResult.getResponse().getContentAsString());

        var invalidJsonResult = mockMvc.perform(
                        multipartCreateRaw("{not valid json", List.of(), customerAuthorization))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Malformed or invalid request"))
                .andReturn();
        assertNoInternals(invalidJsonResult.getResponse().getContentAsString());

        var invalidTypedJson = validOrderPayload();
        invalidTypedJson.put("pickupDate", "not-a-date");
        mockMvc.perform(multipartCreate(invalidTypedJson, List.of(), customerAuthorization))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Malformed or invalid request"));

        mockMvc.perform(post("/api/client/orders")
                        .header(HttpHeaders.AUTHORIZATION, customerAuthorization)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Malformed or invalid request"));
    }

    @Test
    void findHistoryReturnsOwnOrdersNewestFirstIncludingCancelledAndCompleted() throws Exception {
        var cancelledOrder = orderRepository.findById(5L).orElseThrow();
        cancelledOrder.setPaymentStatus(OrderPaymentStatus.CANCELLED);
        orderRepository.saveAndFlush(cancelledOrder);

        var completedAt = LocalDateTime.of(2026, 2, 3, 14, 30, 0);
        var completedOrder = orderRepository.findById(1L).orElseThrow();
        completedOrder.setDeliveryStatus(DeliveryStatus.COMPLETED);
        completedOrder.setCompletedAt(completedAt);
        orderRepository.saveAndFlush(completedOrder);

        var createdOrder = createOrder(validOrderPayload());
        var createdId = createdOrder.get("id").asLong();

        var result = mockMvc.perform(get("/api/client/orders")
                        .header(HttpHeaders.AUTHORIZATION, customerAuthorization))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn();
        var orders = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(orders.isArray()).isTrue();
        assertThat(orders.size()).isEqualTo(4);
        var nodes = new ArrayList<JsonNode>();
        orders.forEach(nodes::add);
        assertThat(nodes.stream()
                .map(node -> node.get("id").asLong())
                .toList())
                .containsExactly(createdId, 5L, 3L, 1L);
        assertThat(nodes.stream()
                .map(node -> node.get("code").asText())
                .toList())
                .containsExactly(createdOrder.get("code").asText(), "SH0005", "SH0003", "SH0001");
        assertThat(nodes.stream()
                .map(node -> node.get("status").asText())
                .toList())
                .containsExactly("pending", "cancelled", "review", "successful");
        assertThat(nodes.stream()
                .map(node -> node.get("deliveryStatus").asText())
                .toList())
                .containsExactly("pending", "pending", "pending", "completed");
        var completedNode = nodes.get(3);
        assertThat(LocalDateTime.parse(completedNode.get("completedAt").asText()))
                .isEqualTo(completedAt);
        var pendingNode = nodes.get(0);
        assertThat(pendingNode.get("completedAt").isNull()).isTrue();
        assertThat(pendingNode.get("total").decimalValue()).isEqualByComparingTo("113.00");
        assertThat(pendingNode.get("packageTypeName").asText()).isEqualTo("Parcel");
        assertThat(pendingNode.get("pickupDate").asText()).isEqualTo(LocalDate.now().toString());
        assertThat(pendingNode.get("createdAt").asText()).isNotBlank();
        assertThat(nodes)
                .allSatisfy(node -> assertThat(node.size()).isEqualTo(12));
    }

    @Test
    void findHistoryExcludesOtherCustomersAndSoftDeletedOrders() throws Exception {
        var jamesToken = AuthTestSupport.login(
                mockMvc,
                objectMapper,
                "james.naidoo@example.co.za",
                "Speedoh@123"
        );
        var jamesAuthorization = AuthTestSupport.bearer(jamesToken);

        var result = mockMvc.perform(get("/api/client/orders")
                        .header(HttpHeaders.AUTHORIZATION, jamesAuthorization))
                .andExpect(status().isOk())
                .andReturn();
        var orders = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(orders.size()).isEqualTo(2);
        assertThat(orders.get(0).get("id").asLong()).isEqualTo(4L);
        assertThat(orders.get(1).get("id").asLong()).isEqualTo(2L);

        var orderFour = orderRepository.findById(4L).orElseThrow();
        orderFour.setDeletedAt(LocalDateTime.now());
        orderRepository.saveAndFlush(orderFour);
        result = mockMvc.perform(get("/api/client/orders")
                        .header(HttpHeaders.AUTHORIZATION, jamesAuthorization))
                .andExpect(status().isOk())
                .andReturn();
        orders = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(orders.size()).isEqualTo(1);
        assertThat(orders.get(0).get("id").asLong()).isEqualTo(2L);

        var orderTwo = orderRepository.findById(2L).orElseThrow();
        orderTwo.setDeletedAt(LocalDateTime.now());
        orderRepository.saveAndFlush(orderTwo);
        result = mockMvc.perform(get("/api/client/orders")
                        .header(HttpHeaders.AUTHORIZATION, jamesAuthorization))
                .andExpect(status().isOk())
                .andReturn();
        orders = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(orders.isArray()).isTrue();
        assertThat(orders.size()).isZero();
    }

    @Test
    void findOrderReturnsFullDetailForOwnSeededOrder() throws Exception {
        var result = mockMvc.perform(get("/api/client/orders/1")
                        .header(HttpHeaders.AUTHORIZATION, customerAuthorization))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.code").value("SH0001"))
                .andExpect(jsonPath("$.status").value("successful"))
                .andExpect(jsonPath("$.deliveryStatus").value("pending"))
                .andExpect(jsonPath("$.packageTypeId").value(2))
                .andExpect(jsonPath("$.packageTypeName").value("Parcel"))
                .andExpect(jsonPath("$.paymentMethodName").value("PayFast"))
                .andExpect(jsonPath("$.subTotal").value(250.00))
                .andExpect(jsonPath("$.discount").value(0.00))
                .andExpect(jsonPath("$.deliveryFee").value(45.00))
                .andExpect(jsonPath("$.total").value(295.00))
                .andExpect(jsonPath("$.pickupDate").value("2026-02-02"))
                .andExpect(jsonPath("$.deliveryDate").value("2026-02-02"))
                .andExpect(jsonPath("$.weight").value(5.50))
                .andExpect(jsonPath("$.width").value(30.00))
                .andExpect(jsonPath("$.length").value(40.00))
                .andExpect(jsonPath("$.height").value(20.00))
                .andExpect(jsonPath("$.payer").value(true))
                .andExpect(jsonPath("$.note").value("Handle with care"))
                .andExpect(jsonPath("$.pickupStop.name").value("Naledi Khumalo"))
                .andExpect(jsonPath("$.pickupStop.phone").value("+27831234504"))
                .andExpect(jsonPath("$.pickupStop.address").value("27 Bree Street, Johannesburg, Gauteng, 2001"))
                .andExpect(jsonPath("$.pickupStop.note").value("Pickup from sender"))
                .andExpect(jsonPath("$.deliveryStop.name").value("James Naidoo"))
                .andExpect(jsonPath("$.deliveryStop.phone").value("+27831234505"))
                .andExpect(jsonPath("$.deliveryStop.address").value("45 Florida Road, Durban, KwaZulu-Natal, 4001"))
                .andExpect(jsonPath("$.deliveryStop.note").value("Call on arrival"))
                .andExpect(jsonPath("$.images").isArray())
                .andExpect(jsonPath("$.images.length()").value(0))
                .andExpect(jsonPath("$.completedAt").value(nullValue()))
                .andExpect(jsonPath("$.createdAt").exists())
                .andExpect(jsonPath("$.updatedAt").exists())
                .andReturn();
        var body = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(LocalTime.parse(body.get("pickupTime").asText())).isEqualTo(LocalTime.of(9, 0));
        assertThat(LocalTime.parse(body.get("deliveryTime").asText())).isEqualTo(LocalTime.of(13, 30));
    }

    @Test
    void findOrderReturnsClientCreatedOrderDetail() throws Exception {
        var payload = validOrderPayload();
        var created = createOrder(payload);
        var orderId = created.get("id").asLong();

        mockMvc.perform(get("/api/client/orders/{id}", orderId)
                        .header(HttpHeaders.AUTHORIZATION, customerAuthorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(orderId))
                .andExpect(jsonPath("$.code").value(created.get("code").asText()))
                .andExpect(jsonPath("$.status").value("pending"))
                .andExpect(jsonPath("$.deliveryStatus").value("pending"))
                .andExpect(jsonPath("$.paymentMethodName").value("Cash on Delivery"))
                .andExpect(jsonPath("$.note").value("Order note"))
                .andExpect(jsonPath("$.pickupStop.name").value("Sender Name"))
                .andExpect(jsonPath("$.pickupStop.address").value("1 Pickup Street, Johannesburg"))
                .andExpect(jsonPath("$.pickupStop.note").value("Pickup note"))
                .andExpect(jsonPath("$.deliveryStop.name").value("Receiver Name"))
                .andExpect(jsonPath("$.deliveryStop.address").value("2 Delivery Road, Johannesburg"))
                .andExpect(jsonPath("$.deliveryStop.note").value("Delivery note"))
                .andExpect(jsonPath("$.images").isArray())
                .andExpect(jsonPath("$.images.length()").value(0))
                .andExpect(jsonPath("$.completedAt").value(nullValue()))
                .andExpect(jsonPath("$.createdAt").exists())
                .andExpect(jsonPath("$.updatedAt").exists());
    }

    @Test
    void findOrderHidesOtherCustomersDeletedAndUnknownOrders() throws Exception {
        mockMvc.perform(get("/api/client/orders/2")
                        .header(HttpHeaders.AUTHORIZATION, customerAuthorization))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Order not found: 2"));

        mockMvc.perform(get("/api/client/orders/9999")
                        .header(HttpHeaders.AUTHORIZATION, customerAuthorization))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Order not found: 9999"));

        var orderOne = orderRepository.findById(1L).orElseThrow();
        orderOne.setDeletedAt(LocalDateTime.now());
        orderRepository.saveAndFlush(orderOne);
        mockMvc.perform(get("/api/client/orders/1")
                        .header(HttpHeaders.AUTHORIZATION, customerAuthorization))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Order not found: 1"));

        var jamesToken = AuthTestSupport.login(
                mockMvc,
                objectMapper,
                "james.naidoo@example.co.za",
                "Speedoh@123"
        );
        mockMvc.perform(get("/api/client/orders/1")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(jamesToken)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Order not found: 1"));

        mockMvc.perform(get("/api/client/orders/2")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(jamesToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(2));
    }

    @Test
    void findOrderRejectsMalformedId() throws Exception {
        mockMvc.perform(get("/api/client/orders/abc")
                        .header(HttpHeaders.AUTHORIZATION, customerAuthorization))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.detail").value("Malformed or invalid request"));
    }

    @Test
    void createUsesAuthenticatedCustomerNotClientSuppliedUserId() throws Exception {
        var payload = validOrderPayload();
        payload.put("userId", 6L);
        payload.put("customerId", 6L);

        var json = createOrder(payload);
        var storedUserId = jdbcTemplate.queryForObject(
                "SELECT user_id FROM orders WHERE id = ?",
                Long.class,
                json.get("id").asLong()
        );
        assertThat(storedUserId).isEqualTo(5L);
    }

    @Test
    void clientOrderEndpointsRequireAuthentication() throws Exception {
        var payload = validOrderPayload();
        var requests = List.of(
                multipartCreate(payload, List.of(), null),
                get("/api/client/orders"),
                get("/api/client/orders/1")
        );
        for (var request : requests) {
            mockMvc.perform(request)
                    .andExpect(status().isUnauthorized())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                    .andExpect(jsonPath("$.title").value("Unauthorized"))
                    .andExpect(jsonPath("$.status").value(401))
                    .andExpect(jsonPath("$.detail").value("Authentication required"));
        }
    }

    @Test
    void clientOrderEndpointsForbidDriverAndAdmin() throws Exception {
        var driverToken = AuthTestSupport.loginAsDriver(mockMvc, objectMapper);
        var adminToken = AuthTestSupport.loginAsAdmin(mockMvc, objectMapper);
        var payload = validOrderPayload();
        for (var token : List.of(driverToken, adminToken)) {
            var authorization = AuthTestSupport.bearer(token);
            var requests = List.of(
                    multipartCreate(payload, List.of(), authorization),
                    get("/api/client/orders").header(HttpHeaders.AUTHORIZATION, authorization),
                    get("/api/client/orders/1").header(HttpHeaders.AUTHORIZATION, authorization)
            );
            for (var request : requests) {
                mockMvc.perform(request)
                        .andExpect(status().isForbidden())
                        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                        .andExpect(jsonPath("$.title").value("Forbidden"))
                        .andExpect(jsonPath("$.status").value(403))
                        .andExpect(jsonPath("$.detail").value("Access denied"));
            }
        }
    }

    private ResultActions performCreate(Map<String, Object> payload) throws Exception {
        return mockMvc.perform(multipartCreate(payload, List.of(), customerAuthorization));
    }

    private JsonNode createOrder(Map<String, Object> payload) throws Exception {
        var result = performCreate(payload)
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private void assertValidationFailed(Map<String, Object> payload) throws Exception {
        performCreate(payload)
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Validation failed"));
    }

    private MockMultipartHttpServletRequestBuilder multipartCreate(Map<String, Object> payload,
                                                                   List<MockMultipartFile> images,
                                                                   String authorization) throws Exception {
        return multipartCreateRaw(objectMapper.writeValueAsString(payload), images, authorization);
    }

    private MockMultipartHttpServletRequestBuilder multipartCreateRaw(String orderJson,
                                                                      List<MockMultipartFile> images,
                                                                      String authorization) {
        var orderPart = new MockMultipartFile(
                "order",
                "",
                MediaType.APPLICATION_JSON_VALUE,
                orderJson.getBytes(StandardCharsets.UTF_8)
        );
        var builder = multipart("/api/client/orders").file(orderPart);
        for (var image : images) {
            builder.file(image);
        }
        if (Objects.nonNull(authorization)) {
            builder.header(HttpHeaders.AUTHORIZATION, authorization);
        }
        return builder;
    }

    private void assertNoInternals(String body) {
        assertThat(body)
                .doesNotContain("Exception")
                .doesNotContain("java.")
                .doesNotContain("org.springframework")
                .doesNotContain("za.co.speedoh")
                .doesNotContain("SQL")
                .doesNotContain("select ")
                .doesNotContain("insert ")
                .doesNotContain("stack");
    }

    private static Map<String, Object> validOrderPayload() {
        var payload = new HashMap<String, Object>();
        payload.put("packageTypeId", 2L);
        payload.put("deliveryZoneId", 1L);
        payload.put("weight", new BigDecimal("5.50"));
        payload.put("pickupDate", LocalDate.now().toString());
        payload.put("pickupTime", "09:00");
        payload.put("pickupContactName", "  Sender Name  ");
        payload.put("pickupPhone", "  +27831234567  ");
        payload.put("pickupAddress", "  1 Pickup Street, Johannesburg  ");
        payload.put("pickupNote", "  Pickup note  ");
        payload.put("deliveryContactName", "  Receiver Name  ");
        payload.put("deliveryPhone", "  +27831234568  ");
        payload.put("deliveryAddress", "  2 Delivery Road, Johannesburg  ");
        payload.put("deliveryNote", "  Delivery note  ");
        payload.put("note", "  Order note  ");
        return payload;
    }

    private static Stream<Arguments> invalidCreatePayloads() {
        return Stream.of(
                invalid("missing packageTypeId", payload -> payload.remove("packageTypeId")),
                invalid("missing deliveryZoneId", payload -> payload.remove("deliveryZoneId")),
                invalid("missing weight", payload -> payload.remove("weight")),
                invalid("zero weight", payload -> payload.put("weight", new BigDecimal("0.00"))),
                invalid("negative weight", payload -> payload.put("weight", new BigDecimal("-1.00"))),
                invalid("weight too many decimals", payload -> payload.put("weight", new BigDecimal("1.001"))),
                invalid("weight too many integer digits", payload -> payload.put("weight", new BigDecimal("123456789.00"))),
                invalid("zero width", payload -> payload.put("width", new BigDecimal("0.00"))),
                invalid("negative length", payload -> payload.put("length", new BigDecimal("-2.00"))),
                invalid("height too many decimals", payload -> payload.put("height", new BigDecimal("1.001"))),
                invalid("missing pickupDate", payload -> payload.remove("pickupDate")),
                invalid("missing pickupTime", payload -> payload.remove("pickupTime")),
                invalid("blank pickupContactName", payload -> payload.put("pickupContactName", "   ")),
                invalid("blank pickupPhone", payload -> payload.put("pickupPhone", "   ")),
                invalid("blank pickupAddress", payload -> payload.put("pickupAddress", "   ")),
                invalid("blank deliveryContactName", payload -> payload.put("deliveryContactName", "   ")),
                invalid("blank deliveryPhone", payload -> payload.put("deliveryPhone", "   ")),
                invalid("blank deliveryAddress", payload -> payload.put("deliveryAddress", "   ")),
                invalid("pickupContactName too long", payload -> payload.put("pickupContactName", "a".repeat(192))),
                invalid("pickupNote too long", payload -> payload.put("pickupNote", "a".repeat(192))),
                invalid("deliveryNote too long", payload -> payload.put("deliveryNote", "a".repeat(192))),
                invalid("note too long", payload -> payload.put("note", "a".repeat(192)))
        );
    }

    private static Arguments invalid(String scenario, Consumer<Map<String, Object>> mutator) {
        var payload = validOrderPayload();
        mutator.accept(payload);
        return Arguments.of(scenario, payload);
    }
}
