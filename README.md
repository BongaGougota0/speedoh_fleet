# Speedoh Fleet

Speedoh Fleet is a logistics and fleet-management platform: a Spring Boot backend API, an Angular admin dashboard, an Angular customer/driver portal, and a browser-driven automation testing service. It covers order management, fleet/vehicle administration, live driver tracking on a map (Redis-backed), real-time order chat with presence (WebSocket + Redis), and scheduled Playwright automation with screenshot reports.

| Module | Stack | Port | Purpose |
|---|---|---|---|
| `backend/` | Spring Boot 3.4.1, Java 21, PostgreSQL, Flyway, Redis (Redisson), Spring Security (RS256 JWT), WebSocket | `9000` | REST API, auth, orders, fleet, chat, live tracking, automation proxy |
| `admin/` | Angular 22 (standalone, signals), Leaflet, Vitest | `4200` | Admin dashboard, orders, fleet, chat, live tracking, automation pages |
| `portal/` | Angular 22 (standalone, signals), Vitest | `4300` | Customer orders and driver deliveries/chat |
| `automation_testing/` | Spring Boot 4.2.1, Java 21, Quartz, Playwright 1.54.0, Liquibase | `8080` | Scheduled browser scenarios, reports and screenshots |
| PostgreSQL | `speedoh` database | `5432` | Shared database (backend owns Flyway migrations; automation owns Liquibase migrations) |
| Redis | `redis://127.0.0.1:6379` | `6379` | Fleet GEO locations, pub/sub events, chat history/presence, WebSocket tickets |

> The deep guide for the automation project lives in [`automation_testing/README.md`](automation_testing/README.md). The chat wire contract is in [`chat-contract.md`](chat-contract.md).

## Contents

1. [Architecture](#architecture)
2. [Repository layout](#repository-layout)
3. [Features](#features)
4. [Getting started](#getting-started)
5. [Backend API and security](#backend-api-and-security)
6. [Skill: Redis live monitoring of the fleet](#skill-redis-live-monitoring-of-the-fleet)
7. [Skill: Live chat](#skill-live-chat)
8. [Skill: Quick automation scaffold for testing](#skill-quick-automation-scaffold-for-testing)
9. [Skill: Using automation to test](#skill-using-automation-to-test)
10. [Testing](#testing)
11. [Troubleshooting](#troubleshooting)
12. [Further reading](#further-reading)

---

## Architecture

```
                         ┌──────────────────────────────┐
                         │        backend (9000)        │
  admin (4200)  ──REST──>│  /api/auth, /api/orders,     │<──REST── portal (4300)
  (JWT admin)            │  /api/vehicles, /api/drivers,│          (JWT driver/customer)
                         │  /api/chat/**, /api/fleet/** │
  admin (4200)  ──WS────>│  /chat, /presence, /fleet    │<──WS──── portal (4300)
                         │  /api/automation/** (proxy)  │
                         └───────┬──────────────┬───────┘
                                 │              │
                          PostgreSQL         Redis (Redisson)
                          speedoh DB         GEO positions, pub/sub topics,
                          (Flyway V1-V4)     chat history/presence, tickets
                                 ▲
                                 │             automation_testing (8080)
                                 │             - /api/automation/** (REST, no auth)
                                 │             - Quartz one-shot cron scheduler
                                 └──────────── - Playwright/Chromium driving admin + portal
                                               - Liquibase tables + report screenshots
```

- Both Angular apps use `environment.apiBaseUrl = http://localhost:9000` (`admin/src/environments/environment.ts`, `portal/src/environments/environment.ts`).
- The admin automation pages call `http://localhost:8080/api/automation` directly (`admin/src/app/core/automation/automation.service.ts`). The backend also exposes an admin-JWT-protected proxy at `/api/automation/**` that forwards to `automation.base-url` (default `http://localhost:8080`).
- `automation_testing` is a separate Spring Boot service that drives the running admin and portal in Chromium; it reads/writes its own tables in the same `speedoh` database and stores screenshots on disk.

---

## Repository layout

| Path | Contents |
|---|---|
| `backend/src/main/java/za/co/speedoh/controller/` | REST controllers: `AuthController`, `OrderController`, `ClientOrderController`, `DriverOrderController`, `DriverLocationController`, `VehiclesController`, `DriversController`, `CarMakesController`, `PackageTypesController`, `ClientReferenceController`, `ChatRoomController`, `ChatTicketController`, `PresenceTicketController`, `FleetTicketController`, `AutomationController` |
| `backend/src/main/java/za/co/speedoh/chat/` | Chat WebSocket handler, handshake interceptor, room/session registry, message models, close/error codes, Redis keys |
| `backend/src/main/java/za/co/speedoh/fleet/` | Fleet WebSocket handler, session registry, validation, Redis keys, frames |
| `backend/src/main/java/za/co/speedoh/service/` | Business logic (`OrderService`, `DriverLocationService`, `FleetLocationService`, `ChatRoomService`, `ChatService`, `PresenceService`, `AutomationService`, ...) |
| `backend/src/main/resources/db/migration/` | Flyway migrations `V1__create_schema.sql` to `V4__portal_support.sql` |
| `admin/src/app/pages/` | Routes: landing, login, `orders`, `fleet`, `chat`, `live-tracking`, `automation/create`, `automation/jobs`, `automation/tests/:jobId`, `automation/tests/:jobId/reports/:reportId` |
| `portal/src/app/pages/` | Routes: login, `client/orders/new`, `client/orders`, `driver/deliveries`, `driver/chat` |
| `automation_testing/` | Quartz + Playwright automation service; see `automation_testing/README.md` |
| `chat-contract.md` | Detailed chat REST/WebSocket/Redis contract |

---

## Features

### Admin dashboard (`admin`, `http://localhost:4200`)
- **Orders** (`/orders`): order table, search, status changes, cancel, open order chat.
- **Vehicles / Fleet** (`/fleet`): vehicle and driver management.
- **Chat** (`/chat`): order-scoped conversations with message history and online presence.
- **Live tracking** (`/live-tracking`): Leaflet map showing online drivers with animated markers, 15 km viewport circle, connection status badge.
- **Automation** (`/automation/create`, `/automation/jobs`, `/automation/tests/:jobId`, `/automation/tests/:jobId/reports/:reportId`): create one-shot automation jobs, view test runs, drill into report screenshots in an album-style page with an image viewer modal.

### Customer and driver portal (`portal`, `http://localhost:4300`)
- **Customer**: create a new order (`/client/orders/new`) and view order history (`/client/orders`).
- **Driver** (`/driver/deliveries`, `/driver/chat`): geolocation-gated driver area that broadcasts current location to the backend and lists assigned deliveries; order chat with admin.
- Route guards protect by role (`customerRoleGuard`, `driverRoleGuard`); drivers must grant browser geolocation before the shell renders.

### Backend API (`backend`, `http://localhost:9000`)
- Stateless JWT authentication (RS256; issuer `speedoh`, 24 h expiry, dev keys in `src/main/resources/keys/`).
- Orders workflow (admin, client, driver), reference data, vehicles/drivers.
- Live fleet location storage in PostgreSQL + Redis GEO and WebSocket streaming to the admin map.
- Real-time chat rooms backed by Redis history/pub-sub plus a global presence service.
- Automation proxy endpoints (`/api/automation/**`) with problem-detail error handling.

### Automation service (`automation_testing`, `http://localhost:8080`)
- REST API to list scenarios, create jobs, list jobs/reports/screenshots/images.
- Quartz scheduling: each job has a cron expression but fires **once** at the next matching time; create a new job for another run.
- Playwright scenarios: live driver monitoring, admin/driver chat, a minimal login scaffold, and an order-placement placeholder.
- Screenshot capture during steps/failures and report storage in PostgreSQL.

---

## Getting started

### Prerequisites

- Java 21 and Maven. Use the system `mvn`; the Maven wrapper in `automation_testing` is incomplete (`./mvnw` fails because `.mvn/wrapper/maven-wrapper.properties` is missing).
- Node.js and npm (Angular 22 apps; `admin` and `portal` each have `npm start`).
- PostgreSQL running locally with a `speedoh` database.
- Redis running locally on `127.0.0.1:6379` (required for fleet live tracking, chat, presence, and tickets).
- Chromium for Playwright: `/snap/bin/chromium` is configured via `sim.browserExecutable`; leave it blank to use Playwright's bundled browser (only if installed).

### Environment variables

| Variable | Used by | Default / notes |
|---|---|---|
| `SPEEDOH_DB_URL` | backend, automation_testing | `jdbc:postgresql://localhost:5432/speedoh` |
| `SPEEDOH_DB_USERNAME` | backend (required), automation_testing (default `postgres`) | backend `application.properties` has no fallback; set it in environment/`.env` |
| `SPEEDOH_DB_PASSWORD` | backend (required), automation_testing (default `root`) | set it in environment/`.env` for backend |
| `SPEEDOH_CORS_ALLOWED_ORIGINS` | backend (required), automation_testing (default `http://localhost:4200,http://localhost:4300`) | comma-separated origins, e.g. `http://localhost:4200,http://localhost:4300` |
| `SPEEDOH_JWT_PRIVATE_KEY_LOCATION` / `SPEEDOH_JWT_PUBLIC_KEY_LOCATION` | backend | default `classpath:keys/dev-private.pem` / `dev-public.pem` |
| `AUTOMATION_SERVICE_BASE_URL` | backend | default `http://localhost:8080` (automation proxy) |
| `AUTOMATION_SERVICE_CONNECT_TIMEOUT` / `AUTOMATION_SERVICE_READ_TIMEOUT` | backend | defaults `2s` / `10s` |
| `SCREENSHOT_DIR` (or JVM `-Dscreenshot.dir`) | automation_testing | default `~/screenshots` |

Backend `application.properties` uses `spring-dotenv`, so a local `.env` in `backend/` is picked up if present.

### Databases and migrations

- **Backend** runs Flyway on startup (`spring.flyway.enabled=true`, `classpath:db/migration`), migrating the shared `speedoh` database through `V1`–`V4`.
- **automation_testing** runs Liquibase on startup (`src/main/resources/db/changelog/db.changelog-master.xml`, changesets `001-create-automation-testing-tables.xml` and `002-allow-multiple-jobs-per-scenario.xml`) using tracking tables `DATABASE_CHANGELOG` / `DATABASE_CHANGELOG_LOCK`. Both services use `spring.jpa.hibernate.ddl-auto=validate`.
- Never edit an applied migration/changeset; add a new one.

### Seed data and demo accounts

Backend `V3__seed_demo_data.sql` seeds demo users (password for all: `Speedoh@123`) and orders `SH0001`–`SH0005`:

| Role | Email |
|---|---|
| Admin | `admin@speedoh.co.za` |
| Driver | `thabo.mokoena@speedoh.co.za` |
| Driver | `pieter.vandermerwe@speedoh.co.za` |
| Driver | `lerato.dlamini@speedoh.co.za` |

`automation_testing/src/main/resources/users.csv` contains the same admin/driver accounts and password used by simulation scenarios.

### Start order

```bash
# 1. Start PostgreSQL (speedoh DB) and Redis on 127.0.0.1:6379

# 2. Backend API on 9000 (applies Flyway migrations)
cd backend
mvn spring-boot:run

# 3. Admin dashboard on 4200
cd admin
npm install
npm start

# 4. Portal on 4300
cd portal
npm install
npm start

# 5. Automation service on 8080 (applies Liquibase migrations)
cd automation_testing
mvn spring-boot:run
```

Open the admin app at `http://localhost:4200` and the portal at `http://localhost:4300`.

---

## Backend API and security

JWT is issued by `POST /api/auth/login` (public) and sent as `Authorization: Bearer <token>`. `GET /api/auth/me` returns the current user. Role rules (`SecurityConfig`):

| Path | Access |
|---|---|
| `POST /api/auth/login`, `OPTIONS /**`, `GET /uploads/**` | Public |
| `GET /api/auth/me` | Any authenticated user |
| `/api/chat/**`, `/api/presence/**` | `ADMIN` or `DRIVER` |
| `/api/client/**` | `CUSTOMER` |
| `/api/driver/**` | `DRIVER` |
| `/api/fleet/**`, all other `/api/**` (orders, vehicles, drivers, reference data, automation proxy) | `ADMIN` |

| Method | Path | Purpose |
|---|---|---|
| POST | `/api/auth/login` | Email/password login, returns JWT and user info |
| GET | `/api/auth/me` | Current authenticated user |
| GET/PUT | `/api/orders`, `/api/orders/{id}` | Admin order list/detail/update |
| POST | `/api/orders/{id}/cancel` | Cancel an order (admin) |
| POST/GET | `/api/client/orders`, `/api/client/orders/{id}` | Customer create/list/view own orders |
| GET | `/api/client/package-types`, `/api/client/delivery-zones` | Customer order form reference data |
| GET | `/api/driver/orders` | Driver's assigned orders |
| POST | `/api/driver/orders/{id}/complete` | Driver completes an order |
| PUT / DELETE | `/api/driver/location` | Driver broadcasts / clears current location |
| GET/POST/PUT | `/api/vehicles`, `/api/vehicles/{id}`, `/api/drivers`, `/api/drivers/{id}` | Fleet and driver management |
| GET | `/api/car-makes`, `/api/package-types` | Reference data |
| POST/GET | `/api/chat/rooms`, `/api/chat/conversations` | Get/create order chat room, list conversations |
| POST | `/api/chat/tickets`, `/api/presence/tickets`, `/api/fleet/tickets` | One-time WebSocket tickets (30 s TTL) |
| GET/POST | `/api/automation/**` | Admin-JWT proxy to `automation_testing` (scenarios, jobs, reports, screenshots) |

Backend errors use RFC 7807 `ProblemDetail` responses from the global exception handler; the automation service uses its own `ApiError {status, error, message}` shape.

---

## Skill: Redis live monitoring of the fleet

The live-tracking feature shows online drivers on the admin Leaflet map in near real time. It combines browser geolocation, PostgreSQL persistence, Redis GEO/pub-sub, a WebSocket stream, and a Playwright scenario that proves it works end to end.

### How it works

1. **Driver portal geolocation** (`portal/src/app/pages/driver/driver-area/driver-area.ts`)
   - On entering `/driver/*`, the browser calls `navigator.geolocation.getCurrentPosition` (high accuracy, 10 s timeout), then `watchPosition`.
   - Coordinates are rounded to 7 decimals and sent immediately with `PUT /api/driver/location`; a **30-second interval** (`BROADCAST_INTERVAL_MS = 30_000`) re-sends the latest position.
   - On logout or geolocation denial, the portal calls `DELETE /api/driver/location`; transient errors retry after 10 s.
   - Request body: `{"latitude": number, "longitude": number}`, validated to `[-90,90]`, `[-180,180]`, 7 decimal places.

2. **Backend storage** (`DriverLocationService`, `FleetLocationService`)
   - `PUT /api/driver/location` upserts the driver row in PostgreSQL `driver_locations`, marks the user online, and calls `FleetLocationService.storeLocation`:
     - `GEOADD fleet:locations:geo <lng> <lat> <driverId>` (member is the driver id string; Redis GEO max latitude ±85.05112878 is clamped)
     - `HSET fleet:locations:updated <driverId> <updatedAt ISO instant>`
     - `PUBLISH fleet:events {"type":"LOCATION","location":{...}}`
   - `DELETE /api/driver/location` removes the row, sets `is_online = false`, deletes the GEO/map entries, and publishes `{"type":"REMOVED","driverId":...}`.
   - Defaults (`FleetProperties`): `fleet.stale-after=2m`, `fleet.ticket-ttl=30s`, `fleet.max-radius-km=50`; Redis address uses `chat.redis.address` default `redis://127.0.0.1:6379`.

3. **Fleet WebSocket** (`/fleet`)
   - Admin requests a ticket: `POST /api/fleet/tickets` (admin JWT) → `{ticket, expiresInSeconds}` stored at `fleet:tickets:{ticket}` with 30 s TTL, consumed once at handshake.
   - Connect to `ws://localhost:9000/fleet?ticket={ticket}` (invalid ticket closes `4001`).
   - Client sends `{"type":"VIEWPORT","latitude":...,"longitude":...,"radiusKm":...}` (max 50 km) and periodic `{"type":"PING"}`; server replies `SNAPSHOT` from Redis GEO search within the viewport (filtering entries older than `fleet.stale-after`) and pushes live `LOCATION` frames from `fleet:events` only to sessions whose viewport contains the point.
   - Server frames: `SNAPSHOT`, `LOCATION`, `REMOVED` (driver deleted, or moved outside viewport), `ERROR` (`INVALID_FRAME`, `INVALID_VIEWPORT`, `STORAGE_UNAVAILABLE`).
   - `FleetSessionRegistry` keeps one Redis listener per backend instance while `/fleet` sessions exist; sends per session are synchronized and failed sessions are removed.

4. **Admin map** (`admin/src/app/pages/live-tracking/`)
   - Leaflet + OpenStreetMap centered on Johannesburg `[-26.2041, 28.0473]`, initial zoom 12, 15 km radius circle (`FLEET_SEARCH_RADIUS_KM = 15`).
   - `FleetSocketService` obtains the ticket, opens `/fleet`, sends the initial `VIEWPORT`, re-sends it on `moveend`, heartbeats every 30 s, and reconnects with exponential backoff (max 5 attempts; close `4001` logs out).
   - `FleetMarkerLayer` renders `.fleet-marker` DivIcons titled with the driver name, animates position updates over 1 s with `requestAnimationFrame` (reduced-motion respected), and sweeps stale markers after 120 s (`FLEET_STALE_AFTER_MS`) every 15 s.
   - The connection badge uses `.fleet-status[data-state='connected']`; the map container is `#mapContainer.leaflet-container`.

### Redis keys and topics (fleet)

| Key / topic | Type | Purpose |
|---|---|---|
| `fleet:locations:geo` | GEO | Driver coordinates, member = driver id |
| `fleet:locations:updated` | Map | Driver id → last update instant |
| `fleet:events` | Pub/Sub topic | `LOCATION` and `REMOVED` frames |
| `fleet:tickets:{ticket}` | Bucket, 30 s TTL | One-time WebSocket ticket |

### Automated coverage

`SimulateLiveDriverMonitoring` (`automation_testing/.../quartz/SimulateLiveDriverMonitoring.java`) launches one Playwright browser context per driver with geolocation permission and one admin context. All drivers start at the shared route origin (`route.waypoints` first point) and move along the route loop at `sim.stepMeters=40` per `sim.tickMillis=2000` (20 m/s), so by the first 30 s portal broadcast they have covered ~600 m (≥ 0.5 km; ~1.2 km over the 60 s window). The admin opens `/live-tracking`, waits for the connected status and all driver markers, captures `live-tracking-connected-<token>`, waits for any marker style change ("evident movement"; no map distance measurement), releases the drivers to stop moving, captures `live-tracking-moved-<token>`, and re-verifies the moved marker. Drivers keep their sessions open until the admin finishes. Full details: `automation_testing/README.md` §6.

---

## Skill: Live chat

Chat is scoped to an order's admin–driver pair, backed by Redis for history, fan-out, tickets and presence, and delivered over dedicated WebSockets. The complete protocol is in [`chat-contract.md`](chat-contract.md).

### Rooms and REST

Room id format: `o<orderId>a<adminUserId>d<driverUserId>` (e.g. `o1a1d2`).

| Method | Path | Access | Purpose |
|---|---|---|---|
| POST | `/api/chat/rooms` | Admin or driver | `{"orderId":...}` → room metadata, counterpart, online flag (idempotent; rejects cancelled orders / unassigned driver with `409`, wrong driver `403`) |
| GET | `/api/chat/conversations` | Admin or driver | List of conversations with counterpart, order/delivery status, last message preview/time, online flag |
| POST | `/api/chat/tickets` | Admin or driver | `{"roomId":"o1a1d2"}` → `{ticket, roomId, expiresInSeconds}` (30 s, single use) |
| POST | `/api/presence/tickets` | Admin or driver | Empty body → `{ticket, expiresInSeconds}` for `/presence` |

Redis room storage: `chat:room:{roomId}:meta` (room metadata), `chat:user:{userId}:rooms` (user room index), `chat:ticket:{ticket}` (ticket bucket TTL 30 s).

### Chat WebSocket (`/chat`)

1. Request a ticket, then connect to `ws://localhost:9000/chat?room={roomId}&ticket={ticket}`. Allowed origins come from `chat.allowed-origins` (default admin + portal origins; never `*`).
2. Handshake consumes the ticket (`getAndDelete`), validates room access, and stores `userId`/`roomId` in session attributes. Close codes: `4002` invalid room, `4001` invalid/expired ticket or room mismatch, `1011` server error.
3. On join: register the local room listener **before** reading history, send `ONLINE_USERS`, replay `HISTORY` (oldest first, max 200), then flush buffered live frames deduplicated by message id.
4. Frames (JSON envelope with `type`):

| Direction | Type | Shape / notes |
|---|---|---|
| client → server | `MESSAGE` | `{"type":"MESSAGE","content":"..."}` — non-blank, max 2000 chars; server sets `id` (UUID), `senderId`, `sentAt` |
| client → server | `PING` | `{"type":"PING"}` every 30 s |
| server → client | `ONLINE_USERS` | `{"type":"ONLINE_USERS","userIds":["1","2"]}` |
| server → client | `HISTORY` | `{"type":"HISTORY","messages":[ChatMessage...]}` |
| server → client | `MESSAGE` | `{"type":"MESSAGE","message":{id,roomId,senderId,content,sentAt}}` — includes sender echo via Redis topic |
| server → client | `PRESENCE` | `{"type":"PRESENCE","event":"ONLINE"\|"OFFLINE","userId":"..."}` |
| server → client | `ERROR` | `{"type":"ERROR","code":"...","message":"..."}` (`4000` invalid frame, `4003` too long, `4004` room unavailable, `5000` server/Redis failure) |

5. Delivery order: validate → append to `chat:room:{roomId}:history` and trim to last `chat.history-limit=200` → publish to `chat:room:{roomId}` topic. One Redis listener per room per backend instance, removed when the last local session leaves; per-session sends are synchronized.

### Presence (`/presence`)

Global per-user presence (across admin and portal tabs) on its own WebSocket:

- `POST /api/presence/tickets` → ticket at `chat:presence-ticket:{ticket}` TTL 30 s.
- Connect `ws://localhost:9000/presence?ticket={ticket}`; server increments `chat:presence:conn:{userId}` (RAtomicLong TTL 60 s), adds to `chat:presence:online` (RSetCache TTL 60 s), returns `ONLINE_USERS`, and publishes `PRESENCE` ONLINE/OFFLINE events to `chat:presence:events` and the user's room topics.
- Clients send `{"type":"PING"}` every 30 s to refresh TTL; offline is published only when the connection count drops to zero.

### Redis keys and topics (chat/presence)

| Key / topic | Type | Notes |
|---|---|---|
| `chat:ticket:{ticket}` | Bucket | 30 s TTL, single use |
| `chat:presence-ticket:{ticket}` | Bucket | 30 s TTL, single use |
| `chat:room:{roomId}` | Pub/Sub topic | Message/presence fan-out |
| `chat:room:{roomId}:history` | List | Bounded to last 200 messages |
| `chat:room:{roomId}:meta` | Bucket | Room metadata |
| `chat:user:{userId}:rooms` | Set | Rooms involving a user |
| `chat:presence:conn:{userId}` | AtomicLong | Connection count, TTL 60 s |
| `chat:presence:online` | RSetCache | Online users, TTL 60 s |
| `chat:presence:events` | Pub/Sub topic | Global presence events |

Configuration defaults (`ChatProperties`, prefix `chat`): `chat.redis.address=redis://127.0.0.1:6379`, `chat.allowed-origins=http://localhost:4200,http://localhost:4300`, `chat.max-content-length=2000`, `chat.history-limit=200`, `chat.presence-ttl=60s`, `chat.ticket-ttl=30s`.

### Frontends and automated coverage

- Admin `/chat` and portal `/driver/chat` request tickets, open `/chat` and `/presence`, send heartbeats, dedupe/order messages by id/sentAt, show presence dots/badges, and reconnect with exponential backoff (close `4001` logs out).
- `SimulateDriverAdminChat` provisions admin + driver pairs, opens each order's chat from the admin orders page and the driver chat page, waits for the connected thread title and counterpart online indicator, exchanges tokenised messages (`[run <token> / <orderCode>]`), re-checks presence, and captures `admin-chat-open-<order>`, `admin-messages-<order>`, `driver-chat-open-<order>`, `driver-messages-<order>` screenshots.

---

## Skill: Quick automation scaffold for testing

`automation_testing` is a standalone Spring Boot service (port 8080) that schedules and runs browser scenarios.

### How jobs flow

1. **Create job** — `POST /api/automation/jobs` with `{name, description, expression, clazzJndi}`. Name must be unique; expression is normalized by `CronExpressionNormalizer` (5-field Unix cron or 6/7-field Quartz); `clazzJndi` must be a simple name of a public concrete `QuartzProcessor` subclass in `automation.testing.speedoh.quartz`.
2. **Schedule** — the job row is saved as `Ready`; `SchedularService` registers a Quartz job keyed by name with a **one-shot** cron trigger `startAt(nextFire)` / `endAt(nextFire + 1 ms)`. The trigger fires once at the next matching time and is removed by Quartz.
3. **Run** — when the trigger fires, the job is claimed atomically `Ready → In Progress` (non-`Ready` rows are skipped). Framework scenarios use `SimulationRunService.runJob` + `SimulationRunner` (`SimulatedUser`, `ScenarioContext`, Playwright sessions); simple scenarios manage the claim/report themselves.
4. **Record** — a `Report` row is created per run and finalized as `Completed` or `Failed` (failure message stored in `description`, failure screenshot named `failure-<email>-<step>`); the job row becomes `Completed`/`Failed`. Screenshots are JSON `{message, imagePath}` entries on the report and PNG files under `~/screenshots/<yyyy-MM-dd>/` (override with `SCREENSHOT_DIR` / `-Dscreenshot.dir`).
5. **View** — admin **Reports** (`/automation/jobs`), test album (`/automation/tests/:jobId`), and report detail (`/automation/tests/:jobId/reports/:reportId`) show paginated reports and a screenshot card grid with an image modal.

### Scenario classes in `automation_testing/.../quartz/`

| Class | Style | What it does |
|---|---|---|
| `SimulateAdminDriverChat` | **Simple standalone scaffold** | Claims the job, creates the report, launches Chromium, logs into admin (`4200`) and portal (`4300`) with geolocation permission, captures `admin-logged-in` and `portal-logged-in`, and leaves a clearly marked TODO block for your own steps. |
| `SimulateLiveDriverMonitoring` | Framework | Drivers start at the route origin and move along the route loop at 20 m/s; admin observes markers on `/live-tracking` and captures movement screenshots. |
| `SimulateDriverAdminChat` | Framework | Admin + driver pairs open order chat, verify online presence, and exchange messages with screenshots. |
| `SimulateOrderPlacement` | Placeholder | Minimal job that marks itself `Completed`; no browser or report. |

### Where to write your own test

Open `automation_testing/src/main/java/automation/testing/speedoh/quartz/SimulateAdminDriverChat.java` and edit `runScenario` after the two logins (the `// Write your scenario below.` block):

```java
// adminPage  -> logged-in admin app at http://localhost:4200
// portalPage -> logged-in driver/customer portal at http://localhost:4300
adminPage.locator("xpath=//a[normalize-space()='Orders']").click();
portalPage.locator("xpath=//a[normalize-space()='Deliveries']").click();
screenshot(adminPage, "admin-orders", screenshots);
```

- Playwright locators support XPath (`xpath=...`), CSS, text/role selectors; wait with `locator.waitFor(...)` / `page.waitForURL(...)` instead of sleeping.
- Use `screenshot(page, "label", screenshots)` to attach images to the report; keep `Page`/`BrowserContext` cleanup inside try-with-resources (already handled by the scaffold).
- The scaffold logs in as `admin@speedoh.co.za` and `thabo.mokoena@speedoh.co.za` using `users.password` from `config.properties`; edit constants or read other users from `users.csv` if needed.
- Selectors shared by framework scenarios live in `automation_testing/.../selectors/Selectors.java`; reusable page objects live in `.../pages/`.

### Visible vs headless browsers

In `automation_testing/src/main/resources/config.properties`:

```properties
sim.headless=true            # set to false to watch Chromium windows live
sim.browserExecutable=/snap/bin/chromium
```

Set `sim.headless=false` and restart the automation service to watch the scenario interact with the apps (the live tracking scenario opens 4 windows: admin + 3 drivers). Headed Chromium needs the desktop display (`DISPLAY`). See `automation_testing/README.md` §3 for all config keys and defaults.

---

## Skill: Using automation to test

### From the admin UI

1. Log in at `http://localhost:4200/login` as `admin@speedoh.co.za` / `Speedoh@123`.
2. Open **Automation → Create Automation Test** (`/automation/create`).
3. Fill in a unique **Name**, optional **Description**, **Run at (cron expression)**, and choose a **Scenario** (loaded from `GET /api/automation/scenarios`).
4. Submit — you are redirected to **Automation Reports** (`/automation/jobs`). Click a test row to see its run reports (`/automation/tests/:jobId`), then click a run to see status, failure message, and the screenshot album with the image viewer.

### From the API

```bash
# Create a one-shot live monitoring job that runs at the next minute boundary
curl -sS -X POST http://localhost:8080/api/automation/jobs \
  -H 'Content-Type: application/json' \
  -d '{
    "name": "live-monitoring-run-01",
    "description": "Drivers start at the origin and move >= 0.5 km",
    "expression": "*/1 * * * *",
    "clazzJndi": "SimulateLiveDriverMonitoring"
  }'

# Job status (Ready -> In Progress -> Completed/Failed)
curl -sS http://localhost:8080/api/automation/jobs/1

# Runs for that job (newest first, paginated)
curl -sS 'http://localhost:8080/api/automation/jobs/1/reports?page=0&size=10'

# Report detail, paginated screenshots, and one image
curl -sS http://localhost:8080/api/automation/reports/<reportId>
curl -sS 'http://localhost:8080/api/automation/reports/<reportId>/screenshots?page=0&size=12'
curl -sS -o shot.png http://localhost:8080/api/automation/reports/<reportId>/images/0
```

To go through the backend proxy with an admin JWT, use `http://localhost:9000/api/automation/...` with `Authorization: Bearer <token>`.

### Cron and one-shot timing

- Each job runs **once**, at the next time matching its expression. Create a new job (new unique name) for another run; multiple jobs may use the same scenario.
- Accepted formats: 5-field Unix (`minute hour day month weekday`, e.g. `*/1 * * * *` for the next minute boundary) and 6/7-field Quartz (`second minute hour day month weekday [year]`, e.g. `0 0 12 * * ?` for the next 12:00). 5-field expressions are normalised to Quartz (`0 */1 * * * ?`).
- Expressions are evaluated in the server's local time zone.
- Quartz uses the in-memory store: pending triggers are lost when `automation_testing` restarts; existing DB rows stay `Ready`. Create a new job after a restart.
- The whole run is capped by `sim.durationMillis` (default 300 s).

### Scenario expectations

| Scenario | Preconditions | Proves | Screenshots |
|---|---|---|---|
| `SimulateLiveDriverMonitoring` | Backend + Redis + admin + portal running; admin + ≥2 seeded drivers; Chromium | Admin map shows drivers at the route origin, observes marker movement after a 30 s broadcast, and the moved marker remains visible | `live-tracking-connected-<token>`, `live-tracking-moved-<token>` |
| `SimulateDriverAdminChat` | Same stack + Redis chat/presence; admin + seeded drivers with orders | Admin and driver see each other online in an order chat and exchange messages | `admin-chat-open-<order>`, `admin-messages-<order>`, `driver-chat-open-<order>`, `driver-messages-<order>` |
| `SimulateAdminDriverChat` | Backend + admin + portal; seeded accounts | Both apps log in (scaffold for custom steps) | `admin-logged-in`, `portal-logged-in` |
| `SimulateOrderPlacement` | Service + DB only | Placeholder job completes | none |

Failures set the report status to `Failed` and store the failure cause chain in the report description (shown as **Failure message** in the admin detail page). Screenshot files removed from disk or captured under a different screenshot root return `404` from the image endpoint. See `automation_testing/README.md` for the full API/config reference and troubleshooting.

---

## Testing

| Area | Command | Notes |
|---|---|---|
| Backend | `cd backend && mvn test` | JUnit 5, Spring Boot tests, Testcontainers/Awaitility dependencies in `pom.xml` |
| Admin | `cd admin && npm test` | Vitest specs under `admin/src/app/**` |
| Portal | `cd portal && npm test` | Vitest specs under `portal/src/app/**` |
| Automation service | `cd automation_testing && mvn test` | Unit + Spring/integration tests; persistence/context tests require the local `speedoh` PostgreSQL database (`@ActiveProfiles("test")` disables Quartz auto-start) |

Automation browser scenarios are tested by creating jobs through the admin UI/API as described above (compile checks: `cd automation_testing && mvn -q -DskipTests compile`).

---

## Troubleshooting

| Symptom | Check |
|---|---|
| Cannot start backends: port in use | Ports: backend `9000`, automation `8080`, admin `4200`, portal `4300`, Postgres `5432`, Redis `6379`. Stop stale processes or conflicting run configurations. |
| Backend fails on startup with missing datasource/CORS/Redis settings | Set `SPEEDOH_DB_USERNAME`, `SPEEDOH_DB_PASSWORD`, `SPEEDOH_CORS_ALLOWED_ORIGINS` (and `SPEEDOH_DB_URL` if not local default); confirm PostgreSQL `speedoh` and Redis are running. |
| `./mvnw` fails in `automation_testing` | Wrapper properties are missing; use system `mvn`. |
| Schema validation errors (`ddl-auto=validate`) | Ensure Flyway (backend) and Liquibase (automation_testing) both ran against the same `speedoh` database; never hand-edit tables. |
| Login fails or shell never appears in automation | Confirm seed users from `users.csv`/`V3` match, admin/portal are running on 4200/4300, and selectors in `automation_testing/.../selectors/` still match the UI. |
| Automation job stays `Ready` and never runs | Cron expression may have no future match; Quartz triggers are in-memory and lost on restart; duplicate names return `409`. |
| Live tracking shows no markers / automation fails with `No marker movement was observed` | Redis must be running; driver must have geolocation permission; portal broadcasts every 30 s; check driver has seeded display name/order and `/live-tracking` shows the connected badge. For debugging set `sim.headless=false`. |
| Live tracking marker disappears or moved-marker re-check fails | Driver sessions must stay open until admin verification completes (handled by `SimulateLiveDriverMonitoring`); verify the automation service is on current code. |
| Chat not connecting / no presence dots | Check Redis, `/api/chat/tickets` and `/api/presence/tickets` responses, `chat.allowed-origins`, and that the order has an assigned driver and is not cancelled. Presence TTL is 60 s; clients must heartbeat every 30 s. |
| CORS errors from browsers | Add admin/portal origins to `SPEEDOH_CORS_ALLOWED_ORIGINS` (comma-separated) and `chat.allowed-origins` for WebSockets. |
| Playwright browser launch fails | Verify `sim.browserExecutable` (`/snap/bin/chromium`) exists; if blank, Playwright's bundled browser must be installed; headed mode (`sim.headless=false`) needs a desktop display. |
| Report image returns `404` | The screenshot file was removed or captured under another root; check `SCREENSHOT_DIR` / `~/screenshots/<yyyy-MM-dd>/`. |
| Automation job creates duplicate or unexpected runs | One-shot jobs fire once; create a new job with a unique name per run. Overlapping jobs of the same scenario may contend for seeded users/orders. |

---

## Further reading

- [`automation_testing/README.md`](automation_testing/README.md) — full automation guide: package layout, all config keys, REST DTOs and errors, endpoint reference, deep dives on live fleet monitoring and live chat, scaffold, troubleshooting.
- [`chat-contract.md`](chat-contract.md) — chat REST/WebSocket/Redis contract, frame envelopes, close codes.
- [`admin/README.md`](admin/README.md) and [`portal/README.md`](portal/README.md) — Angular CLI commands.
- Source of truth: `backend/src/main/resources/application.properties`, `backend/src/main/resources/db/migration/`, `automation_testing/src/main/resources/config.properties`, `automation_testing/src/main/resources/db/changelog/`.
