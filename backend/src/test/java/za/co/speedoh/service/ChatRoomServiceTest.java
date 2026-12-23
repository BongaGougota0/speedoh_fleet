package za.co.speedoh.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RBucket;
import org.redisson.api.RList;
import org.redisson.api.RSet;
import org.redisson.api.RedissonClient;
import org.springframework.data.domain.PageRequest;
import za.co.speedoh.chat.ChatRole;
import za.co.speedoh.chat.model.ChatMessage;
import za.co.speedoh.chat.model.ChatRoomMeta;
import za.co.speedoh.dto.ConversationResponse;
import za.co.speedoh.entity.DeliveryStatus;
import za.co.speedoh.entity.ModelHasRole;
import za.co.speedoh.entity.Order;
import za.co.speedoh.entity.OrderPaymentStatus;
import za.co.speedoh.entity.Role;
import za.co.speedoh.entity.User;
import za.co.speedoh.exceptions.ChatAccessDeniedException;
import za.co.speedoh.exceptions.ChatRoomUnavailableException;
import za.co.speedoh.exceptions.ChatStorageException;
import za.co.speedoh.exceptions.InvalidOrderStateException;
import za.co.speedoh.exceptions.ResourceNotFoundException;
import za.co.speedoh.repository.OrderRepository;
import za.co.speedoh.repository.RoleRepository;
import za.co.speedoh.repository.UserRepository;

import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChatRoomServiceTest {

    private static final String ROOM_ID = "o1a1d2";

    private final ObjectMapper objectMapper = JsonMapper.builder()
            .addModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .build();

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private RoleRepository roleRepository;

    @Mock
    private RedissonClient redissonClient;

    @Mock
    private PresenceService presenceService;

    @Mock
    private RBucket<String> metaBucket;

    @Mock
    private RSet<String> roomIndex;

    @Mock
    private RList<String> historyList;

    @Test
    void createRoomDerivesDeterministicRoomIdAndAdminCounterpart() throws Exception {
        var service = service();
        var driver = user(2L, "Thabo Mokoena");
        var order = order(1L, "SH0001", driver, OrderPaymentStatus.SUCCESSFUL);
        when(orderRepository.findDetailedById(1L)).thenReturn(Optional.of(order));
        when(redissonClient.<String>getBucket("chat:room:o1a1d2:meta")).thenReturn(metaBucket);
        when(metaBucket.trySet(anyString())).thenReturn(true);
        when(redissonClient.<String>getSet("chat:user:1:rooms")).thenReturn(roomIndex);
        when(redissonClient.<String>getSet("chat:user:2:rooms")).thenReturn(roomIndex);
        when(presenceService.isOnline("2")).thenReturn(true);

        var response = service.createOrGetRoom(1L, ChatRole.ADMIN, 1L);

        assertThat(ChatRoomService.roomId(42L, 1L, 3L)).isEqualTo("o42a1d3");
        assertThat(response.roomId()).isEqualTo("o1a1d2");
        assertThat(response.orderId()).isEqualTo(1L);
        assertThat(response.orderCode()).isEqualTo("SH0001");
        assertThat(response.counterpart().userId()).isEqualTo(2L);
        assertThat(response.counterpart().name()).isEqualTo("Thabo Mokoena");
        assertThat(response.counterpart().role()).isEqualTo("driver");
        assertThat(response.counterpartOnline()).isTrue();
        assertThat(response.createdAt()).isNotNull();

        var captor = ArgumentCaptor.forClass(String.class);
        verify(metaBucket).trySet(captor.capture());
        var storedMeta = objectMapper.readTree(captor.getValue());
        assertThat(storedMeta.get("roomId").asText()).isEqualTo("o1a1d2");
        assertThat(storedMeta.get("orderId").asLong()).isEqualTo(1L);
        assertThat(storedMeta.get("adminUserId").asLong()).isEqualTo(1L);
        assertThat(storedMeta.get("driverUserId").asLong()).isEqualTo(2L);
        verify(roomIndex, times(2)).add("o1a1d2");
    }

    @Test
    void createRoomReusesStoredMetadataAndCreatedAtWhenBucketAlreadyExists() throws Exception {
        var service = service();
        var driver = user(2L, "Thabo Mokoena");
        var order = order(1L, "SH0001", driver, OrderPaymentStatus.SUCCESSFUL);
        var storedCreatedAt = Instant.parse("2026-01-01T10:00:00Z");
        var storedMeta = new ChatRoomMeta(ROOM_ID, 1L, 1L, 2L, storedCreatedAt);
        when(orderRepository.findDetailedById(1L)).thenReturn(Optional.of(order));
        when(redissonClient.<String>getBucket("chat:room:o1a1d2:meta")).thenReturn(metaBucket);
        when(metaBucket.trySet(anyString())).thenReturn(false);
        when(metaBucket.get()).thenReturn(objectMapper.writeValueAsString(storedMeta));
        when(redissonClient.<String>getSet("chat:user:1:rooms")).thenReturn(roomIndex);
        when(redissonClient.<String>getSet("chat:user:2:rooms")).thenReturn(roomIndex);
        when(presenceService.isOnline("2")).thenReturn(false);

        var response = service.createOrGetRoom(1L, ChatRole.ADMIN, 1L);

        assertThat(response.createdAt()).isEqualTo(storedCreatedAt);
        verify(metaBucket).get();
        verify(roomIndex, times(2)).add(ROOM_ID);
    }

    @Test
    void createRoomValidatesOrderStateInContractOrder() {
        var service = service();
        when(orderRepository.findDetailedById(99L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.createOrGetRoom(1L, ChatRole.ADMIN, 99L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Order not found: 99");

        var cancelled = order(2L, "SH0002", null, OrderPaymentStatus.CANCELLED);
        when(orderRepository.findDetailedById(2L)).thenReturn(Optional.of(cancelled));
        assertThatThrownBy(() -> service.createOrGetRoom(1L, ChatRole.ADMIN, 2L))
                .isInstanceOf(InvalidOrderStateException.class)
                .hasMessage("Cancelled orders cannot start a chat");

        var unassigned = order(4L, "SH0004", null, OrderPaymentStatus.FAILED);
        when(orderRepository.findDetailedById(4L)).thenReturn(Optional.of(unassigned));
        assertThatThrownBy(() -> service.createOrGetRoom(1L, ChatRole.ADMIN, 4L))
                .isInstanceOf(InvalidOrderStateException.class)
                .hasMessage("Order has no assigned driver");

        var driver = user(2L, "Thabo Mokoena");
        var assigned = order(1L, "SH0001", driver, OrderPaymentStatus.SUCCESSFUL);
        when(orderRepository.findDetailedById(1L)).thenReturn(Optional.of(assigned));
        assertThatThrownBy(() -> service.createOrGetRoom(3L, ChatRole.DRIVER, 1L))
                .isInstanceOf(ChatAccessDeniedException.class)
                .hasMessage("Access denied");

        verifyNoInteractions(redissonClient, presenceService);
    }

    @Test
    void driverCreatesRoomRoutedToPrimaryActiveAdmin() throws Exception {
        var service = service();
        var driver = user(2L, "Thabo Mokoena");
        var order = order(1L, "SH0001", driver, OrderPaymentStatus.SUCCESSFUL);
        var role = new Role();
        role.setId(1L);
        var admin = user(1L, "Admin Account");
        when(orderRepository.findDetailedById(1L)).thenReturn(Optional.of(order));
        when(roleRepository.findByNameAndGuardName("admin", "web")).thenReturn(Optional.of(role));
        when(userRepository.findActiveByRoleIdAndModelType(
                eq(1L),
                eq(ModelHasRole.USER_MODEL_TYPE),
                eq(PageRequest.of(0, 1))
        )).thenReturn(List.of(admin));
        when(redissonClient.<String>getBucket("chat:room:o1a1d2:meta")).thenReturn(metaBucket);
        when(metaBucket.trySet(anyString())).thenReturn(true);
        when(redissonClient.<String>getSet("chat:user:1:rooms")).thenReturn(roomIndex);
        when(redissonClient.<String>getSet("chat:user:2:rooms")).thenReturn(roomIndex);
        when(presenceService.isOnline("1")).thenReturn(false);

        var response = service.createOrGetRoom(2L, ChatRole.DRIVER, 1L);

        assertThat(response.roomId()).isEqualTo("o1a1d2");
        assertThat(response.counterpart().userId()).isEqualTo(1L);
        assertThat(response.counterpart().name()).isEqualTo("Admin Account");
        assertThat(response.counterpart().role()).isEqualTo("admin");
        assertThat(response.counterpartOnline()).isFalse();
        verify(userRepository).findActiveByRoleIdAndModelType(
                1L,
                ModelHasRole.USER_MODEL_TYPE,
                PageRequest.of(0, 1)
        );
        verify(roomIndex, times(2)).add("o1a1d2");
    }

    @Test
    void driverCreatesRoomFailsWhenAdminRoleIsMissing() {
        var service = service();
        var driver = user(2L, "Thabo Mokoena");
        var order = order(1L, "SH0001", driver, OrderPaymentStatus.SUCCESSFUL);
        when(orderRepository.findDetailedById(1L)).thenReturn(Optional.of(order));
        when(roleRepository.findByNameAndGuardName("admin", "web")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.createOrGetRoom(2L, ChatRole.DRIVER, 1L))
                .isInstanceOf(InvalidOrderStateException.class)
                .hasMessage("No active admin account available");
        verifyNoInteractions(redissonClient, presenceService);
    }

    @Test
    void driverCreatesRoomFailsWhenNoActiveAdminUsersExist() {
        var service = service();
        var driver = user(2L, "Thabo Mokoena");
        var order = order(1L, "SH0001", driver, OrderPaymentStatus.SUCCESSFUL);
        var role = new Role();
        role.setId(1L);
        when(orderRepository.findDetailedById(1L)).thenReturn(Optional.of(order));
        when(roleRepository.findByNameAndGuardName("admin", "web")).thenReturn(Optional.of(role));
        when(userRepository.findActiveByRoleIdAndModelType(
                1L,
                ModelHasRole.USER_MODEL_TYPE,
                PageRequest.of(0, 1)
        )).thenReturn(List.of());

        assertThatThrownBy(() -> service.createOrGetRoom(2L, ChatRole.DRIVER, 1L))
                .isInstanceOf(InvalidOrderStateException.class)
                .hasMessage("No active admin account available");
        verifyNoInteractions(redissonClient, presenceService);
    }

    @Test
    void createRoomWrapsRedisFailures() {
        var service = service();
        var driver = user(2L, "Thabo Mokoena");
        var order = order(1L, "SH0001", driver, OrderPaymentStatus.SUCCESSFUL);
        when(orderRepository.findDetailedById(1L)).thenReturn(Optional.of(order));
        when(redissonClient.<String>getBucket("chat:room:o1a1d2:meta")).thenReturn(metaBucket);
        when(metaBucket.trySet(anyString())).thenThrow(new IllegalStateException("redis unavailable"));

        assertThatThrownBy(() -> service.createOrGetRoom(1L, ChatRole.ADMIN, 1L))
                .isInstanceOf(ChatStorageException.class)
                .hasMessage("Unable to create chat room");
        verify(presenceService, never()).isOnline(anyString());
    }

    @Test
    void getConversationsFiltersIneligibleRoomsAndMapsCounterpartAndPreview() throws Exception {
        var service = service();
        var user2 = user(2L, "Thabo Mokoena");
        var user3 = user(3L, "Pieter van der Merwe");
        var user4 = user(4L, "Lerato Dlamini");
        var order1 = order(1L, "SH0001", user2, OrderPaymentStatus.SUCCESSFUL);
        var order2 = order(2L, "SH0002", user3, OrderPaymentStatus.CANCELLED);
        var order3 = order(3L, "SH0003", user2, OrderPaymentStatus.SUCCESSFUL);
        var order4 = order(4L, "SH0004", null, OrderPaymentStatus.FAILED);
        var createdAt = Instant.parse("2026-01-01T10:00:00Z");
        var sentAt = Instant.parse("2026-02-01T12:00:00Z");
        var longContent = "a".repeat(150);

        var buckets = new HashMap<String, RBucket<String>>();
        stubMeta(buckets, "o1a1d2", new ChatRoomMeta("o1a1d2", 1L, 1L, 2L, createdAt));
        stubMeta(buckets, "o2a1d3", new ChatRoomMeta("o2a1d3", 2L, 1L, 3L, createdAt));
        stubMeta(buckets, "o3a1d4", new ChatRoomMeta("o3a1d4", 3L, 1L, 4L, createdAt));
        stubMeta(buckets, "o4a1d2", new ChatRoomMeta("o4a1d2", 4L, 1L, 2L, createdAt));
        stubMissingMeta(buckets, "o6a1d2");
        stubMeta(buckets, "o7a9d2", new ChatRoomMeta("o7a9d2", 7L, 9L, 2L, createdAt));
        when(redissonClient.<String>getBucket(anyString()))
                .thenAnswer(invocation -> buckets.get(invocation.getArgument(0)));
        when(redissonClient.<String>getSet("chat:user:1:rooms")).thenReturn(roomIndex);
        when(roomIndex.readAll()).thenReturn(Set.of(
                "o1a1d2",
                "o2a1d3",
                "o3a1d4",
                "o4a1d2",
                "o6a1d2",
                "o7a9d2",
                "bad room"
        ));
        when(orderRepository.findAllWithDriverByIdIn(any()))
                .thenReturn(List.of(order1, order2, order3, order4));
        when(userRepository.findAllById(any())).thenReturn(List.of(user2, user3, user4));
        when(presenceService.onlineAmong(any())).thenReturn(List.of("2"));
        var message = new ChatMessage("m1", "o1a1d2", "2", longContent, sentAt);
        when(redissonClient.<String>getList("chat:room:o1a1d2:history")).thenReturn(historyList);
        when(historyList.readAll()).thenReturn(List.of(objectMapper.writeValueAsString(message)));

        var conversations = service.getConversations(1L, ChatRole.ADMIN);

        assertThat(conversations).hasSize(1);
        var conversation = conversations.get(0);
        assertThat(conversation.roomId()).isEqualTo("o1a1d2");
        assertThat(conversation.orderId()).isEqualTo(1L);
        assertThat(conversation.orderCode()).isEqualTo("SH0001");
        assertThat(conversation.orderStatus()).isEqualTo("successful");
        assertThat(conversation.deliveryStatus()).isEqualTo("pending");
        assertThat(conversation.counterpart().userId()).isEqualTo(2L);
        assertThat(conversation.counterpart().name()).isEqualTo("Thabo Mokoena");
        assertThat(conversation.counterpart().role()).isEqualTo("driver");
        assertThat(conversation.lastMessagePreview()).isEqualTo(longContent.substring(0, 120));
        assertThat(conversation.lastMessagePreview()).hasSize(120);
        assertThat(conversation.lastMessageAt()).isEqualTo(sentAt);
        assertThat(conversation.counterpartOnline()).isTrue();
        assertThat(conversation.createdAt()).isEqualTo(createdAt);
        ArgumentCaptor<Collection<String>> candidatesCaptor = ArgumentCaptor.forClass(Collection.class);
        verify(presenceService).onlineAmong(candidatesCaptor.capture());
        assertThat(candidatesCaptor.getValue()).containsExactly("2");
    }

    @Test
    void getConversationsSortsByLastMessageAtThenCreatedAtThenRoomId() throws Exception {
        var service = service();
        var user2 = user(2L, "Thabo Mokoena");
        var user3 = user(3L, "Pieter van der Merwe");
        var user4 = user(4L, "Lerato Dlamini");
        var order1 = order(1L, "SH0001", user2, OrderPaymentStatus.SUCCESSFUL);
        var order2 = order(2L, "SH0002", user3, OrderPaymentStatus.PENDING);
        var order3 = order(3L, "SH0003", user4, OrderPaymentStatus.REVIEW);
        var order4 = order(4L, "SH0004", user2, OrderPaymentStatus.FAILED);
        var order5 = order(5L, "SH0005", user2, OrderPaymentStatus.SUCCESSFUL);
        var buckets = new HashMap<String, RBucket<String>>();
        stubMeta(buckets, "o2a1d3", new ChatRoomMeta("o2a1d3", 2L, 1L, 3L,
                Instant.parse("2026-01-01T00:00:00Z")));
        stubMeta(buckets, "o1a1d2", new ChatRoomMeta("o1a1d2", 1L, 1L, 2L,
                Instant.parse("2026-01-02T00:00:00Z")));
        stubMeta(buckets, "o3a1d4", new ChatRoomMeta("o3a1d4", 3L, 1L, 4L,
                Instant.parse("2026-01-05T00:00:00Z")));
        stubMeta(buckets, "o4a1d2", new ChatRoomMeta("o4a1d2", 4L, 1L, 2L,
                Instant.parse("2026-01-04T00:00:00Z")));
        stubMeta(buckets, "o5a1d2", new ChatRoomMeta("o5a1d2", 5L, 1L, 2L,
                Instant.parse("2026-01-04T00:00:00Z")));
        when(redissonClient.<String>getBucket(anyString()))
                .thenAnswer(invocation -> buckets.get(invocation.getArgument(0)));
        when(redissonClient.<String>getSet("chat:user:1:rooms")).thenReturn(roomIndex);
        when(roomIndex.readAll()).thenReturn(Set.of("o1a1d2", "o2a1d3", "o3a1d4", "o4a1d2", "o5a1d2"));
        when(orderRepository.findAllWithDriverByIdIn(any()))
                .thenReturn(List.of(order1, order2, order3, order4, order5));
        when(userRepository.findAllById(any())).thenReturn(List.of(user2, user3, user4));
        when(presenceService.onlineAmong(any())).thenReturn(List.of());

        var historyO2 = mock(RList.class);
        var historyO1 = mock(RList.class);
        var emptyHistory = mock(RList.class);
        var messageO2 = new ChatMessage("m2", "o2a1d3", "3", "latest",
                Instant.parse("2026-04-01T00:00:00Z"));
        var messageO1 = new ChatMessage("m1", "o1a1d2", "2", "earlier",
                Instant.parse("2026-03-01T00:00:00Z"));
        when(redissonClient.<String>getList("chat:room:o2a1d3:history")).thenReturn(historyO2);
        when(redissonClient.<String>getList("chat:room:o1a1d2:history")).thenReturn(historyO1);
        when(redissonClient.<String>getList("chat:room:o3a1d4:history")).thenReturn(emptyHistory);
        when(redissonClient.<String>getList("chat:room:o4a1d2:history")).thenReturn(emptyHistory);
        when(redissonClient.<String>getList("chat:room:o5a1d2:history")).thenReturn(emptyHistory);
        when(historyO2.readAll()).thenReturn(List.of(objectMapper.writeValueAsString(messageO2)));
        when(historyO1.readAll()).thenReturn(List.of(objectMapper.writeValueAsString(messageO1)));
        when(emptyHistory.readAll()).thenReturn(List.of());

        var conversations = service.getConversations(1L, ChatRole.ADMIN);

        assertThat(conversations)
                .extracting(ConversationResponse::roomId)
                .containsExactly("o2a1d3", "o1a1d2", "o3a1d4", "o4a1d2", "o5a1d2");
        assertThat(conversations.get(0).lastMessageAt()).isEqualTo(messageO2.sentAt());
        assertThat(conversations.get(1).lastMessageAt()).isEqualTo(messageO1.sentAt());
        assertThat(conversations.get(2).lastMessageAt()).isNull();
        assertThat(conversations.get(2).lastMessagePreview()).isNull();
        assertThat(conversations.get(2).deliveryStatus()).isEqualTo("pending");
    }

    @Test
    void getConversationsForDriverListsRoomsIncludingNonPrimaryAdmins() throws Exception {
        var service = service();
        var user1 = user(1L, "Admin Account");
        var user7 = user(7L, "Second Admin");
        var driver3 = user(3L, "Pieter van der Merwe");
        var driver4 = user(4L, "Lerato Dlamini");
        var order2 = order(2L, "SH0002", driver3, OrderPaymentStatus.PENDING);
        var order5 = order(5L, "SH0005", driver4, OrderPaymentStatus.SUCCESSFUL);
        var buckets = new HashMap<String, RBucket<String>>();
        stubMeta(buckets, "o2a1d3", new ChatRoomMeta("o2a1d3", 2L, 1L, 3L,
                Instant.parse("2026-01-01T00:00:00Z")));
        stubMeta(buckets, "o2a7d3", new ChatRoomMeta("o2a7d3", 2L, 7L, 3L,
                Instant.parse("2026-01-02T00:00:00Z")));
        stubMeta(buckets, "o5a1d4", new ChatRoomMeta("o5a1d4", 5L, 1L, 4L,
                Instant.parse("2026-01-03T00:00:00Z")));
        when(redissonClient.<String>getBucket(anyString()))
                .thenAnswer(invocation -> buckets.get(invocation.getArgument(0)));
        when(redissonClient.<String>getSet("chat:user:3:rooms")).thenReturn(roomIndex);
        when(roomIndex.readAll()).thenReturn(Set.of("o2a1d3", "o2a7d3", "o5a1d4"));
        when(orderRepository.findAllWithDriverByIdIn(any())).thenReturn(List.of(order2));
        when(userRepository.findAllById(any())).thenReturn(List.of(user1, user7));
        when(presenceService.onlineAmong(any())).thenReturn(List.of("1"));
        var emptyHistory = mock(RList.class);
        when(redissonClient.<String>getList(anyString())).thenReturn(emptyHistory);
        when(emptyHistory.readAll()).thenReturn(List.of());

        var conversations = service.getConversations(3L, ChatRole.DRIVER);

        assertThat(conversations)
                .extracting(ConversationResponse::roomId)
                .containsExactly("o2a7d3", "o2a1d3");
        assertThat(conversations.get(0).counterpart().userId()).isEqualTo(7L);
        assertThat(conversations.get(0).counterpart().name()).isEqualTo("Second Admin");
        assertThat(conversations.get(0).counterpart().role()).isEqualTo("admin");
        assertThat(conversations.get(0).counterpartOnline()).isFalse();
        assertThat(conversations.get(1).counterpart().userId()).isEqualTo(1L);
        assertThat(conversations.get(1).counterpart().name()).isEqualTo("Admin Account");
        assertThat(conversations.get(1).counterpartOnline()).isTrue();
    }

    @Test
    void requireTicketAccessAllowsParticipantsAndDeniesUnknownNonMemberAndIneligibleRooms() throws Exception {
        var service = service();
        var driver2 = user(2L, "Thabo Mokoena");
        var driver4 = user(4L, "Lerato Dlamini");
        var eligibleOrder = order(1L, "SH0001", driver2, OrderPaymentStatus.SUCCESSFUL);
        var cancelledOrder = order(2L, "SH0002", driver2, OrderPaymentStatus.CANCELLED);
        var buckets = new HashMap<String, RBucket<String>>();
        stubMeta(buckets, "o1a1d2", new ChatRoomMeta("o1a1d2", 1L, 1L, 2L, Instant.now()));
        stubMeta(buckets, "o2a1d2", new ChatRoomMeta("o2a1d2", 2L, 1L, 2L, Instant.now()));
        stubMeta(buckets, "o3a1d4", new ChatRoomMeta("o3a1d4", 3L, 1L, 4L, Instant.now()));
        stubMissingMeta(buckets, "o9a1d2");
        when(redissonClient.<String>getBucket(anyString()))
                .thenAnswer(invocation -> buckets.get(invocation.getArgument(0)));
        when(orderRepository.findDetailedById(1L)).thenReturn(Optional.of(eligibleOrder));
        when(orderRepository.findDetailedById(2L)).thenReturn(Optional.of(cancelledOrder));
        when(orderRepository.findDetailedById(3L)).thenReturn(Optional.empty());

        assertThatCode(() -> service.requireTicketAccess("1", "o1a1d2")).doesNotThrowAnyException();
        assertThatCode(() -> service.requireTicketAccess("2", "o1a1d2")).doesNotThrowAnyException();
        assertThatThrownBy(() -> service.requireTicketAccess("3", "o1a1d2"))
                .isInstanceOf(ChatAccessDeniedException.class)
                .hasMessage("Access denied");
        assertThatThrownBy(() -> service.requireTicketAccess("1", "o9a1d2"))
                .isInstanceOf(ChatAccessDeniedException.class);
        assertThatThrownBy(() -> service.requireTicketAccess("1", "o2a1d2"))
                .isInstanceOf(ChatAccessDeniedException.class);
        assertThatThrownBy(() -> service.requireTicketAccess("1", "o3a1d4"))
                .isInstanceOf(ChatAccessDeniedException.class);
        assertThatThrownBy(() -> service.requireTicketAccess("1", "bad room"))
                .isInstanceOf(ChatAccessDeniedException.class);
        assertThatThrownBy(() -> service.requireTicketAccess("not-a-number", "o1a1d2"))
                .isInstanceOf(ChatAccessDeniedException.class);
    }

    @Test
    void requireSendAccessThrowsUnavailableForUnknownNonMemberAndIneligibleRooms() throws Exception {
        var service = service();
        var user2 = user(2L, "Thabo Mokoena");
        var user3 = user(3L, "Pieter van der Merwe");
        var user4 = user(4L, "Lerato Dlamini");
        var reassignedOrder = order(1L, "SH0001", user3, OrderPaymentStatus.SUCCESSFUL);
        var cancelledOrder = order(2L, "SH0002", user3, OrderPaymentStatus.CANCELLED);
        var buckets = new HashMap<String, RBucket<String>>();
        stubMeta(buckets, "o1a1d2", new ChatRoomMeta("o1a1d2", 1L, 1L, 2L, Instant.now()));
        stubMeta(buckets, "o2a1d3", new ChatRoomMeta("o2a1d3", 2L, 1L, 3L, Instant.now()));
        stubMeta(buckets, "o3a1d4", new ChatRoomMeta("o3a1d4", 3L, 1L, 4L, Instant.now()));
        stubMeta(buckets, "o4a1d2", new ChatRoomMeta("o4a1d2", 4L, 1L, 2L, Instant.now()));
        stubMissingMeta(buckets, "o9a1d2");
        when(redissonClient.<String>getBucket(anyString()))
                .thenAnswer(invocation -> buckets.get(invocation.getArgument(0)));
        when(orderRepository.findDetailedById(1L)).thenReturn(Optional.of(reassignedOrder));
        when(orderRepository.findDetailedById(2L)).thenReturn(Optional.of(cancelledOrder));
        when(orderRepository.findDetailedById(3L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.requireSendAccess("1", "o1a1d2"))
                .isInstanceOf(ChatRoomUnavailableException.class);
        assertThatThrownBy(() -> service.requireSendAccess("1", "o2a1d3"))
                .isInstanceOf(ChatRoomUnavailableException.class);
        assertThatThrownBy(() -> service.requireSendAccess("1", "o3a1d4"))
                .isInstanceOf(ChatRoomUnavailableException.class);
        assertThatThrownBy(() -> service.requireSendAccess("3", "o4a1d2"))
                .isInstanceOf(ChatRoomUnavailableException.class);
        assertThatThrownBy(() -> service.requireSendAccess("1", "o9a1d2"))
                .isInstanceOf(ChatRoomUnavailableException.class);
        assertThatThrownBy(() -> service.requireSendAccess("1", "bad room"))
                .isInstanceOf(ChatRoomUnavailableException.class);
        verify(orderRepository, never()).findDetailedById(4L);
    }

    @Test
    void requireSendAccessAllowsEligibleParticipant() throws Exception {
        var service = service();
        var driver = user(2L, "Thabo Mokoena");
        var order = order(1L, "SH0001", driver, OrderPaymentStatus.SUCCESSFUL);
        var buckets = new HashMap<String, RBucket<String>>();
        stubMeta(buckets, "o1a1d2", new ChatRoomMeta("o1a1d2", 1L, 1L, 2L, Instant.now()));
        when(redissonClient.<String>getBucket("chat:room:o1a1d2:meta"))
                .thenReturn(buckets.get(roomKey("o1a1d2")));
        when(orderRepository.findDetailedById(1L)).thenReturn(Optional.of(order));

        assertThatCode(() -> service.requireSendAccess("1", "o1a1d2")).doesNotThrowAnyException();
        assertThatCode(() -> service.requireSendAccess("2", "o1a1d2")).doesNotThrowAnyException();
        verify(orderRepository, times(2)).findDetailedById(1L);
    }

    @Test
    void getOnlineParticipantIdsSortsNumericAndHandlesMissingMeta() throws Exception {
        var service = service();
        var buckets = new HashMap<String, RBucket<String>>();
        stubMeta(buckets, "o1a10d2", new ChatRoomMeta("o1a10d2", 1L, 10L, 2L, Instant.now()));
        stubMissingMeta(buckets, "o9a1d2");
        when(redissonClient.<String>getBucket(anyString()))
                .thenAnswer(invocation -> buckets.get(invocation.getArgument(0)));
        when(presenceService.onlineAmong(List.of("10", "2"))).thenReturn(List.of("10", "2"));

        assertThat(service.getOnlineParticipantIds("o1a10d2")).containsExactly("2", "10");
        assertThat(service.getOnlineParticipantIds("o9a1d2")).isEmpty();
        assertThat(service.getOnlineParticipantIds("bad room")).isEmpty();
    }

    private void stubMeta(Map<String, RBucket<String>> buckets,
                          String roomId,
                          ChatRoomMeta meta) throws Exception {
        RBucket<String> bucket = mock(RBucket.class);
        when(bucket.get()).thenReturn(objectMapper.writeValueAsString(meta));
        buckets.put(roomKey(roomId), bucket);
    }

    private void stubMissingMeta(Map<String, RBucket<String>> buckets, String roomId) {
        buckets.put(roomKey(roomId), mock(RBucket.class));
    }

    private String roomKey(String roomId) {
        return "chat:room:" + roomId + ":meta";
    }

    private User user(Long id, String name) {
        var user = new User();
        user.setId(id);
        user.setName(name);
        return user;
    }

    private Order order(Long id,
                        String code,
                        User driver,
                        OrderPaymentStatus status) {
        var order = new Order();
        order.setId(id);
        order.setCode(code);
        order.setPaymentStatus(status);
        order.setDeliveryStatus(DeliveryStatus.PENDING);
        order.setDriver(driver);
        return order;
    }

    private ChatRoomService service() {
        return new ChatRoomService(
                orderRepository,
                userRepository,
                roleRepository,
                redissonClient,
                objectMapper,
                presenceService
        );
    }
}
