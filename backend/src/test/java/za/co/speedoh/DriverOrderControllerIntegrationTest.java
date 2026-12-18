package za.co.speedoh;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import za.co.speedoh.entity.DeliveryStatus;
import za.co.speedoh.entity.Order;
import za.co.speedoh.entity.OrderPaymentStatus;
import za.co.speedoh.repository.OrderRepository;
import za.co.speedoh.repository.PackageTypeRepository;
import za.co.speedoh.repository.PaymentMethodRepository;
import za.co.speedoh.repository.UserRepository;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@AutoConfigureMockMvc
@Transactional
class DriverOrderControllerIntegrationTest extends AbstractIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    private final MockMvc mockMvc;
    private final ObjectMapper objectMapper;
    private final JdbcTemplate jdbcTemplate;
    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final PackageTypeRepository packageTypeRepository;
    private final PaymentMethodRepository paymentMethodRepository;

    @Autowired
    DriverOrderControllerIntegrationTest(MockMvc mockMvc,
                                         ObjectMapper objectMapper,
                                         JdbcTemplate jdbcTemplate,
                                         OrderRepository orderRepository,
                                         UserRepository userRepository,
                                         PackageTypeRepository packageTypeRepository,
                                         PaymentMethodRepository paymentMethodRepository) {
        this.mockMvc = mockMvc;
        this.objectMapper = objectMapper;
        this.jdbcTemplate = jdbcTemplate;
        this.orderRepository = orderRepository;
        this.userRepository = userRepository;
        this.packageTypeRepository = packageTypeRepository;
        this.paymentMethodRepository = paymentMethodRepository;
    }

    @Test
    void driverSeesSeededAssignedOrderWithFullFields() throws Exception {
        var token = AuthTestSupport.loginAsDriver(mockMvc, objectMapper);
        var result = mockMvc.perform(get("/api/driver/orders")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(token)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(1))
                .andExpect(jsonPath("$[0].code").value("SH0001"))
                .andExpect(jsonPath("$[0].customerName").value("Naledi Khumalo"))
                .andExpect(jsonPath("$[0].customerPhone").value("+27831234504"))
                .andExpect(jsonPath("$[0].status").value("successful"))
                .andExpect(jsonPath("$[0].deliveryStatus").value("pending"))
                .andExpect(jsonPath("$[0].paymentMethodName").value("PayFast"))
                .andExpect(jsonPath("$[0].packageTypeName").value("Parcel"))
                .andExpect(jsonPath("$[0].total").value(295.00))
                .andExpect(jsonPath("$[0].weight").value(5.50))
                .andExpect(jsonPath("$[0].pickupDate").value("2026-02-02"))
                .andExpect(jsonPath("$[0].deliveryDate").value("2026-02-02"))
                .andExpect(jsonPath("$[0].note").value("Handle with care"))
                .andExpect(jsonPath("$[0].pickupStop.name").value("Naledi Khumalo"))
                .andExpect(jsonPath("$[0].pickupStop.phone").value("+27831234504"))
                .andExpect(jsonPath("$[0].pickupStop.address").value("27 Bree Street, Johannesburg, Gauteng, 2001"))
                .andExpect(jsonPath("$[0].pickupStop.note").value("Pickup from sender"))
                .andExpect(jsonPath("$[0].deliveryStop.name").value("James Naidoo"))
                .andExpect(jsonPath("$[0].deliveryStop.phone").value("+27831234505"))
                .andExpect(jsonPath("$[0].deliveryStop.address").value("45 Florida Road, Durban, KwaZulu-Natal, 4001"))
                .andExpect(jsonPath("$[0].deliveryStop.note").value("Call on arrival"))
                .andExpect(jsonPath("$[0].images").isArray())
                .andExpect(jsonPath("$[0].images.length()").value(0))
                .andExpect(jsonPath("$[0].completedAt").value(nullValue()))
                .andExpect(jsonPath("$[0].createdAt").exists())
                .andReturn();
        var order = objectMapper.readTree(result.getResponse().getContentAsString()).get(0);
        assertThat(LocalTime.parse(order.get("pickupTime").asText())).isEqualTo(LocalTime.of(9, 0));
        assertThat(LocalTime.parse(order.get("deliveryTime").asText())).isEqualTo(LocalTime.of(13, 30));
    }

    @Test
    void driverOrdersOrderPendingBeforeCompletedThenCreatedAtDescAndIdDesc() throws Exception {
        var orderFive = orderRepository.findById(5L).orElseThrow();
        orderFive.setDeliveryStatus(DeliveryStatus.COMPLETED);
        orderFive.setCompletedAt(LocalDateTime.of(2026, 4, 2, 10, 15, 0));
        orderRepository.saveAndFlush(orderFive);

        var pendingSameTime = LocalDateTime.of(2026, 3, 1, 10, 0, 0);
        var pendingOne = createOrderForDriver(
                "SH9001",
                6L,
                3L,
                pendingSameTime,
                "pending",
                DeliveryStatus.PENDING,
                null
        );
        var pendingTwo = createOrderForDriver(
                "SH9002",
                6L,
                3L,
                pendingSameTime,
                "pending",
                DeliveryStatus.PENDING,
                null
        );
        var completedLater = LocalDateTime.of(2026, 5, 2, 9, 0, 0);
        var completedOrder = createOrderForDriver(
                "SH9003",
                6L,
                3L,
                LocalDateTime.of(2026, 5, 1, 10, 0, 0),
                "successful",
                DeliveryStatus.COMPLETED,
                completedLater
        );

        var token = AuthTestSupport.login(
                mockMvc,
                objectMapper,
                "pieter.vandermerwe@speedoh.co.za",
                "Speedoh@123"
        );
        var result = mockMvc.perform(get("/api/driver/orders")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(5))
                .andReturn();
        var orders = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(orders.get(0).get("id").asLong()).isEqualTo(pendingTwo.getId());
        assertThat(orders.get(1).get("id").asLong()).isEqualTo(pendingOne.getId());
        assertThat(orders.get(2).get("id").asLong()).isEqualTo(2L);
        assertThat(orders.get(3).get("id").asLong()).isEqualTo(completedOrder.getId());
        assertThat(orders.get(4).get("id").asLong()).isEqualTo(5L);
        assertThat(orders.get(0).get("deliveryStatus").asText()).isEqualTo("pending");
        assertThat(orders.get(1).get("deliveryStatus").asText()).isEqualTo("pending");
        assertThat(orders.get(2).get("deliveryStatus").asText()).isEqualTo("pending");
        assertThat(orders.get(3).get("deliveryStatus").asText()).isEqualTo("completed");
        assertThat(orders.get(4).get("deliveryStatus").asText()).isEqualTo("completed");
        assertThat(LocalDateTime.parse(orders.get(3).get("completedAt").asText()))
                .isEqualTo(completedLater);
        assertThat(LocalDateTime.parse(orders.get(4).get("completedAt").asText()))
                .isEqualTo(LocalDateTime.of(2026, 4, 2, 10, 15, 0));
        assertThat(orders.get(0).get("completedAt").isNull()).isTrue();
        assertThat(orders.get(1).get("completedAt").isNull()).isTrue();
        assertThat(orders.get(2).get("completedAt").isNull()).isTrue();
    }

    @Test
    void driverOrdersExcludeCancelledSoftDeletedUnassignedAndOtherDrivers() throws Exception {
        var cancelledOrder = orderRepository.findById(2L).orElseThrow();
        cancelledOrder.setPaymentStatus(OrderPaymentStatus.CANCELLED);
        orderRepository.saveAndFlush(cancelledOrder);
        var deletedOrder = orderRepository.findById(5L).orElseThrow();
        deletedOrder.setDeletedAt(LocalDateTime.now());
        orderRepository.saveAndFlush(deletedOrder);
        var activeOrder = createOrderForDriver(
                "SH9004",
                6L,
                3L,
                LocalDateTime.now(),
                "pending",
                DeliveryStatus.PENDING,
                null
        );

        var driverThreeToken = AuthTestSupport.login(
                mockMvc,
                objectMapper,
                "pieter.vandermerwe@speedoh.co.za",
                "Speedoh@123"
        );
        var result = mockMvc.perform(get("/api/driver/orders")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(driverThreeToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andReturn();
        var orders = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(orders.get(0).get("id").asLong()).isEqualTo(activeOrder.getId());
        assertThat(orders.findValuesAsText("id"))
                .doesNotContain("2", "5", "1", "3", "4");

        var driverTwoToken = AuthTestSupport.loginAsDriver(mockMvc, objectMapper);
        mockMvc.perform(get("/api/driver/orders")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(driverTwoToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(1));
    }

    @Test
    void clientCreatedOrderAssignedByAdminAppearsWithStopsAndImages() throws Exception {
        var customerToken = AuthTestSupport.loginAsCustomer(mockMvc, objectMapper);
        var customerAuthorization = AuthTestSupport.bearer(customerToken);
        var today = LocalDate.now();
        var payload = new HashMap<String, Object>();
        payload.put("packageTypeId", 2L);
        payload.put("deliveryZoneId", 1L);
        payload.put("weight", new BigDecimal("5.50"));
        payload.put("pickupDate", today.toString());
        payload.put("pickupTime", "09:00");
        payload.put("pickupContactName", "Pickup Person");
        payload.put("pickupPhone", "+27830000001");
        payload.put("pickupAddress", "9 Pickup Way");
        payload.put("pickupNote", "Pickup stop note");
        payload.put("deliveryContactName", "Drop Person");
        payload.put("deliveryPhone", "+27830000002");
        payload.put("deliveryAddress", "10 Drop Way");
        payload.put("deliveryNote", "Drop stop note");
        payload.put("note", "Client note");
        var createResult = mockMvc.perform(
                        multipartOrder(payload, customerAuthorization))
                .andExpect(status().isCreated())
                .andReturn();
        var created = objectMapper.readTree(createResult.getResponse().getContentAsString());
        var orderId = created.get("id").asLong();
        var imageUrl = "http://localhost:9000/uploads/orders/" + orderId + "/client-image.jpg";
        jdbcTemplate.update(
                "INSERT INTO order_images (order_id, file_name, url, content_type, size_bytes, "
                        + "created_at, updated_at) VALUES (?, 'client-image.jpg', ?, 'image/jpeg', 42, NOW(), NOW())",
                orderId,
                imageUrl
        );

        var adminToken = AuthTestSupport.loginAsAdmin(mockMvc, objectMapper);
        var updatePayload = objectMapper.writeValueAsString(Map.of(
                "driverId", 2L,
                "status", "pending",
                "note", "Assigned by admin"
        ));
        mockMvc.perform(put("/api/orders/{id}", orderId)
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(adminToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updatePayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.driverId").value(2));

        var driverToken = AuthTestSupport.loginAsDriver(mockMvc, objectMapper);
        var result = mockMvc.perform(get("/api/driver/orders")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(driverToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andReturn();
        var orders = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(orders.get(0).get("id").asLong()).isEqualTo(orderId);
        var order = orders.get(0);
        assertThat(order.get("code").asText()).matches("SH\\d{4,}");
        assertThat(order.get("customerName").asText()).isEqualTo("Naledi Khumalo");
        assertThat(order.get("customerPhone").asText()).isEqualTo("+27831234504");
        assertThat(order.get("status").asText()).isEqualTo("pending");
        assertThat(order.get("deliveryStatus").asText()).isEqualTo("pending");
        assertThat(order.get("paymentMethodName").asText()).isEqualTo("Cash on Delivery");
        assertThat(order.get("packageTypeName").asText()).isEqualTo("Parcel");
        assertThat(order.get("total").decimalValue()).isEqualByComparingTo("113.00");
        assertThat(order.get("weight").decimalValue()).isEqualByComparingTo("5.50");
        assertThat(order.get("pickupDate").asText()).isEqualTo(today.toString());
        assertThat(LocalTime.parse(order.get("pickupTime").asText())).isEqualTo(LocalTime.of(9, 0));
        assertThat(order.get("deliveryDate").isNull()).isTrue();
        assertThat(order.get("deliveryTime").isNull()).isTrue();
        assertThat(order.get("note").asText()).isEqualTo("Assigned by admin");
        assertThat(order.get("pickupStop").get("name").asText()).isEqualTo("Pickup Person");
        assertThat(order.get("pickupStop").get("phone").asText()).isEqualTo("+27830000001");
        assertThat(order.get("pickupStop").get("address").asText()).isEqualTo("9 Pickup Way");
        assertThat(order.get("pickupStop").get("note").asText()).isEqualTo("Pickup stop note");
        assertThat(order.get("deliveryStop").get("name").asText()).isEqualTo("Drop Person");
        assertThat(order.get("deliveryStop").get("phone").asText()).isEqualTo("+27830000002");
        assertThat(order.get("deliveryStop").get("address").asText()).isEqualTo("10 Drop Way");
        assertThat(order.get("deliveryStop").get("note").asText()).isEqualTo("Drop stop note");
        assertThat(order.get("images").size()).isEqualTo(1);
        assertThat(order.get("images").get(0).asText()).isEqualTo(imageUrl);
        assertThat(order.get("completedAt").isNull()).isTrue();
        assertThat(order.get("createdAt").asText()).isNotBlank();
    }

    @Test
    void completeOrderSetsCompletedStatusAndTimestampKeepsPaymentStatus() throws Exception {
        var token = AuthTestSupport.loginAsDriver(mockMvc, objectMapper);
        var result = mockMvc.perform(post("/api/driver/orders/1/complete")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(token)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.code").value("SH0001"))
                .andExpect(jsonPath("$.status").value("successful"))
                .andExpect(jsonPath("$.deliveryStatus").value("completed"))
                .andExpect(jsonPath("$.completedAt").exists())
                .andExpect(jsonPath("$.pickupStop.name").value("Naledi Khumalo"))
                .andExpect(jsonPath("$.deliveryStop.name").value("James Naidoo"))
                .andExpect(jsonPath("$.images").isArray())
                .andReturn();
        var response = objectMapper.readTree(result.getResponse().getContentAsString());
        var completedAt = LocalDateTime.parse(response.get("completedAt").asText());

        var stored = jdbcTemplate.queryForMap(
                "SELECT delivery_status, completed_at, payment_status FROM orders WHERE id = 1"
        );
        assertThat(stored.get("delivery_status")).isEqualTo("completed");
        assertThat(((Timestamp) stored.get("completed_at")).toLocalDateTime())
                .isEqualTo(completedAt);
        assertThat(stored.get("payment_status")).isEqualTo("successful");

        mockMvc.perform(post("/api/driver/orders/1/complete")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(token)))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.detail").value("Order is already completed"));

        var storedAfterSecondAttempt = jdbcTemplate.queryForMap(
                "SELECT delivery_status, completed_at, payment_status FROM orders WHERE id = 1"
        );
        assertThat(storedAfterSecondAttempt.get("delivery_status")).isEqualTo("completed");
        assertThat(((Timestamp) storedAfterSecondAttempt.get("completed_at")).toLocalDateTime())
                .isEqualTo(completedAt);
        assertThat(storedAfterSecondAttempt.get("payment_status")).isEqualTo("successful");
    }

    @Test
    void completePendingPaymentOrderKeepsPaymentStatus() throws Exception {
        var token = AuthTestSupport.login(
                mockMvc,
                objectMapper,
                "pieter.vandermerwe@speedoh.co.za",
                "Speedoh@123"
        );
        mockMvc.perform(post("/api/driver/orders/2/complete")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(2))
                .andExpect(jsonPath("$.status").value("pending"))
                .andExpect(jsonPath("$.deliveryStatus").value("completed"))
                .andExpect(jsonPath("$.completedAt").exists());

        var stored = jdbcTemplate.queryForMap(
                "SELECT delivery_status, completed_at, payment_status FROM orders WHERE id = 2"
        );
        assertThat(stored.get("delivery_status")).isEqualTo("completed");
        assertThat(stored.get("completed_at")).isNotNull();
        assertThat(stored.get("payment_status")).isEqualTo("pending");
    }

    @Test
    void completeRejectsUnknownSoftDeletedUnassignedAndOtherDriverWith404() throws Exception {
        var driverTwoToken = AuthTestSupport.loginAsDriver(mockMvc, objectMapper);
        var authorization = AuthTestSupport.bearer(driverTwoToken);

        mockMvc.perform(post("/api/driver/orders/9999/complete")
                        .header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Order not found: 9999"));

        mockMvc.perform(post("/api/driver/orders/4/complete")
                        .header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Order not found: 4"));

        mockMvc.perform(post("/api/driver/orders/3/complete")
                        .header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Order not found: 3"));

        var orderOne = orderRepository.findById(1L).orElseThrow();
        orderOne.setDeletedAt(LocalDateTime.now());
        orderRepository.saveAndFlush(orderOne);
        mockMvc.perform(post("/api/driver/orders/1/complete")
                        .header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Order not found: 1"));
    }

    @Test
    void completeRejectsCancelledOrderWith409() throws Exception {
        var orderTwo = orderRepository.findById(2L).orElseThrow();
        orderTwo.setPaymentStatus(OrderPaymentStatus.CANCELLED);
        orderRepository.saveAndFlush(orderTwo);

        var token = AuthTestSupport.login(
                mockMvc,
                objectMapper,
                "pieter.vandermerwe@speedoh.co.za",
                "Speedoh@123"
        );
        mockMvc.perform(post("/api/driver/orders/2/complete")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(token)))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.detail").value("Cancelled orders cannot be completed"));

        var stored = jdbcTemplate.queryForMap(
                "SELECT delivery_status, completed_at FROM orders WHERE id = 2"
        );
        assertThat(stored.get("delivery_status")).isEqualTo("pending");
        assertThat(stored.get("completed_at")).isNull();
    }

    @Test
    void completeRejectsAlreadyCompletedOrderWith409() throws Exception {
        var completedAt = LocalDateTime.of(2026, 3, 1, 8, 0, 0);
        var orderTwo = orderRepository.findById(2L).orElseThrow();
        orderTwo.setDeliveryStatus(DeliveryStatus.COMPLETED);
        orderTwo.setCompletedAt(completedAt);
        orderRepository.saveAndFlush(orderTwo);

        var token = AuthTestSupport.login(
                mockMvc,
                objectMapper,
                "pieter.vandermerwe@speedoh.co.za",
                "Speedoh@123"
        );
        mockMvc.perform(post("/api/driver/orders/2/complete")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(token)))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.detail").value("Order is already completed"));

        var stored = jdbcTemplate.queryForMap(
                "SELECT delivery_status, completed_at FROM orders WHERE id = 2"
        );
        assertThat(stored.get("delivery_status")).isEqualTo("completed");
        assertThat(((Timestamp) stored.get("completed_at")).toLocalDateTime())
                .isEqualTo(completedAt);
    }

    @Test
    void completeRejectsMalformedIdWith400() throws Exception {
        var token = AuthTestSupport.loginAsDriver(mockMvc, objectMapper);
        mockMvc.perform(post("/api/driver/orders/abc/complete")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(token)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.detail").value("Malformed or invalid request"));
    }

    @Test
    void driverOrderEndpointsRequireDriverRole() throws Exception {
        var adminToken = AuthTestSupport.loginAsAdmin(mockMvc, objectMapper);
        var customerToken = AuthTestSupport.loginAsCustomer(mockMvc, objectMapper);

        mockMvc.perform(get("/api/driver/orders"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(jsonPath("$.title").value("Unauthorized"))
                .andExpect(jsonPath("$.detail").value("Authentication required"));
        mockMvc.perform(post("/api/driver/orders/1/complete"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(jsonPath("$.detail").value("Authentication required"));

        for (var token : List.of(adminToken, customerToken)) {
            var authorization = AuthTestSupport.bearer(token);
            mockMvc.perform(get("/api/driver/orders")
                            .header(HttpHeaders.AUTHORIZATION, authorization))
                    .andExpect(status().isForbidden())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.title").value("Forbidden"))
                    .andExpect(jsonPath("$.status").value(403))
                    .andExpect(jsonPath("$.detail").value("Access denied"));
            mockMvc.perform(post("/api/driver/orders/1/complete")
                            .header(HttpHeaders.AUTHORIZATION, authorization))
                    .andExpect(status().isForbidden())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.detail").value("Access denied"));
        }

        var stored = jdbcTemplate.queryForMap(
                "SELECT delivery_status, completed_at FROM orders WHERE id = 1"
        );
        assertThat(stored.get("delivery_status")).isEqualTo("pending");
        assertThat(stored.get("completed_at")).isNull();
    }

    private Order createOrderForDriver(String code,
                                       Long customerId,
                                       Long driverId,
                                       LocalDateTime createdAt,
                                       String paymentStatus,
                                       DeliveryStatus deliveryStatus,
                                       LocalDateTime completedAt) {
        var order = new Order();
        order.setCode(code);
        order.setPaymentStatus(OrderPaymentStatus.fromValue(paymentStatus));
        order.setDeliveryStatus(deliveryStatus);
        order.setCompletedAt(completedAt);
        order.setSubTotal(new BigDecimal("0.00"));
        order.setDiscount(new BigDecimal("0.00"));
        order.setDeliveryFee(new BigDecimal("0.00"));
        order.setCommission(new BigDecimal("0.00"));
        order.setTotal(new BigDecimal("0.00"));
        order.setWeight(BigDecimal.ZERO);
        order.setPayer(true);
        order.setUser(userRepository.findById(customerId).orElseThrow());
        order.setDriver(Objects.isNull(driverId) ? null : userRepository.findById(driverId).orElseThrow());
        order.setPackageType(packageTypeRepository.findById(2L).orElseThrow());
        order.setPaymentMethod(paymentMethodRepository.findById(1L).orElseThrow());
        order.setCreatedAt(createdAt);
        return orderRepository.saveAndFlush(order);
    }

    private MockHttpServletRequestBuilder multipartOrder(Map<String, Object> payload,
                                                         String authorization) throws Exception {
        var orderPart = new MockMultipartFile(
                "order",
                "",
                MediaType.APPLICATION_JSON_VALUE,
                objectMapper.writeValueAsString(payload).getBytes(StandardCharsets.UTF_8)
        );
        return multipart("/api/client/orders")
                .file(orderPart)
                .header(HttpHeaders.AUTHORIZATION, authorization);
    }
}
