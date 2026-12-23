package za.co.speedoh;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import za.co.speedoh.chat.model.ChatMessage;
import za.co.speedoh.chat.model.ChatRoomMeta;
import za.co.speedoh.entity.DeliveryStatus;
import za.co.speedoh.entity.ModelHasRole;
import za.co.speedoh.entity.OrderPaymentStatus;
import za.co.speedoh.entity.User;
import za.co.speedoh.repository.OrderRepository;
import za.co.speedoh.repository.UserRepository;
import za.co.speedoh.service.PresenceService;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.HashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@AutoConfigureMockMvc
@Transactional
class ChatRoomControllerIntegrationTest extends AbstractIntegrationTest {

    private static final int REDIS_PORT = 6379;
    private static final String PASSWORD = "Speedoh@123";
    private static final String SECOND_ADMIN_EMAIL = "admin2@speedoh.co.za";
    private static final String SEED_PASSWORD_HASH =
            "$2a$10$RVv8ZE5xIVHJ5YhveIHc9.6tkP7tkNlfZjUmYgpMepcr7Y.CR1Mjq";

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:6.2")
            .withExposedPorts(REDIS_PORT)
            .waitingFor(Wait.forListeningPort());

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        registry.add("chat.redis.address", () -> "redis://" + REDIS.getHost() + ":" + REDIS.getMappedPort(REDIS_PORT));
    }

    private final MockMvc mockMvc;
    private final ObjectMapper objectMapper;
    private final RedissonClient redissonClient;
    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final JdbcTemplate jdbcTemplate;
    private final PresenceService presenceService;

    @Autowired
    ChatRoomControllerIntegrationTest(MockMvc mockMvc,
                                      ObjectMapper objectMapper,
                                      RedissonClient redissonClient,
                                      OrderRepository orderRepository,
                                      UserRepository userRepository,
                                      JdbcTemplate jdbcTemplate,
                                      PresenceService presenceService) {
        this.mockMvc = mockMvc;
        this.objectMapper = objectMapper;
        this.redissonClient = redissonClient;
        this.orderRepository = orderRepository;
        this.userRepository = userRepository;
        this.jdbcTemplate = jdbcTemplate;
        this.presenceService = presenceService;
    }

    @BeforeEach
    void flushRedis() {
        redissonClient.getKeys()
                .deleteByPattern("chat:*");
    }

    @Test
    void adminCreatesPrivateRoomWithAssignedDriverAndRepeatCallIsIdempotent() throws Exception {
        var admin = login("admin@speedoh.co.za");

        var firstResult = postRoom(admin, 1L)
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.roomId").value("o1a1d2"))
                .andExpect(jsonPath("$.orderId").value(1))
                .andExpect(jsonPath("$.orderCode").value("SH0001"))
                .andExpect(jsonPath("$.counterpart.userId").value(2))
                .andExpect(jsonPath("$.counterpart.name").value("Thabo Mokoena"))
                .andExpect(jsonPath("$.counterpart.role").value("driver"))
                .andExpect(jsonPath("$.counterpartOnline").value(false))
                .andExpect(jsonPath("$.createdAt").exists())
                .andReturn();
        var firstBody = readTree(firstResult.getResponse().getContentAsString());
        var createdAt = firstBody.get("createdAt").asText();

        var metaJson = redissonClient.<String>getBucket("chat:room:o1a1d2:meta").get();
        assertThat(metaJson).isNotBlank();
        var meta = readTree(metaJson);
        assertThat(meta.get("roomId").asText()).isEqualTo("o1a1d2");
        assertThat(meta.get("orderId").asLong()).isEqualTo(1L);
        assertThat(meta.get("adminUserId").asLong()).isEqualTo(1L);
        assertThat(meta.get("driverUserId").asLong()).isEqualTo(2L);
        assertThat(meta.get("createdAt").asText()).isEqualTo(createdAt);
        assertThat(redissonClient.<String>getSet("chat:user:1:rooms").readAll()).contains("o1a1d2");
        assertThat(redissonClient.<String>getSet("chat:user:2:rooms").readAll()).contains("o1a1d2");

        var secondResult = postRoom(admin, 1L)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roomId").value("o1a1d2"))
                .andExpect(jsonPath("$.counterpartOnline").value(false))
                .andReturn();
        var secondBody = readTree(secondResult.getResponse().getContentAsString());
        assertThat(secondBody.get("createdAt").asText()).isEqualTo(createdAt);
    }

    @Test
    void secondAdminGetsSeparateRoomForSameOrder() throws Exception {
        var admin = login("admin@speedoh.co.za");
        var secondAdminUser = createSecondAdmin();
        var secondAdmin = login(SECOND_ADMIN_EMAIL);

        postRoom(admin, 1L)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roomId").value("o1a1d2"));
        postRoom(secondAdmin, 1L)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roomId").value("o1a" + secondAdminUser.getId() + "d2"))
                .andExpect(jsonPath("$.counterpart.userId").value(2))
                .andExpect(jsonPath("$.counterpart.name").value("Thabo Mokoena"))
                .andExpect(jsonPath("$.counterpart.role").value("driver"));
    }

    @Test
    void driverRoomIsRoutedToLowestIdActiveAdmin() throws Exception {
        createSecondAdmin();
        var driver = login("thabo.mokoena@speedoh.co.za");

        postRoom(driver, 1L)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roomId").value("o1a1d2"))
                .andExpect(jsonPath("$.counterpart.userId").value(1))
                .andExpect(jsonPath("$.counterpart.name").value("Admin Account"))
                .andExpect(jsonPath("$.counterpart.role").value("admin"));
    }

    @Test
    void driverRoomSkipsInactivePrimaryAdmin() throws Exception {
        var secondAdminUser = createSecondAdmin();
        deactivateUser(1L);
        var driver = login("thabo.mokoena@speedoh.co.za");

        postRoom(driver, 1L)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roomId").value("o1a" + secondAdminUser.getId() + "d2"))
                .andExpect(jsonPath("$.counterpart.userId").value(secondAdminUser.getId()
                        .intValue()))
                .andExpect(jsonPath("$.counterpart.name").value("Second Admin"))
                .andExpect(jsonPath("$.counterpart.role").value("admin"));
    }

    @Test
    void driverRoomCreationFailsWhenNoActiveAdminExists() throws Exception {
        deactivateUser(1L);
        var driver = login("thabo.mokoena@speedoh.co.za");

        postRoom(driver, 1L)
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.detail").value("No active admin account available"));
        assertThat(redissonClient.<String>getBucket("chat:room:o1a1d2:meta")
                .isExists()).isFalse();
    }

    @Test
    void adminRoomCreationRejectsCancelledUnassignedMissingAndSoftDeletedOrders() throws Exception {
        var admin = login("admin@speedoh.co.za");
        updateOrderStatus(2L, OrderPaymentStatus.CANCELLED);

        postRoom(admin, 2L)
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.detail").value("Cancelled orders cannot start a chat"));
        postRoom(admin, 4L)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.detail").value("Order has no assigned driver"));
        postRoom(admin, 9999L)
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.detail").value("Order not found: 9999"));

        var orderOne = orderRepository.findById(1L)
                .orElseThrow();
        orderOne.setDeletedAt(LocalDateTime.now());
        orderRepository.saveAndFlush(orderOne);
        postRoom(admin, 1L)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Order not found: 1"));

        assertThat(redissonClient.getKeys()
                .countExists(
                        "chat:room:o2a1d3:meta",
                        "chat:room:o4a1d2:meta",
                        "chat:room:o1a1d2:meta"
                )).isZero();
    }

    @Test
    void adminRoomCreationRejectsMalformedRequest() throws Exception {
        var admin = login("admin@speedoh.co.za");

        postRoom(admin, "{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Bad Request"));
        postRoom(admin, "{\"orderId\":null}")
                .andExpect(status().isBadRequest());
        postRoom(admin, "{not json")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Malformed or invalid request"));
    }

    @Test
    void driverRoomCreationRejectsNonAssignedDriver() throws Exception {
        var driver = login("pieter.vandermerwe@speedoh.co.za");

        postRoom(driver, 1L)
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Forbidden"))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.detail").value("Access denied"));
        assertThat(redissonClient.getKeys()
                .countExists("chat:room:o1a1d3:meta", "chat:room:o1a1d2:meta")).isZero();
    }

    @Test
    void completedOrderRemainsEligibleForRoomCreation() throws Exception {
        var orderOne = orderRepository.findById(1L)
                .orElseThrow();
        orderOne.setDeliveryStatus(DeliveryStatus.COMPLETED);
        orderOne.setCompletedAt(LocalDateTime.now());
        orderRepository.saveAndFlush(orderOne);
        var admin = login("admin@speedoh.co.za");

        postRoom(admin, 1L)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roomId").value("o1a1d2"));
    }

    @Test
    void customerCannotUseChatRoomEndpoints() throws Exception {
        var customer = login("naledi.khumalo@example.co.za");

        postRoom(customer, 1L)
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Forbidden"))
                .andExpect(jsonPath("$.detail").value("Access denied"));
        mockMvc.perform(get("/api/chat/conversations")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(customer)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Access denied"));
    }

    @Test
    void chatRoomEndpointsRequireAuthentication() throws Exception {
        mockMvc.perform(post("/api/chat/rooms")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":1}"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Unauthorized"))
                .andExpect(jsonPath("$.detail").value("Authentication required"));
        mockMvc.perform(get("/api/chat/conversations"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Authentication required"));
    }

    @Test
    void conversationsListOnlyCallerEligibleRoomsWithCounterpartPreviewAndOnline() throws Exception {
        var admin = login("admin@speedoh.co.za");
        postRoom(admin, 1L).andExpect(status().isOk());
        postRoom(admin, 2L).andExpect(status().isOk());
        postRoom(admin, 3L).andExpect(status().isOk());
        postRoom(admin, 5L).andExpect(status().isOk());

        updateOrderStatus(2L, OrderPaymentStatus.CANCELLED);
        updateOrderDriver(3L, 2L);

        var staleUnassignedMeta = new ChatRoomMeta(
                "o4a1d2",
                4L,
                1L,
                2L,
                Instant.parse("2026-01-01T00:00:00Z")
        );
        redissonClient.<String>getBucket("chat:room:o4a1d2:meta")
                .set(objectMapper.writeValueAsString(staleUnassignedMeta));
        redissonClient.<String>getSet("chat:user:1:rooms")
                .add("o4a1d2");
        var otherAdminMeta = new ChatRoomMeta(
                "o1a7d2",
                1L,
                7L,
                2L,
                Instant.parse("2026-01-01T00:00:00Z")
        );
        redissonClient.<String>getBucket("chat:room:o1a7d2:meta")
                .set(objectMapper.writeValueAsString(otherAdminMeta));
        redissonClient.<String>getSet("chat:user:1:rooms")
                .add("o1a7d2");

        var latestMessage = new ChatMessage(
                "m2",
                "o5a1d3",
                "3",
                "b".repeat(150),
                Instant.parse("2026-03-02T10:00:00Z")
        );
        var earlierMessage = new ChatMessage(
                "m1",
                "o1a1d2",
                "2",
                "latest",
                Instant.parse("2026-03-01T10:00:00Z")
        );
        redissonClient.<String>getList("chat:room:o5a1d3:history")
                .add(objectMapper.writeValueAsString(latestMessage));
        redissonClient.<String>getList("chat:room:o1a1d2:history")
                .add(objectMapper.writeValueAsString(earlierMessage));
        presenceService.markOnline("2");

        var result = mockMvc.perform(get("/api/chat/conversations")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn();
        var conversations = readTree(result.getResponse().getContentAsString());

        assertThat(conversations.size()).isEqualTo(2);
        assertThat(conversations.findValuesAsText("roomId"))
                .containsExactly("o5a1d3", "o1a1d2");
        var first = conversations.get(0);
        assertThat(first.get("roomId").asText()).isEqualTo("o5a1d3");
        assertThat(first.get("orderId").asLong()).isEqualTo(5L);
        assertThat(first.get("orderCode").asText()).isEqualTo("SH0005");
        assertThat(first.get("orderStatus").asText()).isEqualTo("successful");
        assertThat(first.get("deliveryStatus").asText()).isEqualTo("pending");
        assertThat(first.get("counterpart").get("userId").asLong()).isEqualTo(3L);
        assertThat(first.get("counterpart").get("name").asText()).isEqualTo("Pieter van der Merwe");
        assertThat(first.get("counterpart").get("role").asText()).isEqualTo("driver");
        assertThat(first.get("lastMessagePreview").asText()).isEqualTo("b".repeat(120));
        assertThat(first.get("lastMessageAt").asText()).isEqualTo("2026-03-02T10:00:00Z");
        assertThat(first.get("counterpartOnline").asBoolean()).isFalse();
        assertThat(first.get("createdAt").asText()).isNotBlank();

        var second = conversations.get(1);
        assertThat(second.get("roomId").asText()).isEqualTo("o1a1d2");
        assertThat(second.get("lastMessagePreview").asText()).isEqualTo("latest");
        assertThat(second.get("lastMessageAt").asText()).isEqualTo("2026-03-01T10:00:00Z");
        assertThat(second.get("counterpartOnline").asBoolean()).isTrue();
        assertThat(conversations.findValuesAsText("roomId"))
                .doesNotContain("o2a1d3", "o3a1d4", "o4a1d2", "o1a7d2");
    }

    @Test
    void driverConversationListIncludesRoomsStartedByNonPrimaryAdmins() throws Exception {
        var admin = login("admin@speedoh.co.za");
        var secondAdminUser = createSecondAdmin();
        var secondAdmin = login(SECOND_ADMIN_EMAIL);
        var driver = login("pieter.vandermerwe@speedoh.co.za");
        var secondRoomId = "o2a" + secondAdminUser.getId() + "d3";

        postRoom(admin, 2L)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roomId").value("o2a1d3"));
        postRoom(secondAdmin, 2L)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roomId").value(secondRoomId));

        var result = mockMvc.perform(get("/api/chat/conversations")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(driver)))
                .andExpect(status().isOk())
                .andReturn();
        var conversations = readTree(result.getResponse().getContentAsString());

        assertThat(conversations.size()).isEqualTo(2);
        assertThat(conversations.findValuesAsText("roomId"))
                .containsExactlyInAnyOrder("o2a1d3", secondRoomId);
        var byRoomId = new HashMap<String, JsonNode>();
        conversations.forEach(row -> byRoomId.put(row.get("roomId")
                .asText(), row));
        assertThat(byRoomId.get("o2a1d3")
                .get("counterpart")
                .get("name")
                .asText()).isEqualTo("Admin Account");
        assertThat(byRoomId.get("o2a1d3")
                .get("counterpart")
                .get("role")
                .asText()).isEqualTo("admin");
        assertThat(byRoomId.get(secondRoomId)
                .get("counterpart")
                .get("name")
                .asText()).isEqualTo("Second Admin");
        assertThat(byRoomId.get(secondRoomId)
                .get("counterpart")
                .get("role")
                .asText()).isEqualTo("admin");
        assertThat(byRoomId.get("o2a1d3")
                .get("orderCode")
                .asText()).isEqualTo("SH0002");
        assertThat(byRoomId.get("o2a1d3")
                .get("lastMessagePreview")
                .isNull()).isTrue();
    }

    private ResultActions postRoom(String token, Long orderId) throws Exception {
        return postRoom(token, objectMapper.writeValueAsString(java.util.Map.of("orderId", orderId)));
    }

    private ResultActions postRoom(String token, String body) throws Exception {
        return mockMvc.perform(post("/api/chat/rooms")
                .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private String login(String email) throws Exception {
        return AuthTestSupport.login(mockMvc, objectMapper, email, PASSWORD);
    }

    private User createSecondAdmin() {
        var user = new User();
        user.setCode("ADM0002");
        user.setName("Second Admin");
        user.setEmail(SECOND_ADMIN_EMAIL);
        user.setPhone("+27115550199");
        user.setPassword(SEED_PASSWORD_HASH);
        user.setActive(true);
        user.setLanguage("en");
        var saved = userRepository.saveAndFlush(user);
        jdbcTemplate.update(
                "INSERT INTO model_has_roles (role_id, model_type, model_id) VALUES (1, ?, ?)",
                ModelHasRole.USER_MODEL_TYPE,
                saved.getId()
        );
        return saved;
    }

    private void updateOrderStatus(Long orderId, OrderPaymentStatus status) {
        var order = orderRepository.findById(orderId)
                .orElseThrow();
        order.setPaymentStatus(status);
        orderRepository.saveAndFlush(order);
    }

    private void updateOrderDriver(Long orderId, Long driverId) {
        var order = orderRepository.findById(orderId)
                .orElseThrow();
        var driver = userRepository.findById(driverId)
                .orElseThrow();
        order.setDriver(driver);
        orderRepository.saveAndFlush(order);
    }

    private void deactivateUser(Long userId) {
        var user = userRepository.findById(userId)
                .orElseThrow();
        user.setActive(false);
        userRepository.saveAndFlush(user);
    }

    private JsonNode readTree(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (Exception ex) {
            throw new IllegalStateException("Invalid JSON response", ex);
        }
    }
}
