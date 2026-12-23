package za.co.speedoh;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import za.co.speedoh.entity.DeliveryStatus;
import za.co.speedoh.entity.OrderPaymentStatus;
import za.co.speedoh.repository.OrderRepository;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@AutoConfigureMockMvc
@Transactional
class OrderControllerIntegrationTest extends AbstractIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    private final MockMvc mockMvc;
    private final ObjectMapper objectMapper;
    private final OrderRepository orderRepository;
    private final JdbcTemplate jdbcTemplate;
    private String authorization;

    @Autowired
    OrderControllerIntegrationTest(MockMvc mockMvc,
                                   ObjectMapper objectMapper,
                                   OrderRepository orderRepository,
                                   JdbcTemplate jdbcTemplate) {
        this.mockMvc = mockMvc;
        this.objectMapper = objectMapper;
        this.orderRepository = orderRepository;
        this.jdbcTemplate = jdbcTemplate;
    }

    @BeforeEach
    void authenticate() throws Exception {
        authorization = AuthTestSupport.bearer(AuthTestSupport.loginAsAdmin(mockMvc, objectMapper));
    }

    @Test
    void listOrdersDefaultsNewestFirst() throws Exception {
        getOrders(get("/api/orders"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.content.length()").value(5))
                .andExpect(jsonPath("$.content[0].id").value(5))
                .andExpect(jsonPath("$.content[1].id").value(4))
                .andExpect(jsonPath("$.content[2].id").value(3))
                .andExpect(jsonPath("$.content[3].id").value(2))
                .andExpect(jsonPath("$.content[4].id").value(1))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.totalElements").value(5))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.content[0].code").value("SH0005"))
                .andExpect(jsonPath("$.content[0].customerName").value("Naledi Khumalo"))
                .andExpect(jsonPath("$.content[0].status").value("successful"))
                .andExpect(jsonPath("$.content[0].total").value(1350.00))
                .andExpect(jsonPath("$.content[0].paymentMethodName").value("EFT / Bank Transfer"))
                .andExpect(jsonPath("$.content[0].createdAt").exists())
                .andExpect(jsonPath("$.content[0].subTotal").doesNotExist())
                .andExpect(jsonPath("$.content[0].note").doesNotExist())
                .andExpect(jsonPath("$.content[0].paymentStatus").doesNotExist())
                .andExpect(jsonPath("$.content[0].discount").doesNotExist())
                .andExpect(jsonPath("$.content[0].deliveryFee").doesNotExist())
                .andExpect(jsonPath("$.content[0].driverId").value(3))
                .andExpect(jsonPath("$.content[0].driverName").value("Pieter van der Merwe"))
                .andExpect(jsonPath("$.content[0].updatedAt").doesNotExist());
    }

    @Test
    void listOrdersCustomPagination() throws Exception {
        getOrders(get("/api/orders").param("page", "1").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].id").value(3))
                .andExpect(jsonPath("$.content[1].id").value(2))
                .andExpect(jsonPath("$.content[0].code").value("SH0003"))
                .andExpect(jsonPath("$.content[1].code").value("SH0002"))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(5))
                .andExpect(jsonPath("$.totalPages").value(3));

        getOrders(get("/api/orders").param("page", "2").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(1))
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(5))
                .andExpect(jsonPath("$.totalPages").value(3));

        getOrders(get("/api/orders").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(5))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(1))
                .andExpect(jsonPath("$.totalElements").value(5))
                .andExpect(jsonPath("$.totalPages").value(5));
    }

    @Test
    void listOrdersOrdersByIdDescWhenCreatedAtTies() throws Exception {
        var orderOne = orderRepository.findById(1L).orElseThrow();
        var orderFive = orderRepository.findById(5L).orElseThrow();
        orderOne.setCreatedAt(orderFive.getCreatedAt());
        orderRepository.saveAndFlush(orderOne);

        getOrders(get("/api/orders"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(5))
                .andExpect(jsonPath("$.content[0].id").value(5))
                .andExpect(jsonPath("$.content[1].id").value(1))
                .andExpect(jsonPath("$.content[2].id").value(4))
                .andExpect(jsonPath("$.content[3].id").value(3))
                .andExpect(jsonPath("$.content[4].id").value(2));
    }

    @Test
    void listOrdersSearchByCodeCaseInsensitiveTrimmed() throws Exception {
        getOrders(get("/api/orders").param("search", "  sh0002  "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(2))
                .andExpect(jsonPath("$.content[0].code").value("SH0002"))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.totalPages").value(1));
    }

    @Test
    void listOrdersSearchByCustomerNameCaseInsensitive() throws Exception {
        getOrders(get("/api/orders").param("search", "  nAlEdI "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(3))
                .andExpect(jsonPath("$.content[0].id").value(5))
                .andExpect(jsonPath("$.content[1].id").value(3))
                .andExpect(jsonPath("$.content[2].id").value(1))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(1));

        getOrders(get("/api/orders").param("search", "James"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].id").value(4))
                .andExpect(jsonPath("$.content[1].id").value(2))
                .andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test
    void listOrdersSearchByCustomerEmailCaseInsensitive() throws Exception {
        getOrders(get("/api/orders").param("search", "  JAMES.NAIDOO@EXAMPLE.CO.ZA  "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].id").value(4))
                .andExpect(jsonPath("$.content[1].id").value(2))
                .andExpect(jsonPath("$.totalElements").value(2));

        getOrders(get("/api/orders").param("search", "NAIDOO@EXAMPLE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].id").value(4))
                .andExpect(jsonPath("$.content[1].id").value(2))
                .andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test
    void listOrdersIgnoresBlankSearch() throws Exception {
        getOrders(get("/api/orders").param("search", "   "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(5))
                .andExpect(jsonPath("$.content[0].id").value(5))
                .andExpect(jsonPath("$.content[1].id").value(4))
                .andExpect(jsonPath("$.content[2].id").value(3))
                .andExpect(jsonPath("$.content[3].id").value(2))
                .andExpect(jsonPath("$.content[4].id").value(1))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.totalElements").value(5))
                .andExpect(jsonPath("$.totalPages").value(1));
    }

    @Test
    void listOrdersSearchDoesNotMatchOtherFields() throws Exception {
        getOrders(get("/api/orders").param("search", "Fragile"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0))
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.totalPages").value(0));

        getOrders(get("/api/orders").param("search", "%"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0))
                .andExpect(jsonPath("$.totalElements").value(0));

        getOrders(get("/api/orders").param("search", "_"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0))
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void listOrdersExcludesSoftDeleted() throws Exception {
        var orderFive = orderRepository.findById(5L).orElseThrow();
        orderFive.setDeletedAt(LocalDateTime.now());
        orderRepository.saveAndFlush(orderFive);

        getOrders(get("/api/orders"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(4))
                .andExpect(jsonPath("$.content[0].id").value(4))
                .andExpect(jsonPath("$.content[1].id").value(3))
                .andExpect(jsonPath("$.content[2].id").value(2))
                .andExpect(jsonPath("$.content[3].id").value(1))
                .andExpect(jsonPath("$.totalElements").value(4))
                .andExpect(jsonPath("$.totalPages").value(1));

        getOrders(get("/api/orders").param("search", "SH0005"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0))
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.totalPages").value(0));
    }

    @Test
    void listOrdersEmptyResult() throws Exception {
        getOrders(get("/api/orders").param("search", "does-not-exist"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.totalPages").value(0));
    }

    @Test
    void listOrdersMapsStatusesAndNullableFields() throws Exception {
        var orderOne = orderRepository.findById(1L).orElseThrow();
        orderOne.setPaymentMethod(null);
        orderOne.setCreatedAt(null);
        orderOne.setPaymentStatus(OrderPaymentStatus.CANCELLED);
        orderRepository.saveAndFlush(orderOne);

        var result = getOrders(get("/api/orders").param("size", "50"))
                .andExpect(status().isOk())
                .andReturn();
        var content = objectMapper.readTree(result.getResponse().getContentAsString())
                .get("content");
        assertThat(content.size()).isEqualTo(5);
        var ordersById = new HashMap<Long, JsonNode>();
        content.forEach(row -> ordersById.put(row.get("id").asLong(), row));
        var cancelled = ordersById.get(1L);
        assertThat(cancelled.get("status").asText()).isEqualTo("cancelled");
        assertThat(cancelled.get("paymentMethodName").isNull()).isTrue();
        assertThat(cancelled.get("createdAt").isNull()).isTrue();
        assertThat(cancelled.get("total").isNumber()).isTrue();
        assertThat(cancelled.get("total").decimalValue()).isEqualByComparingTo("295.00");
        assertThat(ordersById.get(2L).get("status").asText()).isEqualTo("pending");
        assertThat(ordersById.get(3L).get("status").asText()).isEqualTo("review");
        assertThat(ordersById.get(4L).get("status").asText()).isEqualTo("failed");
        assertThat(ordersById.get(5L).get("status").asText()).isEqualTo("successful");
        assertThat(ordersById.get(2L).get("paymentMethodName").asText()).isEqualTo("Cash on Delivery");
        assertThat(ordersById.get(5L).get("paymentMethodName").asText()).isEqualTo("EFT / Bank Transfer");
    }

    @Test
    void listOrdersIncludesAssignedDriverFieldsAndNullForUnassignedOrder() throws Exception {
        var result = getOrders(get("/api/orders").param("size", "50"))
                .andExpect(status().isOk())
                .andReturn();
        var content = objectMapper.readTree(result.getResponse().getContentAsString())
                .get("content");
        var ordersById = new HashMap<Long, JsonNode>();
        content.forEach(row -> ordersById.put(row.get("id").asLong(), row));
        assertThat(ordersById.get(1L).get("driverId").asLong()).isEqualTo(2L);
        assertThat(ordersById.get(1L).get("driverName").asText()).isEqualTo("Thabo Mokoena");
        assertThat(ordersById.get(2L).get("driverId").asLong()).isEqualTo(3L);
        assertThat(ordersById.get(2L).get("driverName").asText()).isEqualTo("Pieter van der Merwe");
        assertThat(ordersById.get(3L).get("driverId").asLong()).isEqualTo(4L);
        assertThat(ordersById.get(3L).get("driverName").asText()).isEqualTo("Lerato Dlamini");
        assertThat(ordersById.get(4L).get("driverId").isNull()).isTrue();
        assertThat(ordersById.get(4L).get("driverName").isNull()).isTrue();
        assertThat(ordersById.get(5L).get("driverId").asLong()).isEqualTo(3L);
        assertThat(ordersById.get(5L).get("driverName").asText()).isEqualTo("Pieter van der Merwe");
        assertThat(content.size()).isEqualTo(5);
    }

    @ParameterizedTest(name = "{0}={1}")
    @MethodSource("invalidOrderQueryParameters")
    void listOrdersRejectsInvalidQueryParameters(String paramName,
                                                 String paramValue,
                                                 String expectedDetail) throws Exception {
        var result = getOrders(get("/api/orders").param(paramName, paramValue))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.status").value(400))
                .andReturn();
        var body = result.getResponse().getContentAsString();
        assertThat(body)
                .doesNotContain("Exception")
                .doesNotContain("java.")
                .doesNotContain("org.springframework")
                .doesNotContain("za.co.speedoh")
                .doesNotContain("stack");
        if (Objects.nonNull(expectedDetail)) {
            assertThat(objectMapper.readTree(body).get("detail").asText()).isEqualTo(expectedDetail);
        }
    }

    @Test
    void listOrdersRequiresAuthentication() throws Exception {
        var result = mockMvc.perform(get("/api/orders"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(jsonPath("$.title").value("Unauthorized"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.detail").value("Authentication required"))
                .andReturn();
        assertThat(result.getResponse().getContentAsString())
                .doesNotContain("Exception")
                .doesNotContain("java.")
                .doesNotContain("org.springframework")
                .doesNotContain("za.co.speedoh")
                .doesNotContain("stack");
    }

    @Test
    void getOrderReturnsAllDetailFields() throws Exception {
        var result = getOrders(get("/api/orders/1"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.code").value("SH0001"))
                .andExpect(jsonPath("$.customerName").value("Naledi Khumalo"))
                .andExpect(jsonPath("$.customerEmail").value("naledi.khumalo@example.co.za"))
                .andExpect(jsonPath("$.customerPhone").value("+27831234504"))
                .andExpect(jsonPath("$.status").value("successful"))
                .andExpect(jsonPath("$.deliveryStatus").value("pending"))
                .andExpect(jsonPath("$.driverId").value(2))
                .andExpect(jsonPath("$.driverName").value("Thabo Mokoena"))
                .andExpect(jsonPath("$.packageTypeId").value(2))
                .andExpect(jsonPath("$.packageTypeName").value("Parcel"))
                .andExpect(jsonPath("$.paymentMethodName").value("PayFast"))
                .andExpect(jsonPath("$.subTotal").value(250.00))
                .andExpect(jsonPath("$.discount").value(0.00))
                .andExpect(jsonPath("$.deliveryFee").value(45.00))
                .andExpect(jsonPath("$.commission").value(44.25))
                .andExpect(jsonPath("$.total").value(295.00))
                .andExpect(jsonPath("$.pickupDate").value("2026-02-02"))
                .andExpect(jsonPath("$.deliveryDate").value("2026-02-02"))
                .andExpect(jsonPath("$.weight").value(5.50))
                .andExpect(jsonPath("$.width").value(30.00))
                .andExpect(jsonPath("$.length").value(40.00))
                .andExpect(jsonPath("$.height").value(20.00))
                .andExpect(jsonPath("$.payer").value(true))
                .andExpect(jsonPath("$.note").value("Handle with care"))
                .andExpect(jsonPath("$.reason").value(nullValue()))
                .andExpect(jsonPath("$.createdAt").exists())
                .andExpect(jsonPath("$.updatedAt").exists())
                .andExpect(jsonPath("$.completedAt").value(nullValue()))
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
                .andReturn();
        var body = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(LocalTime.parse(body.get("pickupTime").asText()))
                .isEqualTo(LocalTime.of(9, 0));
        assertThat(LocalTime.parse(body.get("deliveryTime").asText()))
                .isEqualTo(LocalTime.of(13, 30));
    }

    @Test
    void getOrderMapsNullableAssociations() throws Exception {
        var orderFour = orderRepository.findById(4L).orElseThrow();
        orderFour.setPackageType(null);
        orderFour.setPaymentMethod(null);
        orderRepository.saveAndFlush(orderFour);
        jdbcTemplate.update("UPDATE order_stops SET deleted_at = NOW() WHERE order_id = 4");

        getOrders(get("/api/orders/4"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(4))
                .andExpect(jsonPath("$.code").value("SH0004"))
                .andExpect(jsonPath("$.customerName").value("James Naidoo"))
                .andExpect(jsonPath("$.customerEmail").value("james.naidoo@example.co.za"))
                .andExpect(jsonPath("$.customerPhone").value("+27831234505"))
                .andExpect(jsonPath("$.status").value("failed"))
                .andExpect(jsonPath("$.deliveryStatus").value("pending"))
                .andExpect(jsonPath("$.driverId").value(nullValue()))
                .andExpect(jsonPath("$.driverName").value(nullValue()))
                .andExpect(jsonPath("$.packageTypeId").value(nullValue()))
                .andExpect(jsonPath("$.packageTypeName").value(nullValue()))
                .andExpect(jsonPath("$.paymentMethodName").value(nullValue()))
                .andExpect(jsonPath("$.reason").value("Customer payment failed"))
                .andExpect(jsonPath("$.note").value(nullValue()))
                .andExpect(jsonPath("$.completedAt").value(nullValue()))
                .andExpect(jsonPath("$.pickupStop").value(nullValue()))
                .andExpect(jsonPath("$.deliveryStop").value(nullValue()))
                .andExpect(jsonPath("$.images").isArray())
                .andExpect(jsonPath("$.images.length()").value(0));
    }

    @Test
    void getOrderNotFoundAndSoftDeleted() throws Exception {
        getOrders(get("/api/orders/9999"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Order not found: 9999"));

        var orderFive = orderRepository.findById(5L).orElseThrow();
        orderFive.setDeletedAt(LocalDateTime.now());
        orderRepository.saveAndFlush(orderFive);

        getOrders(get("/api/orders/5"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Order not found: 5"));
    }

    @Test
    void getOrderRejectsMalformedId() throws Exception {
        getOrders(get("/api/orders/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Malformed or invalid request"));
    }

    @Test
    void getOrderRequiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/orders/1"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(jsonPath("$.title").value("Unauthorized"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.detail").value("Authentication required"));
    }

    @Test
    void updateOrderAssignsDriverChangesStatusAndTrimsNote() throws Exception {
        var payload = updateOrderPayload(4L, "successful", "  Delivered to reception  ");
        var result = getOrders(put("/api/orders/2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(2))
                .andExpect(jsonPath("$.code").value("SH0002"))
                .andExpect(jsonPath("$.customerName").value("James Naidoo"))
                .andExpect(jsonPath("$.customerEmail").value("james.naidoo@example.co.za"))
                .andExpect(jsonPath("$.customerPhone").value("+27831234505"))
                .andExpect(jsonPath("$.status").value("successful"))
                .andExpect(jsonPath("$.driverId").value(4))
                .andExpect(jsonPath("$.driverName").value("Lerato Dlamini"))
                .andExpect(jsonPath("$.packageTypeId").value(3))
                .andExpect(jsonPath("$.packageTypeName").value("Small Appliances"))
                .andExpect(jsonPath("$.paymentMethodName").value("Cash on Delivery"))
                .andExpect(jsonPath("$.subTotal").value(450.00))
                .andExpect(jsonPath("$.discount").value(50.00))
                .andExpect(jsonPath("$.deliveryFee").value(70.00))
                .andExpect(jsonPath("$.commission").value(70.50))
                .andExpect(jsonPath("$.total").value(470.00))
                .andExpect(jsonPath("$.weight").value(12.00))
                .andExpect(jsonPath("$.width").value(60.00))
                .andExpect(jsonPath("$.length").value(50.00))
                .andExpect(jsonPath("$.height").value(45.00))
                .andExpect(jsonPath("$.payer").value(true))
                .andExpect(jsonPath("$.note").value("Delivered to reception"))
                .andExpect(jsonPath("$.reason").value(nullValue()))
                .andExpect(jsonPath("$.deliveryStatus").value("pending"))
                .andExpect(jsonPath("$.completedAt").value(nullValue()))
                .andExpect(jsonPath("$.pickupStop.name").value("James Naidoo"))
                .andExpect(jsonPath("$.pickupStop.address").value("45 Florida Road, Durban, KwaZulu-Natal, 4001"))
                .andExpect(jsonPath("$.pickupStop.note").value("Pickup from sender"))
                .andExpect(jsonPath("$.deliveryStop.name").value("Naledi Khumalo"))
                .andExpect(jsonPath("$.deliveryStop.address").value("120 Church Street, Pretoria, Gauteng, 0002"))
                .andExpect(jsonPath("$.images").isArray())
                .andExpect(jsonPath("$.images.length()").value(0))
                .andReturn();

        var stored = jdbcTemplate.queryForMap(
                "SELECT driver_id, payment_status, note FROM orders WHERE id = 2"
        );
        assertThat(((Number) stored.get("driver_id")).longValue()).isEqualTo(4L);
        assertThat(stored.get("payment_status")).isEqualTo("successful");
        assertThat(stored.get("note")).isEqualTo("Delivered to reception");

        var body = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(LocalDateTime.parse(body.get("updatedAt").asText()))
                .isAfter(LocalDateTime.parse(body.get("createdAt").asText()));

        getOrders(get("/api/orders").param("search", "SH0002"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(2))
                .andExpect(jsonPath("$.content[0].status").value("successful"));
    }

    @Test
    void updateOrderUnassignsDriverAndClearsNote() throws Exception {
        getOrders(put("/api/orders/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"driverId\":null,\"status\":\"pending\",\"note\":\"   \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.status").value("pending"))
                .andExpect(jsonPath("$.driverId").value(nullValue()))
                .andExpect(jsonPath("$.driverName").value(nullValue()))
                .andExpect(jsonPath("$.note").value(nullValue()))
                .andExpect(jsonPath("$.deliveryStatus").value("pending"))
                .andExpect(jsonPath("$.completedAt").value(nullValue()))
                .andExpect(jsonPath("$.pickupStop.name").value("Naledi Khumalo"))
                .andExpect(jsonPath("$.deliveryStop.name").value("James Naidoo"))
                .andExpect(jsonPath("$.packageTypeName").value("Parcel"))
                .andExpect(jsonPath("$.total").value(295.00));

        var stored = jdbcTemplate.queryForMap(
                "SELECT driver_id, payment_status, note FROM orders WHERE id = 1"
        );
        assertThat(stored.get("driver_id")).isNull();
        assertThat(stored.get("payment_status")).isEqualTo("pending");
        assertThat(stored.get("note")).isNull();
    }

    @ParameterizedTest(name = "driverId={0}")
    @ValueSource(longs = {9999L, 1L, 5L})
    void updateOrderRejectsUnknownOrNonDriver(long driverId) throws Exception {
        var payload = updateOrderPayload(driverId, "pending", null);
        getOrders(put("/api/orders/2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Driver not found: " + driverId));
    }

    @Test
    void updateOrderNotFoundOrSoftDeleted() throws Exception {
        var payload = updateOrderPayload(4L, "successful", "Done");
        getOrders(put("/api/orders/9999")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Order not found: 9999"));

        var orderFive = orderRepository.findById(5L).orElseThrow();
        orderFive.setDeletedAt(LocalDateTime.now());
        orderRepository.saveAndFlush(orderFive);

        getOrders(put("/api/orders/5")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Order not found: 5"));
    }

    @Test
    void updateOrderValidation() throws Exception {
        assertBadRequest(orderRequest(put("/api/orders/2"), "{\"driverId\":4}"),
                "Validation failed");
        assertBadRequest(orderRequest(put("/api/orders/2"), "{\"status\":\"bogus\"}"),
                "Validation failed");
        assertBadRequest(orderRequest(put("/api/orders/2"), "{\"status\":\"SUCCESSFUL\"}"),
                "Validation failed");
        assertBadRequest(orderRequest(put("/api/orders/2"), "{\"status\":\"cancelled\"}"),
                "Validation failed");
        assertBadRequest(orderRequest(put("/api/orders/2"),
                        "{\"status\":\"pending\",\"note\":\"" + "a".repeat(192) + "\"}"),
                "Validation failed");
        assertBadRequest(orderRequest(put("/api/orders/2"), "{not valid json"),
                "Malformed or invalid request");
        assertBadRequest(orderRequest(put("/api/orders/abc"), "{\"status\":\"pending\"}"),
                "Malformed or invalid request");
    }

    @Test
    void updateOrderRejectsCancelledOrder() throws Exception {
        var orderTwo = orderRepository.findById(2L).orElseThrow();
        orderTwo.setPaymentStatus(OrderPaymentStatus.CANCELLED);
        orderRepository.saveAndFlush(orderTwo);

        var payload = updateOrderPayload(4L, "successful", "Changed note");
        getOrders(put("/api/orders/2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.detail").value("Cancelled orders cannot be modified"));

        var stored = jdbcTemplate.queryForMap(
                "SELECT driver_id, payment_status, note FROM orders WHERE id = 2"
        );
        assertThat(((Number) stored.get("driver_id")).longValue()).isEqualTo(3L);
        assertThat(stored.get("payment_status")).isEqualTo("cancelled");
        assertThat(stored.get("note")).isNull();

        var unknownDriverPayload = updateOrderPayload(9999L, "successful", null);
        getOrders(put("/api/orders/2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(unknownDriverPayload)))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.detail").value("Cancelled orders cannot be modified"));
    }

    @Test
    void updateOrderRequiresAuthentication() throws Exception {
        mockMvc.perform(put("/api/orders/2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"pending\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(jsonPath("$.title").value("Unauthorized"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.detail").value("Authentication required"));
    }

    @Test
    void cancelOrderStoresTrimmedReasonAndKeepsOrderListed() throws Exception {
        var result = getOrders(post("/api/orders/2/cancel")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"  Customer requested  \"}"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(2))
                .andExpect(jsonPath("$.code").value("SH0002"))
                .andExpect(jsonPath("$.status").value("cancelled"))
                .andExpect(jsonPath("$.deliveryStatus").value("pending"))
                .andExpect(jsonPath("$.reason").value("Customer requested"))
                .andExpect(jsonPath("$.driverId").value(3))
                .andExpect(jsonPath("$.driverName").value("Pieter van der Merwe"))
                .andExpect(jsonPath("$.note").value(nullValue()))
                .andExpect(jsonPath("$.completedAt").value(nullValue()))
                .andExpect(jsonPath("$.pickupStop.name").value("James Naidoo"))
                .andExpect(jsonPath("$.deliveryStop.name").value("Naledi Khumalo"))
                .andExpect(jsonPath("$.images").isArray())
                .andExpect(jsonPath("$.images.length()").value(0))
                .andReturn();

        var body = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(LocalDateTime.parse(body.get("updatedAt").asText()))
                .isAfter(LocalDateTime.parse(body.get("createdAt").asText()));

        var stored = jdbcTemplate.queryForMap(
                "SELECT payment_status, reason, deleted_at, driver_id, note FROM orders WHERE id = 2"
        );
        assertThat(stored.get("payment_status")).isEqualTo("cancelled");
        assertThat(stored.get("reason")).isEqualTo("Customer requested");
        assertThat(stored.get("deleted_at")).isNull();
        assertThat(((Number) stored.get("driver_id")).longValue()).isEqualTo(3L);
        assertThat(stored.get("note")).isNull();

        getOrders(get("/api/orders").param("search", "SH0002"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(2))
                .andExpect(jsonPath("$.content[0].status").value("cancelled"));
    }

    @Test
    void cancelOrderBlankReasonStoredAsNull() throws Exception {
        var orderTwo = orderRepository.findById(2L).orElseThrow();
        orderTwo.setReason("Existing reason");
        orderRepository.saveAndFlush(orderTwo);

        getOrders(post("/api/orders/2/cancel")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"   \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("cancelled"))
                .andExpect(jsonPath("$.reason").value(nullValue()));

        var stored = jdbcTemplate.queryForMap("SELECT reason FROM orders WHERE id = 2");
        assertThat(stored.get("reason")).isNull();
    }

    @Test
    void cancelOrderMissingReasonStoredAsNull() throws Exception {
        getOrders(post("/api/orders/2/cancel")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("cancelled"))
                .andExpect(jsonPath("$.reason").value(nullValue()));

        var stored = jdbcTemplate.queryForMap("SELECT reason FROM orders WHERE id = 2");
        assertThat(stored.get("reason")).isNull();
    }

    @Test
    void cancelOrderAlreadyCancelledReturnsConflict() throws Exception {
        var orderFive = orderRepository.findById(5L).orElseThrow();
        orderFive.setPaymentStatus(OrderPaymentStatus.CANCELLED);
        orderFive.setReason("Prior reason");
        orderRepository.saveAndFlush(orderFive);

        getOrders(post("/api/orders/5/cancel")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"New reason\"}"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.detail").value("Order is already cancelled"));

        var stored = jdbcTemplate.queryForMap("SELECT payment_status, reason FROM orders WHERE id = 5");
        assertThat(stored.get("payment_status")).isEqualTo("cancelled");
        assertThat(stored.get("reason")).isEqualTo("Prior reason");
    }

    @Test
    void cancelOrderNotFoundOrSoftDeleted() throws Exception {
        getOrders(post("/api/orders/9999/cancel")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Order not found: 9999"));

        var orderFive = orderRepository.findById(5L).orElseThrow();
        orderFive.setDeletedAt(LocalDateTime.now());
        orderRepository.saveAndFlush(orderFive);

        getOrders(post("/api/orders/5/cancel")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Order not found: 5"));
    }

    @Test
    void cancelOrderValidation() throws Exception {
        assertBadRequest(orderRequest(post("/api/orders/2/cancel"),
                        "{\"reason\":\"" + "a".repeat(192) + "\"}"),
                "Validation failed");
        assertBadRequest(orderRequest(post("/api/orders/2/cancel"), "{not valid json"),
                "Malformed or invalid request");
        assertBadRequest(orderRequest(post("/api/orders/2/cancel"), ""),
                "Malformed or invalid request");
    }

    @Test
    void cancelOrderRequiresAuthentication() throws Exception {
        mockMvc.perform(post("/api/orders/2/cancel")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(jsonPath("$.title").value("Unauthorized"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.detail").value("Authentication required"));
    }

    @Test
    void getOrderIncludesUploadedImagesOrderedById() throws Exception {
        jdbcTemplate.update(
                "INSERT INTO order_images (order_id, file_name, url, content_type, size_bytes, created_at, updated_at) "
                        + "VALUES (1, 'first.jpg', 'http://localhost:9000/uploads/orders/1/first.jpg', "
                        + "'image/jpeg', 100, NOW(), NOW())"
        );
        jdbcTemplate.update(
                "INSERT INTO order_images (order_id, file_name, url, content_type, size_bytes, created_at, updated_at) "
                        + "VALUES (1, 'second.png', 'http://localhost:9000/uploads/orders/1/second.png', "
                        + "'image/png', 200, NOW(), NOW())"
        );

        getOrders(get("/api/orders/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.images").isArray())
                .andExpect(jsonPath("$.images.length()").value(2))
                .andExpect(jsonPath("$.images[0]").value("http://localhost:9000/uploads/orders/1/first.jpg"))
                .andExpect(jsonPath("$.images[1]").value("http://localhost:9000/uploads/orders/1/second.png"));
    }

    @Test
    void updateOrderDoesNotChangeDeliveryStatusAndKeepsCompletedAt() throws Exception {
        var completedAt = LocalDateTime.of(2026, 2, 9, 12, 0, 0);
        var orderTwo = orderRepository.findById(2L).orElseThrow();
        orderTwo.setDeliveryStatus(DeliveryStatus.COMPLETED);
        orderTwo.setCompletedAt(completedAt);
        orderRepository.saveAndFlush(orderTwo);

        var payload = updateOrderPayload(4L, "successful", "Completed delivery");
        var result = getOrders(put("/api/orders/2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(2))
                .andExpect(jsonPath("$.status").value("successful"))
                .andExpect(jsonPath("$.deliveryStatus").value("completed"))
                .andExpect(jsonPath("$.completedAt").exists())
                .andExpect(jsonPath("$.pickupStop.name").value("James Naidoo"))
                .andExpect(jsonPath("$.deliveryStop.name").value("Naledi Khumalo"))
                .andReturn();
        var responseBody = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(LocalDateTime.parse(responseBody.get("completedAt").asText())).isEqualTo(completedAt);

        var stored = jdbcTemplate.queryForMap(
                "SELECT delivery_status, completed_at, payment_status FROM orders WHERE id = 2"
        );
        assertThat(stored.get("delivery_status")).isEqualTo("completed");
        assertThat(((Timestamp) stored.get("completed_at")).toLocalDateTime()).isEqualTo(completedAt);
        assertThat(stored.get("payment_status")).isEqualTo("successful");
    }

    @Test
    void cancelOrderReturnsUploadedImagesAndStops() throws Exception {
        jdbcTemplate.update(
                "INSERT INTO order_images (order_id, file_name, url, content_type, size_bytes, created_at, updated_at) "
                        + "VALUES (2, 'proof.webp', 'http://localhost:9000/uploads/orders/2/proof.webp', "
                        + "'image/webp', 321, NOW(), NOW())"
        );

        getOrders(post("/api/orders/2/cancel")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Customer requested\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deliveryStatus").value("pending"))
                .andExpect(jsonPath("$.completedAt").value(nullValue()))
                .andExpect(jsonPath("$.pickupStop.name").value("James Naidoo"))
                .andExpect(jsonPath("$.deliveryStop.name").value("Naledi Khumalo"))
                .andExpect(jsonPath("$.images").isArray())
                .andExpect(jsonPath("$.images.length()").value(1))
                .andExpect(jsonPath("$.images[0]").value("http://localhost:9000/uploads/orders/2/proof.webp"));
    }

    private ResultActions getOrders(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, authorization));
    }

    private MockHttpServletRequestBuilder orderRequest(MockHttpServletRequestBuilder request,
                                                       String body) {
        return request.contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    private void assertBadRequest(MockHttpServletRequestBuilder request,
                                  String expectedDetail) throws Exception {
        getOrders(request)
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value(expectedDetail));
    }

    private static Map<String, Object> updateOrderPayload(Long driverId,
                                                          String status,
                                                          String note) {
        var payload = new HashMap<String, Object>();
        if (Objects.nonNull(driverId)) {
            payload.put("driverId", driverId);
        }
        if (Objects.nonNull(status)) {
            payload.put("status", status);
        }
        if (Objects.nonNull(note)) {
            payload.put("note", note);
        }
        return payload;
    }

    private static Stream<Arguments> invalidOrderQueryParameters() {
        return Stream.of(
                Arguments.of("page", "-1", "Validation failed"),
                Arguments.of("size", "0", "Validation failed"),
                Arguments.of("size", "51", "Validation failed"),
                Arguments.of("search", "a".repeat(192), "Validation failed"),
                Arguments.of("page", "abc", null),
                Arguments.of("size", "abc", null)
        );
    }
}
