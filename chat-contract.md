# Chat Contract

Source of truth for the backend and the two Angular frontends (admin and portal) chat implementations. All agents must follow it exactly. Only the orchestrator edits this file, and every edit is announced to all agents.

| Run | Date | Plan |
|---|---|---|
| 1 | 2026-12-18 | `tmp/chat-workflow-spec.md` |

## 1. Endpoint and handshake

### 1.1 WebSocket endpoint

- URL: `ws://localhost:9000/chat?room={roomId}&ticket={ticket}` (frontends derive the base from `environment.apiBaseUrl` by replacing `http` with `ws`; production uses `wss`).
- `roomId`: `^[a-zA-Z0-9_-]{1,64}$`. Missing or invalid → close `4002`.
- Auth: short-lived, single-use ticket obtained over HTTP with the existing JWT (see 1.2). Browsers cannot set headers on a WebSocket handshake and the backend is stateless (no session cookie), so the ticket is the handshake credential. The long-lived JWT never appears in a URL.
- Handshake `room` must equal the `roomId` the ticket was issued for. Room check runs first: missing/invalid room → `4002`. Then ticket check: missing, unknown, expired, already used, or room mismatch → `4001`.
- Server derives `userId` and `roomId` from the authenticated ticket/session. The client never sends a `userId`.
- Validation happens before the session is registered (in a `HandshakeInterceptor`, which consumes the ticket and puts `userId`/`roomId` into `session.getAttributes()`). Because browsers only observe application close codes on an established WebSocket connection, the server upgrades the connection and, for an invalid room or invalid ticket, closes the unregistered session immediately in `afterConnectionEstablished` with `4001`/`4002` before sending any frame and before any presence/history/registry side effect. This is the orchestrator's resolution of the rules-file "reject the handshake" wording: rejected sessions must yield close code `4001` or `4002` observable by a browser `WebSocket` client (`CloseEvent.code`).
- Allowed origins: configured, comma-separated, never `*`. Default: `http://localhost:4200,http://localhost:4300` (same origins as `app.cors.allowed-origins`).

### 1.2 Ticket endpoint (HTTP)

- `POST {apiBaseUrl}/api/chat/tickets`
- Auth: existing `Authorization: Bearer <JWT>` header (attached by the existing Angular HTTP interceptor). Any authenticated role (`admin`, `driver`, `customer`) may request a ticket. Add `/api/chat/**` as `authenticated()` in `SecurityConfig` before the role-specific `/api/**` rules; do not change any existing auth rule or token format.
- Request body:

```json
{ "roomId": "general" }
```

- Response `200 OK`:

```json
{ "ticket": "<opaque URL-safe token>", "roomId": "general", "expiresInSeconds": 30 }
```

- Ticket generation: random 32+ bytes, URL-safe (Base64 without padding). Stored in Redis under `chat:ticket:{ticket}` with value JSON `{"userId":"<userId>","roomId":"<roomId>"}` and TTL 30 seconds. Consumed atomically and deleted on first use during the WebSocket handshake (`getAndDelete`).
- Invalid/missing `roomId` → HTTP `400` (`ProblemDetail`, consistent with existing error handling).
- Unauthenticated request → existing `401` behavior.

## 2. Envelope

Every frame is a JSON text message with a `type` field.

### ChatMessage object

```json
{
  "id": "uuid, server-generated",
  "roomId": "string",
  "senderId": "string, decimal user id from the authenticated JWT sub (e.g. \"1\")",
  "content": "string, max 2000 chars",
  "sentAt": "ISO-8601 UTC instant with trailing Z, server-generated (e.g. 2026-12-18T14:03:22.123Z)"
}
```

User identifiers (`senderId`, `ONLINE_USERS.userIds[]`, `PRESENCE.userId`) are always strings matching the JWT `sub`. Frontends compare with `String(currentUser.id)`.

### Client to server

| type | fields | notes |
|---|---|---|
| `MESSAGE` | `content: string` | Server assigns `id`, `senderId`, `sentAt`. `content` must be non-blank and ≤ 2000 characters. |
| `PING` | none | Sent every 30 s while connected. Server does not reply; refreshes presence TTL. |

### Server to client

| type | fields | when |
|---|---|---|
| `ONLINE_USERS` | `userIds: string[]` | Once, right after connect, before `HISTORY`. Current online users in the room, including the joining user's id once registered. |
| `HISTORY` | `messages: ChatMessage[]` | Once, after `ONLINE_USERS`. Oldest first. Max 200. Empty array when there is no history. |
| `MESSAGE` | `message: ChatMessage` | Live, for every new message in the room, including the sender's own echo. |
| `PRESENCE` | `event: "ONLINE" \| "OFFLINE"`, `userId: string` | When a user's connection count in the room goes 0→1 (`ONLINE`) or 1→0 (`OFFLINE`). |
| `ERROR` | `code: string`, `message: string` | Bad input. Connection stays open. |

`ERROR` codes:

| code | meaning | example message |
|---|---|---|
| `4000` | Malformed JSON, unknown frame type, or blank content / invalid message | `Invalid message` |
| `4003` | Content longer than 2000 characters | `Message exceeds 2000 characters` |
| `5000` | Server / Redis failure while handling the frame | `Message could not be sent` |

### Ordering rules

1. Per session, the server sends `ONLINE_USERS`, then `HISTORY`, then live frames (`MESSAGE`, `PRESENCE`). The room topic listener is registered **before** history is read, so no message is lost. Live frames arriving for a session between listener registration and the end of the history send are buffered for that session and flushed after `HISTORY`, deduplicated against the history ids. Subsequent frames are sent in arrival order.
2. Clients dedupe `MESSAGE` and `HISTORY` entries by `id`.
3. Clients render messages in `sentAt` ascending order (tie-break by `id` for determinism).
4. Clients apply `PRESENCE` events idempotently (add/remove from the online user id set).

## 3. Close codes

| Code | Meaning | Client behaviour |
|---|---|---|
| `1000` | Normal close | Do not reconnect. |
| `1011` | Server error | Reconnect with backoff. |
| `4001` | Unauthorized (missing/invalid/expired/used ticket, or room mismatch) | Do not reconnect. Clear the existing session via `AuthService.logout()` and route to `/login`. |
| `4002` | Invalid or missing room | Do not reconnect. Show room error. |
| `4003` | Message too long | As an `ERROR` frame: show error, keep connection. If ever received as a close code: show error and reconnect with backoff (per FR-18, only `1000`, `4001`, `4002` stop reconnection). |

Any other close code (`1006`, `1011`, `4003`, ...) → reconnect with backoff.

## 4. Heartbeat and presence

- Client sends `{"type":"PING"}` every 30 seconds while the socket is open. Timer is cleared on close and on destroy.
- Server treats a connection as live for 60 seconds after its last received frame. Every accepted frame (at minimum `PING`) refreshes the presence TTL.
- Presence is per user per room. A user with two tabs is `ONLINE` until both close (connection count key, 60 s TTL).
- Presence entries expire after the TTL when heartbeats stop, so a crashed node does not leave users online.
- Redis keys and topics (prefix `chat:`; client input never forms a key without room validation):

| Purpose | Key / topic | Type |
|---|---|---|
| Tickets | `chat:ticket:{ticket}` | `RBucket` (JSON value, 30 s TTL) |
| Live fan-out | `chat:room:{roomId}` | `RTopic` |
| Message history | `chat:room:{roomId}:history` | `RList` (trimmed to last 200) |
| Online users | `chat:room:{roomId}:presence` | `RSetCache` (60 s per-entry TTL) |
| Connection count per user | `chat:room:{roomId}:conn:{userId}` | `RAtomicLong` (60 s TTL) |

- One Redis topic listener per room per backend instance, not one per session. Stored listener id removed when the last local session leaves.
- Sends to a single `WebSocketSession` are serialized.

## 5. Limits and reconnect

- Max content length: 2000 characters (Java `String.length()`).
- History storage: last 200 messages. History replay: max 200 messages, oldest first.
- Ticket TTL: 30 seconds, single-use.
- Presence TTL: 60 seconds.
- Heartbeat interval: 30 seconds.
- Client reconnect: exponential backoff starting at 1 s, factor 2, capped at 30 s, jitter ±20 %, give up after 5 consecutive failed attempts and show an offline state. Reset the attempt counter on a successful connection. Each attempt requests a fresh ticket. Treat an HTTP `401` from the ticket endpoint as session expiry handled by the existing interceptor: stop reconnecting (do not loop).

## 6. Backend configuration

All values live under `chat.*` with documented defaults in code/properties; no hardcoded hosts, ports, origins, or limits.

| Property | Default | Notes |
|---|---|---|
| `chat.redis.address` | `redis://127.0.0.1:6379` | Redisson single-server address. Overridable by env (e.g. `SPEEDOH_REDIS_ADDRESS`). |
| `chat.allowed-origins` | `http://localhost:4200,http://localhost:4300` | Comma-separated list; never `*`. |
| `chat.max-content-length` | `2000` | Characters. |
| `chat.history-limit` | `200` | Messages stored and replayed. |
| `chat.presence-ttl` | `60s` | Presence and connection-count TTL. |
| `chat.ticket-ttl` | `30s` | Single-use ticket lifetime. |

`RedissonClient` is a Spring bean with `destroyMethod = "shutdown"`.

## 7. Frontend room and UI contract (applies to `admin` and `portal`)

- Chat routes: admin `/chat`, portal `/driver/chat`. Existing guards remain unchanged.
- Room: route query parameter `room`; default `general` when absent. Both apps use the same default room, so an admin session and a driver portal session in room `general` share the same room. Validate against `^[a-zA-Z0-9_-]{1,64}$` before requesting a ticket; if invalid, show the room error state (same as `4002`) without connecting.
- Auth: reuse existing `AuthService`, `authInterceptor`, and guards. Ticket HTTP call goes through `HttpClient` to `${environment.apiBaseUrl}/api/chat/tickets` with `{ roomId }`, so the existing interceptor attaches the Bearer token. Do not store tokens anywhere new.
- WebSocket layer:
  - Single injectable service (e.g. `ChatSocketService`) handles ticket fetch, socket creation, frame parsing, `PING`, backoff reconnect, and teardown. Components never create a `WebSocket` directly.
  - Socket URL: `${environment.apiBaseUrl.replace(/^http/, 'ws')}/chat?room=${encodeURIComponent(roomId)}&ticket=${encodeURIComponent(ticket)}`.
  - Typed interfaces for `ChatMessage`, every server frame, every client frame, and the ticket request/response. No `any`. Unknown frame types are ignored and logged at debug level.
  - Send `PING` every 30 s while connected.
  - Reconnect policy as in section 5; do not reconnect on close `1000`, `4001`, `4002`.
  - On close `4001`: call existing `AuthService.logout()` and `Router.navigate(['/login'])`.
  - On close `4002`: show room error, no reconnect.
  - Teardown on component destroy: close socket (code `1000`), clear heartbeat and reconnect timers, unsubscribe.
  - Do not send or log message content in logs or telemetry.
- UI (keep the existing layout, CSS classes, and design tokens of `chat.html`/`chat.css`; change the data source and enable interaction):
  - Remove the hardcoded mock conversations and messages.
  - Left panel (`conversation-panel`): online users in the room from `ONLINE_USERS` and `PRESENCE`, rendered in the existing `conversation-item` style, plus the room id as a label/heading.
  - Thread header: room id and visible connection state (`connecting`, `connected`, `reconnecting`, `offline`, `error`).
  - Thread messages: live messages from `HISTORY` and `MESSAGE`, deduped by `id`, sorted by `sentAt`; outgoing when `senderId === String(currentUser.id)`, incoming otherwise; render content with text interpolation only (never `[innerHTML]` with message content); time formatted `HH:mm` local from `sentAt`. Scroll to newest only when the user is near the bottom.
  - Composer: `submit` sends `{"type":"MESSAGE","content":<trimmed text>}` only when connected and content is non-blank; send button disabled while disconnected or content blank; keep the typed text if the send fails or the server rejects it; clear the input when the frame is sent; blank content is not sent; content longer than 2000 characters is not sent and shows the same error text as `ERROR 4003`. Do not optimistically add messages — sent messages appear when the server echoes them.
  - `ERROR` frames are shown as a non-blocking message near the composer; connection stays open.
  - Accessibility: labelled input (`aria-label="Message"`), `aria-live="polite"` on the message list, visible focus state on the send button.
  - `ChangeDetectionStrategy.OnPush`; use the project's existing signals approach.
- Tests (Vitest through `ng test`; the project has no ESLint target — build + tests are the gates):
  - Unit test the socket service with a fake WebSocket: frame parsing, unknown-frame handling, ticket fetch failure/backoff, reconnect backoff and cap, no reconnect on `1000`/`4001`/`4002`, `PING` timer, cleanup on destroy.
  - Unit test the chat component: history + live dedupe and ordering, send disabled while disconnected, submit sends `MESSAGE` and clears input, presence list updates from `ONLINE_USERS`/`PRESENCE`, error frame display, `4001` routes to `/login`, `4002` shows room error.
  - Update the existing static chat page specs to assert the interactive behavior. Do not skip or delete coverage to get green. Mock WebSocket with a fake; no real server in unit tests.

## 8. Out of scope

- Typing indicators.
- Read receipts.
- Message editing and deletion.
- Multi-room administration, moderation, or database persistence beyond Redis.

## 9. Ownership

| Agent | May change | May not change |
|---|---|---|
| backend-chat-implementer | `backend/` | This contract, `admin/`, `portal/`, `tmp/` |
| frontend-chat-implementer (admin) | `admin/` | This contract, `backend/`, `portal/`, `tmp/` |
| frontend-chat-implementer (portal) | `portal/` | This contract, `backend/`, `admin/`, `tmp/` |

## 10. Change log

| Date | Change | Announced to |
|---|---|---|
| 2026-12-18 | Initial contract | All three agents |
