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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import za.co.speedoh.entity.OrderPaymentStatus;
import za.co.speedoh.repository.OrderRepository;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Objects;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
    private String authorization;

    @Autowired
    OrderControllerIntegrationTest(MockMvc mockMvc,
                                   ObjectMapper objectMapper,
                                   OrderRepository orderRepository) {
        this.mockMvc = mockMvc;
        this.objectMapper = objectMapper;
        this.orderRepository = orderRepository;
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
                .andExpect(jsonPath("$.content[0].driverId").doesNotExist())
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

    private ResultActions getOrders(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, authorization));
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
