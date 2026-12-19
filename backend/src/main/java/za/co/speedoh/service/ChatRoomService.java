package za.co.speedoh.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import za.co.speedoh.chat.ChatKeys;
import za.co.speedoh.chat.ChatRole;
import za.co.speedoh.chat.ChatValidation;
import za.co.speedoh.chat.model.ChatMessage;
import za.co.speedoh.chat.model.ChatRoomMeta;
import za.co.speedoh.dto.ChatCounterpartResponse;
import za.co.speedoh.dto.ChatRoomResponse;
import za.co.speedoh.dto.ConversationResponse;
import za.co.speedoh.entity.ModelHasRole;
import za.co.speedoh.entity.Order;
import za.co.speedoh.entity.OrderPaymentStatus;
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
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class ChatRoomService {

    private static final Logger log = LoggerFactory.getLogger(ChatRoomService.class);

    private static final String ADMIN_ROLE = "admin";
    private static final String GUARD_NAME = "web";
    private static final String NO_ACTIVE_ADMIN_MESSAGE = "No active admin account available";
    private static final String CANCELLED_ORDER_MESSAGE = "Cancelled orders cannot start a chat";
    private static final String NO_DRIVER_MESSAGE = "Order has no assigned driver";
    private static final int PREVIEW_MAX_LENGTH = 120;
    private static final Comparator<ConversationResponse> CONVERSATION_COMPARATOR = Comparator
            .comparing(ConversationResponse::lastMessageAt,
                    Comparator.nullsLast(Comparator.<Instant>reverseOrder()))
            .thenComparing(ConversationResponse::createdAt,
                    Comparator.nullsLast(Comparator.<Instant>reverseOrder()))
            .thenComparing(ConversationResponse::roomId);

    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final RedissonClient redissonClient;
    private final ObjectMapper objectMapper;
    private final PresenceService presenceService;

    public ChatRoomService(OrderRepository orderRepository,
                           UserRepository userRepository,
                           RoleRepository roleRepository,
                           RedissonClient redissonClient,
                           ObjectMapper objectMapper,
                           PresenceService presenceService) {
        this.orderRepository = orderRepository;
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.redissonClient = redissonClient;
        this.objectMapper = objectMapper;
        this.presenceService = presenceService;
    }

    public static String roomId(Long orderId, Long adminUserId, Long driverUserId) {
        return "o" + orderId + "a" + adminUserId + "d" + driverUserId;
    }

    @Transactional(readOnly = true)
    public ChatRoomResponse createOrGetRoom(Long callerId, ChatRole callerRole, Long orderId) {
        var order = orderRepository.findDetailedById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order", orderId));
        if (order.getPaymentStatus() == OrderPaymentStatus.CANCELLED) {
            throw new InvalidOrderStateException(CANCELLED_ORDER_MESSAGE);
        }
        var orderDriver = order.getDriver();
        if (Objects.isNull(orderDriver)) {
            throw new InvalidOrderStateException(NO_DRIVER_MESSAGE);
        }
        Long adminUserId;
        Long driverUserId;
        ChatCounterpartResponse counterpart;
        if (callerRole == ChatRole.ADMIN) {
            adminUserId = callerId;
            driverUserId = orderDriver.getId();
            counterpart = new ChatCounterpartResponse(
                    driverUserId,
                    orderDriver.getName(),
                    ChatRole.DRIVER.value()
            );
        } else {
            if (!callerId.equals(orderDriver.getId())) {
                throw new ChatAccessDeniedException();
            }
            var primaryAdmin = resolvePrimaryAdmin();
            adminUserId = primaryAdmin.getId();
            driverUserId = callerId;
            counterpart = new ChatCounterpartResponse(
                    adminUserId,
                    primaryAdmin.getName(),
                    ChatRole.ADMIN.value()
            );
        }
        var roomId = roomId(orderId, adminUserId, driverUserId);
        var meta = new ChatRoomMeta(
                roomId,
                orderId,
                adminUserId,
                driverUserId,
                Instant.now()
                        .truncatedTo(ChronoUnit.MILLIS)
        );
        var storedMeta = storeRoomMeta(meta);
        indexRoomForUsers(roomId, adminUserId, driverUserId);
        var counterpartOnline = presenceService.isOnline(String.valueOf(counterpart.userId()));
        return new ChatRoomResponse(
                roomId,
                orderId,
                order.getCode(),
                counterpart,
                counterpartOnline,
                storedMeta.createdAt()
        );
    }

    @Transactional(readOnly = true)
    public List<ConversationResponse> getConversations(Long callerId, ChatRole callerRole) {
        var roomIds = readRoomIndex(callerId);
        if (roomIds.isEmpty()) {
            return List.of();
        }
        var metas = roomIds.stream()
                .filter(ChatValidation::isValidRoomId)
                .map(this::readMeta)
                .flatMap(Optional::stream)
                .filter(meta -> matchesCaller(meta, callerId, callerRole))
                .toList();
        if (metas.isEmpty()) {
            return List.of();
        }
        var orderIds = metas.stream()
                .map(ChatRoomMeta::orderId)
                .distinct()
                .toList();
        var ordersById = orderRepository.findAllWithDriverByIdIn(orderIds)
                .stream()
                .collect(Collectors.toMap(
                        Order::getId,
                        Function.identity(),
                        (first, second) -> first
                ));
        var eligibleMetas = metas.stream()
                .filter(meta -> isEligible(meta, ordersById.get(meta.orderId())))
                .toList();
        if (eligibleMetas.isEmpty()) {
            return List.of();
        }
        var counterpartIds = eligibleMetas.stream()
                .map(meta -> counterpartId(meta, callerRole))
                .collect(Collectors.toSet());
        var usersById = userRepository.findAllById(counterpartIds)
                .stream()
                .collect(Collectors.toMap(
                        User::getId,
                        Function.identity(),
                        (first, second) -> first
                ));
        var onlineCounterparts = new HashSet<>(presenceService.onlineAmong(
                counterpartIds.stream()
                        .map(String::valueOf)
                        .toList()
        ));
        return eligibleMetas.stream()
                .map(meta -> toConversation(
                        meta,
                        ordersById.get(meta.orderId()),
                        callerRole,
                        usersById,
                        onlineCounterparts
                ))
                .sorted(CONVERSATION_COMPARATOR)
                .toList();
    }

    @Transactional(readOnly = true)
    public void requireTicketAccess(String userId, String roomId) {
        if (!hasAccess(userId, roomId)) {
            throw new ChatAccessDeniedException();
        }
    }

    @Transactional(readOnly = true)
    public void requireSendAccess(String userId, String roomId) {
        if (!hasAccess(userId, roomId)) {
            throw new ChatRoomUnavailableException();
        }
    }

    public List<String> getOnlineParticipantIds(String roomId) {
        if (!ChatValidation.isValidRoomId(roomId)) {
            return List.of();
        }
        var meta = readMeta(roomId);
        if (meta.isEmpty()) {
            return List.of();
        }
        var participants = List.of(
                String.valueOf(meta.get().adminUserId()),
                String.valueOf(meta.get().driverUserId())
        );
        return presenceService.onlineAmong(participants)
                .stream()
                .distinct()
                .sorted(PresenceService::compareUserIds)
                .toList();
    }

    private User resolvePrimaryAdmin() {
        var role = roleRepository.findByNameAndGuardName(ADMIN_ROLE, GUARD_NAME)
                .orElseThrow(() -> new InvalidOrderStateException(NO_ACTIVE_ADMIN_MESSAGE));
        var admins = userRepository.findActiveByRoleIdAndModelType(
                role.getId(),
                ModelHasRole.USER_MODEL_TYPE,
                PageRequest.of(0, 1)
        );
        return admins.stream()
                .findFirst()
                .orElseThrow(() -> new InvalidOrderStateException(NO_ACTIVE_ADMIN_MESSAGE));
    }

    private ChatRoomMeta storeRoomMeta(ChatRoomMeta meta) {
        try {
            var bucket = redissonClient.<String>getBucket(ChatKeys.roomMeta(meta.roomId()));
            var json = serialize(meta);
            if (bucket.trySet(json)) {
                return meta;
            }
            var existingJson = bucket.get();
            if (Objects.isNull(existingJson) || existingJson.isBlank()) {
                throw new ChatStorageException("Unable to read chat room metadata");
            }
            var stored = objectMapper.readValue(existingJson, ChatRoomMeta.class);
            if (!isValidMeta(stored) || !meta.roomId()
                    .equals(stored.roomId())) {
                throw new ChatStorageException("Unable to read chat room metadata");
            }
            return stored;
        } catch (JsonProcessingException ex) {
            log.error("Failed to parse chat room metadata room={}", meta.roomId(), ex);
            throw new ChatStorageException("Unable to read chat room metadata", ex);
        } catch (RuntimeException ex) {
            log.error("Failed to store chat room metadata room={}", meta.roomId(), ex);
            throw asStorageException(ex, "Unable to create chat room");
        }
    }

    private void indexRoomForUsers(String roomId, Long adminUserId, Long driverUserId) {
        try {
            addRoomIndex(String.valueOf(adminUserId), roomId);
            addRoomIndex(String.valueOf(driverUserId), roomId);
        } catch (RuntimeException ex) {
            log.error("Failed to index chat room participants room={}", roomId, ex);
            throw asStorageException(ex, "Unable to create chat room");
        }
    }

    private void addRoomIndex(String userId, String roomId) {
        redissonClient.<String>getSet(ChatKeys.userRooms(userId))
                .add(roomId);
    }

    private Set<String> readRoomIndex(Long userId) {
        try {
            var roomIds = redissonClient.<String>getSet(ChatKeys.userRooms(String.valueOf(userId)))
                    .readAll();
            return Objects.isNull(roomIds) ? Set.of() : roomIds;
        } catch (RuntimeException ex) {
            log.error("Failed to read chat room index userId={}", userId, ex);
            throw asStorageException(ex, "Unable to read chat conversations");
        }
    }

    private Optional<ChatRoomMeta> readMeta(String roomId) {
        String json;
        try {
            json = redissonClient.<String>getBucket(ChatKeys.roomMeta(roomId))
                    .get();
        } catch (RuntimeException ex) {
            log.error("Failed to read chat room metadata room={}", roomId, ex);
            throw asStorageException(ex, "Unable to read chat room metadata");
        }
        if (Objects.isNull(json) || json.isBlank()) {
            return Optional.empty();
        }
        try {
            var meta = objectMapper.readValue(json, ChatRoomMeta.class);
            if (!isValidMeta(meta) || !roomId.equals(meta.roomId())) {
                log.warn("Ignoring malformed chat room metadata room={}", roomId);
                return Optional.empty();
            }
            return Optional.of(meta);
        } catch (JsonProcessingException ex) {
            log.warn("Ignoring malformed chat room metadata room={}", roomId);
            return Optional.empty();
        }
    }

    private boolean isValidMeta(ChatRoomMeta meta) {
        return Objects.nonNull(meta)
                && Objects.nonNull(meta.roomId())
                && !meta.roomId()
                        .isBlank()
                && Objects.nonNull(meta.orderId())
                && Objects.nonNull(meta.adminUserId())
                && Objects.nonNull(meta.driverUserId())
                && Objects.nonNull(meta.createdAt());
    }

    private boolean hasAccess(String rawUserId, String roomId) {
        if (!ChatValidation.isValidRoomId(roomId)) {
            return false;
        }
        var userId = parseUserId(rawUserId);
        if (userId.isEmpty()) {
            return false;
        }
        var meta = readMeta(roomId);
        if (meta.isEmpty()) {
            return false;
        }
        var roomMeta = meta.get();
        var callerId = userId.get();
        if (!callerId.equals(roomMeta.adminUserId()) && !callerId.equals(roomMeta.driverUserId())) {
            return false;
        }
        return orderRepository.findDetailedById(roomMeta.orderId())
                .map(order -> isEligible(roomMeta, order))
                .orElse(false);
    }

    private Optional<Long> parseUserId(String rawUserId) {
        if (Objects.isNull(rawUserId) || rawUserId.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(Long.valueOf(rawUserId));
        } catch (NumberFormatException ex) {
            return Optional.empty();
        }
    }

    private boolean matchesCaller(ChatRoomMeta meta, Long callerId, ChatRole callerRole) {
        return callerRole == ChatRole.ADMIN
                ? callerId.equals(meta.adminUserId())
                : callerId.equals(meta.driverUserId());
    }

    private boolean isEligible(ChatRoomMeta meta, Order order) {
        if (Objects.isNull(order)) {
            return false;
        }
        if (Objects.nonNull(order.getDeletedAt())) {
            return false;
        }
        if (order.getPaymentStatus() == OrderPaymentStatus.CANCELLED) {
            return false;
        }
        var driver = order.getDriver();
        return Objects.nonNull(driver) && Objects.equals(meta.driverUserId(), driver.getId());
    }

    private Long counterpartId(ChatRoomMeta meta, ChatRole callerRole) {
        return callerRole == ChatRole.ADMIN
                ? meta.driverUserId()
                : meta.adminUserId();
    }

    private ConversationResponse toConversation(ChatRoomMeta meta,
                                                Order order,
                                                ChatRole callerRole,
                                                Map<Long, User> usersById,
                                                Set<String> onlineCounterparts) {
        var counterpartId = counterpartId(meta, callerRole);
        var counterpartRole = callerRole == ChatRole.ADMIN
                ? ChatRole.DRIVER
                : ChatRole.ADMIN;
        var counterpartUser = usersById.get(counterpartId);
        var counterpart = new ChatCounterpartResponse(
                counterpartId,
                Objects.isNull(counterpartUser) ? "" : counterpartUser.getName(),
                counterpartRole.value()
        );
        var lastMessage = readLastMessage(meta.roomId());
        var lastMessagePreview = lastMessage.map(ChatMessage::content)
                .filter(Objects::nonNull)
                .map(this::truncatePreview)
                .orElse(null);
        var lastMessageAt = lastMessage.map(ChatMessage::sentAt)
                .orElse(null);
        return new ConversationResponse(
                meta.roomId(),
                meta.orderId(),
                order.getCode(),
                order.getPaymentStatus()
                        .getValue(),
                Objects.isNull(order.getDeliveryStatus()) ? null : order.getDeliveryStatus()
                        .getValue(),
                counterpart,
                lastMessagePreview,
                lastMessageAt,
                onlineCounterparts.contains(String.valueOf(counterpartId)),
                meta.createdAt()
        );
    }

    private Optional<ChatMessage> readLastMessage(String roomId) {
        List<String> entries;
        try {
            entries = redissonClient.<String>getList(ChatKeys.history(roomId))
                    .readAll();
        } catch (RuntimeException ex) {
            log.error("Failed to read chat history room={}", roomId, ex);
            throw asStorageException(ex, "Unable to read chat history");
        }
        if (entries.isEmpty()) {
            return Optional.empty();
        }
        var lastJson = entries.get(entries.size() - 1);
        try {
            return Optional.ofNullable(objectMapper.readValue(lastJson, ChatMessage.class));
        } catch (JsonProcessingException ex) {
            log.warn("Ignoring malformed chat history entry room={}", roomId);
            return Optional.empty();
        }
    }

    private String truncatePreview(String content) {
        return content.length() <= PREVIEW_MAX_LENGTH
                ? content
                : content.substring(0, PREVIEW_MAX_LENGTH);
    }

    private String serialize(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new ChatStorageException("Unable to serialize chat room metadata");
        }
    }

    private ChatStorageException asStorageException(RuntimeException ex, String message) {
        if (ex instanceof ChatStorageException storageException) {
            return storageException;
        }
        return new ChatStorageException(message, ex);
    }
}
