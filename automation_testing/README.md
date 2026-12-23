# Speedoh Automation Testing

Browser-driven automation for the Speedoh Fleet platform. This Spring Boot service schedules test scenarios with Quartz, runs them with Playwright (Chromium), stores results in PostgreSQL, and serves the results to the admin app and REST clients.

| Component | Version / Value |
|---|---|
| Java | 21 |
| Spring Boot | 4.2.1 |
| Playwright (Java) | 1.54.0 |
| Scheduling | Quartz (`spring-boot-starter-quartz`) |
| Database | PostgreSQL (`speedoh` database) |
| Migrations | Liquibase (this service), Flyway (backend) |
| Service port | `8080` |
| Frontends driven | admin `http://localhost:4200`, portal `http://localhost:4300` |
| Backend driven | `http://localhost:9000` |
| Live infrastructure | Redis (`redis://127.0.0.1:6379`) + Chromium |

---

## Contents

1. [Overview and architecture](#1-overview-and-architecture)
2. [Getting started](#2-getting-started)
3. [Configuration reference](#3-configuration-reference)
4. [How automation jobs work end to end](#4-how-automation-jobs-work-end-to-end)
5. [REST API reference](#5-rest-api-reference)
6. [Skill: Redis live monitoring of the fleet](#6-skill-redis-live-monitoring-of-the-fleet)
7. [Skill: Live chat](#7-skill-live-chat)
8. [Skill: Quick automation scaffold for testing](#8-skill-quick-automation-scaffold-for-testing)
9. [Skill: Using automation to test](#9-skill-using-automation-to-test)
10. [Scenario catalog](#10-scenario-catalog)
11. [Troubleshooting](#11-troubleshooting)
12. [Testing this project](#12-testing-this-project)
13. [References](#13-references)

---

## 1. Overview and architecture

`automation_testing` is a standalone Spring Boot service. It exposes `/api/automation/**` on port 8080, schedules scenario jobs, launches Playwright browsers against the admin and portal apps, and records a report with screenshots for every run.

```
                        ┌───────────────────────────────┐
   admin UI (4200) ────>│  automation_testing (8080)    │
   REST / curl     ────>│  - /api/automation/**         │
                        │  - Quartz scheduler (RAM)     │
                        │  - Playwright / Chromium      │
                        │  - Liquibase                  │
                        └───────┬───────────────┬───────┘
                                │               │
                    PostgreSQL "speedoh"    ~/screenshots/<date>/
                    - automation_testing_speedoh
                    - report
                                ^
                                │ drives browsers
               ┌────────────────┴─────────────────┐
        admin (4200)                        portal (4300)
        dashboard UI                        driver / client UI
               │                                 │
               └──────────────> backend (9000) <──┘
                                │            │
                          PostgreSQL      Redis GEO / pub-sub
                          (orders,         (fleet:locations:*,
                           driver_locations) chat:room:*, ...)
```

### Package layout

| Package | Responsibility |
|---|---|
| `automation.testing.speedoh.controller` | REST endpoints for scenarios, jobs, reports, screenshots |
| `automation.testing.speedoh.service` | Job scheduling/lifecycle, scenario resolution, reports, screenshots |
| `automation.testing.speedoh.quartz` | Quartz job classes (one per scenario) extending `QuartzProcessor` |
| `automation.testing.speedoh.core` | Simulation runtime: `SimulationRunner`, `RunContext`, `SimulatedUser`, `LocationDriver`, `RouteSimulator`, user provisioning, seed directory |
| `automation.testing.speedoh.config` | `SimulationConfig`, Playwright sessions, Quartz factory, CORS, framework beans |
| `automation.testing.speedoh.pages` | Playwright page objects (`LoginPage`, `AdminPage`, `DriverPortalPage`, `ChatPage`, `LiveTrackingPage`, `BasePage`) |
| `automation.testing.speedoh.selectors` | Central selector constants (`Selectors`) |
| `automation.testing.speedoh.scenarios` | `Scenario` / `ScenarioContext` used by the framework; legacy scenarios are also here |
| `automation.testing.speedoh.models` | JPA entities: `AutomationTestingSpeedoh`, `Report`; `ImageReportListConverter` |
| `automation.testing.speedoh.repository` | Spring Data JPA repositories |
| `automation.testing.speedoh.mapper` | Entity ↔ DTO mapping |
| `automation.testing.speedoh.dto` | Request/response records (`CreateSimulationJobRequest`, `SimulationJobResponse`, `ReportResponse`, `ReportScreenshotResponse`, `PageResponse`, `ApiError`, `ImageReport`) |
| `automation.testing.speedoh.advice` | `GlobalExceptionHandler` (`ApiError` responses) |
| `automation.testing.speedoh.exceptions` | Domain exceptions mapped to HTTP statuses |
| `automation.testing.speedoh.util` | `CronExpressionNormalizer`, `SimulationStatus` constants |

### Database model

Liquibase changelogs live in `src/main/resources/db/changelog/`; `db.changelog-master.xml` includes `001-create-automation-testing-tables.xml` and `002-allow-multiple-jobs-per-scenario.xml`.

| Table | Key columns | Notes |
|---|---|---|
| `automation_testing_speedoh` | `id` (BIGSERIAL PK), `name` (UNIQUE), `description`, `status`, `expression`, `clazz_jndi` | One row per scheduled automation job. Changelog `002` drops the unique constraint on `clazz_jndi`, so multiple jobs can run the same scenario. |
| `report` | `id` (UUID string PK), `name`, `description`, `status`, `created`, `completed`, `screenshots` (TEXT JSON array) | One row per run. `screenshots` is a JSON list of `{message, imagePath}` serialised by `ImageReportListConverter`. On failure, `description` is replaced with the failure message. |

Both tables are managed by Liquibase (tables `DATABASE_CHANGELOG`, `DATABASE_CHANGELOG_LOCK`) and validated by Hibernate (`spring.jpa.hibernate.ddl-auto=validate`).

### Runtime framework

Most scenarios use the `SimulationRunService` + `SimulationRunner` framework:

- `SimulationConfig` loads `/config.properties` once at startup (`SimulationFrameworkConfig`).
- `SimulationRunService.runJob(jobName, body)` claims the `Ready` job row atomically (`Ready` → `In Progress`) and wraps the run in a `RunContext`.
- `RunContext` holds the random 8-character run `token`, a `RouteSimulator` built from `route.waypoints`, recorded screenshots (`ReportRecorder`), failure state, cancellation flag, and active Playwright sessions.
- `SimulatedUser` starts one `PlaywrightSession` per user, logs in with `LoginPage`, waits for the role shell (`**/orders*` for admin, `**/driver/deliveries*` for drivers), builds a `ScenarioContext`, runs the task body, captures a failure screenshot on exceptions, and always closes the browser session.
- `SimulationRunner` runs tasks on a daemon pool of `min(taskCount, sim.concurrency)` threads, staggering task `i` by `i * sim.staggerMillis`. It stops when all tasks finish or `sim.durationMillis` elapses. The first task failure marks the run cancelled and is thrown as `ScenarioExecutionException` with a summary of all failures.
- Browser sessions are also closed in `SimulationRunService` when the run reaches `Completed`/`Failed`.

---

## 2. Getting started

### Prerequisites

- Java 21 and Maven (use the system `mvn`; see note below).
- Node.js + npm 10.9.9 for the admin/portal Angular apps.
- PostgreSQL running locally with the `speedoh` database.
- Redis running locally on `127.0.0.1:6379` (required by backend fleet and chat features).
- Chromium for Playwright: either `/snap/bin/chromium` (current `sim.browserExecutable`) or a Playwright bundled browser (leave `sim.browserExecutable` blank).

> **`./mvnw` is broken for this module**: the Maven wrapper properties (`.mvn/wrapper/maven-wrapper.properties`) are missing from `automation_testing`. Use the system `mvn` instead.

### Build and run this service

```bash
cd automation_testing
mvn -q -DskipTests compile
mvn spring-boot:run
```

The service starts on port `8080` and applies the Liquibase changelog to the configured PostgreSQL database.

### Environment variables

`src/main/resources/application.properties` uses:

| Variable | Default in file | Purpose |
|---|---|---|
| `SPEEDOH_DB_URL` | `jdbc:postgresql://localhost:5432/speedoh` | PostgreSQL JDBC URL |
| `SPEEDOH_DB_USERNAME` | `postgres` | PostgreSQL user |
| `SPEEDOH_DB_PASSWORD` | `root` | PostgreSQL password |
| `SPEEDOH_CORS_ALLOWED_ORIGINS` | `http://localhost:4200,http://localhost:4300` | CORS origins for `/api/**` |

An optional `.env` file exists in this module with the same variable names; load it into your shell if you use it (`set -a; source .env; set +a`).

### Start order (full stack)

1. **PostgreSQL** — create/verify the database and run backend Flyway migrations:
   ```bash
   cd backend
   ./scripts/create-schema.sh
   ```
   This creates the role/database (defaults: `speedoh`, `postgres`/`root`) and applies Flyway `V1`–`V4` (schema, reference data, demo data, portal support).
2. **Redis** — local Redis on `6379`. The backend uses `chat.redis.address` (default `redis://127.0.0.1:6379`; override in backend configuration or via `CHAT_REDIS_ADDRESS`).
3. **Backend** — port `9000`:
   ```bash
   cd backend
   export SPEEDOH_DB_USERNAME=postgres SPEEDOH_DB_PASSWORD=root
   export SPEEDOH_CORS_ALLOWED_ORIGINS=http://localhost:4200,http://localhost:4300
   mvn spring-boot:run
   ```
   (`SPEEDOH_CORS_ALLOWED_ORIGINS` has no default in `backend/src/main/resources/application.properties`.)
4. **Admin frontend** — port `4200`:
   ```bash
   cd admin
   npm install
   npm start
   ```
5. **Portal frontend** — port `4300` (`angular.json` sets the dev-server port):
   ```bash
   cd portal
   npm install
   npm start
   ```
6. **Automation testing** — port `8080` (`mvn spring-boot:run` from `automation_testing`).

### Seed users and `users.csv`

`TestUserProvider` reads `src/main/resources/users.csv` (or the classpath copy if the file path does not exist). Header must be `email,password,role`; duplicate emails are rejected. `users.mode=csv` is the only supported mode.

| Email | Role | `SeedDirectory` display name | Seeded orders (`SeedDirectory`) |
|---|---|---|---|
| `admin@speedoh.co.za` | admin | Admin Account | — |
| `thabo.mokoena@speedoh.co.za` | driver | Thabo Mokoena | `SH0001` |
| `pieter.vandermerwe@speedoh.co.za` | driver | Pieter van der Merwe | `SH0002`, `SH0005` |
| `lerato.dlamini@speedoh.co.za` | driver | Lerato Dlamini | `SH0003` |

All demo accounts in `users.csv` and backend Flyway `V3__seed_demo_data.sql` use password `Speedoh@123`. The backend also seeds customer accounts (`naledi.khumalo@example.co.za`, `james.naidoo@example.co.za`) and orders `SH0001`–`SH0005`.

### Headless vs visible browsers

- `sim.headless=true` (default): Chromium runs headless.
- Set `sim.headless=false` to watch the browser windows during a run.
- `sim.browserExecutable=/snap/bin/chromium` runs that system binary. Leave it blank to let Playwright launch its bundled Chromium (install it with `mvn exec:java -Dexec.mainClass=com.microsoft.playwright.CLI -Dexec.args="install chromium"` or rely on an installed browser).
- `PlaywrightSession` sets the browser context base URL and, for drivers, injects geolocation (`route.at(startDistance)`) and the `geolocation` permission before login.

### Migrations: Flyway (backend) vs Liquibase (this service)

Both services share the `speedoh` PostgreSQL database but use different migration tools:

- **Backend**: Flyway (`src/main/resources/db/migration/V1..V4`, table `flyway_schema_history`).
- **automation_testing**: Liquibase (`src/main/resources/db/changelog/db.changelog-master.xml`, tables `DATABASE_CHANGELOG` / `DATABASE_CHANGELOG_LOCK`, `clear-checksums=true`).

Never edit a changeset that has already run in a shared environment. Add a new changeset (unique `id` + `author`) and include it in `db.changelog-master.xml`.

---

## 3. Configuration reference

`SimulationConfig` loads `src/main/resources/config.properties` from the classpath. Missing required keys throw `IllegalStateException`; getters with defaults fall back as listed.

| Key | Value in repo | Default / notes |
|---|---|---|
| `app.adminBaseUrl` | `http://localhost:4200` | Admin Angular app |
| `app.portalBaseUrl` | `http://localhost:4300` | Driver/portal Angular app |
| `app.loginPath` | `/login` | Login route appended to the base URL |
| `api.baseUrl` | `http://localhost:9000` | Backend base URL; exposed via `SimulationConfig.apiBaseUrl()` (not used by current scenario code) |
| `users.mode` | `csv` | Only `csv` is supported (`TestUserProvider`) |
| `users.password` | `Speedoh@123` | Password used by `SimulateAdminDriverChat`; framework scenarios use passwords from `users.csv` |
| `users.csv` | `src/main/resources/users.csv` | User list path; classpath `/users.csv` fallback |
| `sim.headless` | `true` | Visible browsers when `false` |
| `sim.browserExecutable` | `/snap/bin/chromium` | Blank → Playwright bundled browser |
| `sim.defaultTimeoutMillis` | `20000` | Page default navigation/action timeout |
| `sim.durationMillis` | `300000` | Overall run cap (`SimulationRunner`) and admin-finish wait cap |
| `sim.tickMillis` | `2000` | Geolocation update interval for drivers |
| `sim.stepMeters` | `40` | Route distance advance per tick; code default `40.0` |
| `sim.staggerMillis` | `1500` | Delay between starting each simulated user |
| `sim.concurrency` | `6` | Max parallel simulated users; chat uses `concurrency / 2` pairs |
| `scenario.chat.drivers` | 3 demo driver emails | CSV list; fallback is all drivers from `users.csv` |
| `scenario.chat.adminMessage` | `Automation admin chat check` | Admin message base; run token + order code appended |
| `scenario.chat.driverMessage` | `Automation driver chat check` | Driver message base; run token + order code appended |
| `scenario.chat.presenceTimeoutMillis` | `30000` | Wait for counterpart online / room ready |
| `scenario.chat.messageTimeoutMillis` | `20000` | Wait for chat message delivery |
| `scenario.live.drivers` | 3 demo driver emails | CSV list; fallback is all drivers from `users.csv` |
| `scenario.live.startSpacingMeters` | `120` | **Legacy/unused**: every live driver now starts at the route origin; key retained for compatibility (`SimulationConfigTest` asserts it) |
| `scenario.live.markerTimeoutMillis` | `30000` | Wait for map connected and each marker |
| `scenario.live.movementDurationMillis` | `60000` | Driver movement window |
| `scenario.live.updateTimeoutMillis` | `45000` | Time admin waits for the first marker style change |
| `route.waypoints` | 7 `lat,lng` pairs separated by `;` | Route loop around Johannesburg (~2.03 km); first point `-26.2041,28.0473` is the shared origin |

### Route and speed math

The default route is a 7-point loop of about **2,029 m** (equirectangular calculation in `RouteSimulator`), starting at `-26.2041, 28.0473` and returning to it. `RouteSimulator.at(distance)` wraps around the loop with `distance % totalLength`.

- `sim.stepMeters=40` every `sim.tickMillis=2000` → **20 m/s**.
- Live drivers start at distance `0.0` (route origin) and move along the loop.
- By the first 30-second portal location broadcast they have moved about **600 m**; over the 60-second movement window they travel about **1.2 km** (well above the 0.5 km requirement, still within one 2.03 km lap).
- If you change `sim.tickMillis`, recalculate: `stepMeters = desiredSpeed(m/s) × (tickMillis / 1000)`.

---

## 4. How automation jobs work end to end

```
POST /api/automation/jobs
        │
        ▼
validate request ──► trim name, normalise cron, resolve scenario class
        │             reject blank/too long, duplicate name, bad cron, unknown class
        ▼
save automation_testing_speedoh row (status = Ready)
        │
        ▼
SchedularService.schedule()
  - JobDetail: identity = job name, job class = scenario
  - CronTrigger: starts at next cron match, ends 1 ms later (one-shot)
        │
        ▼
Quartz fires at the next matching time
        │
        ▼
QuartzProcessor.execute()
  - SimulateAdminDriverChat: claims Ready → In Progress directly
  - SimulationRunService scenarios: claimJob(name) Ready → In Progress
        │
        ▼
ReportService.start() creates report row (In Progress)
        │
        ▼   scenario runs Playwright; screenshots added to run report
        │
        ├── success ──► report Completed, job Completed
        └── failure ──► report Failed (description = failure message), job Failed
```

### Statuses

`SimulationStatus` constants:

| Status | Meaning |
|---|---|
| `Ready` | Created and scheduled; waiting for its one-shot Quartz fire |
| `In Progress` | Trigger fired and the job row was claimed |
| `Completed` | Scenario finished without exception |
| `Failed` | Scenario threw; report description contains the failure message |

Jobs that are not `Ready` when their trigger fires are skipped (for example, a job already claimed or completed). Claiming uses an atomic conditional update (`Ready` → `In Progress`), preventing double execution.

### Cron expressions and one-shot scheduling

- `CronExpressionNormalizer` accepts **5-field Unix** (`minute hour day month weekday`) and **6/7-field Quartz** (`second minute hour day month weekday [year]`) expressions. Unix expressions are normalised by prefixing `0` seconds and converting numeric weekdays (`0`/`7` → `SUN`, `1` → `MON`, …). Day-of-month/day-of-week wildcard conflicts are normalised (`*` → `?`).
- `SchedularService` computes the **next** valid fire time after now and creates a trigger with `startAt(nextFire)` and `endAt(nextFire + 1 ms)`. The job fires once; it does not repeat.
- Creating another run of the same scenario requires a new job row with a unique `name` (multiple jobs per scenario are allowed since changelog `002`).
- The Quartz scheduler uses Spring Boot's default in-memory job store. The service does not reload pending jobs from the database at startup, so a restart drops queued one-shot triggers (the DB rows stay `Ready`). Create a new job after restarting.

### Reports, screenshots, and the admin album

- Each run creates a `report` row at start (`ReportService.start`) with status `In Progress`.
- On success, `complete()` stores screenshots and `completed` timestamp; on failure, `fail()` stores the failure message in `description`, stores screenshots, and marks `Failed`.
- Screenshots are captured by `ScreenShotService.capture(page, label)` and written as PNG files (viewport only by default) to:
  `~/screenshots/<yyyy-MM-dd>/<sanitized-label>-<yyyyMMdd-HHmmss-SSS>-<seq>.png`.
  Override the root with JVM property `-Dscreenshot.dir=/path` or environment variable `SCREENSHOT_DIR`.
- The report row stores the list of `ImageReport(message, imagePath)` entries as JSON.
- Image serving (`GET /api/automation/reports/{id}/images/{index}`) resolves the stored path with `toRealPath()` and requires it to live under the configured screenshot root; missing files or outside-root paths return `404`.
- Admin UI navigation:
  - `/automation/jobs` — Automation Reports list of jobs.
  - `/automation/tests/:jobId` — reports for one job.
  - `/automation/tests/:jobId/reports/:reportId` — report detail, failure message (when failed), and screenshot album (12 per page with a modal image viewer; images loaded as blobs).

---

## 5. REST API reference

Base URL: `http://localhost:8080`. The service has no authentication layer. The backend also exposes a proxy under `http://localhost:9000/api/automation/**` requiring an admin JWT (see notes below). The admin UI currently calls `http://localhost:8080/api/automation` directly (`admin/src/app/core/automation/automation.service.ts`).

| Method | Path | Query / body | Response |
|---|---|---|---|
| GET | `/api/automation/scenarios` | — | `string[]` — sorted simple class names of concrete `QuartzProcessor` subclasses in `automation.testing.speedoh.quartz` |
| POST | `/api/automation/jobs` | `CreateSimulationJobRequest` JSON | `201` `SimulationJobResponse`, `Location: /api/automation/jobs/{id}` |
| GET | `/api/automation/jobs` | `page` (default `0`, min `0`), `size` (default `20`, min `1`, max `100`) | `PageResponse<SimulationJobResponse>` |
| GET | `/api/automation/jobs/{id}` | — | `SimulationJobResponse` |
| GET | `/api/automation/jobs/{id}/reports` | `page`, `size` (default `0`, `20`; max `100`) | `PageResponse<ReportResponse>` |
| GET | `/api/automation/reports` | `page`, `size` (default `0`, `20`; max `100`) | `PageResponse<ReportResponse>` ordered by `created` desc, `id` desc |
| GET | `/api/automation/reports/{id}` | — | `ReportResponse` |
| GET | `/api/automation/reports/{id}/screenshots` | `page` (default `0`), `size` (default `10`, min `1`, max `50`) | `PageResponse<ReportScreenshotResponse>` |
| GET | `/api/automation/reports/{id}/images/{index}` | `index` 0-based | Image bytes with `Content-Type` (`image/png`, `image/jpeg`, or `image/webp`) |

### DTOs

`CreateSimulationJobRequest`:

```json
{
  "name": "live-driver-monitoring-run-1",
  "description": "Live tracking smoke run",
  "expression": "*/1 * * * *",
  "clazzJndi": "SimulateLiveDriverMonitoring"
}
```

- `name`: `@NotBlank`, max 255, trimmed, unique.
- `description`: optional, max 2000.
- `expression`: `@NotBlank`; 5-field Unix or 6/7-field Quartz (normalised before storage).
- `clazzJndi`: `@NotBlank`, **simple class name** in `automation.testing.speedoh.quartz`; fully qualified names are rejected.

Unknown JSON fields are ignored (`@JsonIgnoreProperties(ignoreUnknown = true)`).

| DTO | Fields |
|---|---|
| `SimulationJobResponse` | `id`, `name`, `description`, `status`, `expression`, `clazzJndi` |
| `ReportResponse` | `id`, `name`, `description`, `status`, `created`, `completed`, `screenshotCount` |
| `ReportScreenshotResponse` | `index`, `message`, `imageUrl` (`/api/automation/reports/{id}/images/{index}`) |
| `PageResponse<T>` | `content`, `page`, `size`, `totalElements`, `totalPages`, `last` |
| `ApiError` | `status`, `error`, `message` |

### Validation and error responses

Controller validation uses Jakarta Bean Validation; errors are returned by `GlobalExceptionHandler` as `ApiError`:

| HTTP status | When |
|---|---|
| `400` | Validation failure (field errors joined as `field: message; ...`), invalid cron expression, unknown or invalid scenario class, malformed JSON, bad query parameter |
| `404` | Job not found, report not found, screenshot index not found, screenshot image missing/unreadable/outside screenshot root |
| `409` | Duplicate job name |
| `500` | Quartz scheduling failure (trigger rollback unschedules the job) or unexpected error |

Example create via `curl`:

```bash
curl -sS -X POST http://localhost:8080/api/automation/jobs \
  -H 'Content-Type: application/json' \
  -d '{
    "name": "live-monitoring-run-2026-12-21-1",
    "description": "Live tracking smoke run",
    "expression": "*/1 * * * *",
    "clazzJndi": "SimulateLiveDriverMonitoring"
  }'
```

### Backend proxy

The backend (`backend/src/main/java/za/co/speedoh/controller/AutomationController.java`) exposes the same paths under `http://localhost:9000/api/automation/**`, protected by `SecurityConfig` (admin role only) and proxied to this service via `AutomationClient`:

- Base URL: `automation.base-url` (default `http://localhost:8080`, env `AUTOMATION_SERVICE_BASE_URL`).
- Timeouts: `automation.connect-timeout` (default `2s`), `automation.read-timeout` (default `10s`).
- Upstream errors become `ProblemDetail` responses; unreachable service → `503`, unexpected upstream shape → `502`.

---

## 6. Skill: Redis live monitoring of the fleet

The live-tracking feature spans portal geolocation, backend Redis/PostgreSQL/WebSocket, admin Leaflet map, and the `SimulateLiveDriverMonitoring` automation scenario.

### 6.1 Driver portal: geolocation and 30-second broadcast

Source: `portal/src/app/pages/driver/driver-area/driver-area.ts`, `portal/src/app/core/driver/driver.service.ts`, `location.util.ts`.

1. On entering `/driver/*`, `DriverArea` calls `navigator.geolocation.getCurrentPosition` with high accuracy (`enableHighAccuracy: true`, 10 s timeout, `maximumAge: 0`).
2. On success it starts `watchPosition`, stores the latest rounded position (`roundCoordinate` scales to 7 decimal places), immediately `PUT`s `/api/driver/location`, and starts a **30-second interval** (`BROADCAST_INTERVAL_MS = 30_000`) that sends the latest position again.
3. Transient geolocation errors retry after 10 s (`RETRY_DELAY_MS`); permission denial logs the driver out, shows a toast, and sends `DELETE /api/driver/location` if a location had been started.
4. `PortalShell.logout()` also calls `DELETE /api/driver/location` for drivers.

Request/response (`DriverService` / backend `DriverLocationController`):

```http
PUT /api/driver/location
Authorization: Bearer <driver JWT>
Content-Type: application/json

{ "latitude": -26.2041, "longitude": 28.0473 }

→ 200 { "driverId": 2, "latitude": -26.2041, "longitude": 28.0473, "updatedAt": "..." }
```

`DELETE /api/driver/location` returns `204`. Both endpoints require the `DRIVER` role (`SecurityConfig`). Validation: latitude `[-90, 90]`, longitude `[-180, 180]`, 7 decimal places.

### 6.2 Backend: PostgreSQL + Redis GEO + pub/sub

Source: `backend/src/main/java/za/co/speedoh/service/DriverLocationService.java`, `FleetLocationService.java`, `fleet/`, `config/FleetProperties.java`.

`PUT /api/driver/location` upserts the driver's row in PostgreSQL `driver_locations` (`driver_id`, `latitude`, `longitude`, `updated_at`), marks the user `is_online = true`, then calls `FleetLocationService.storeLocation`:

| Redis key / topic | Type | Purpose |
|---|---|---|
| `fleet:locations:geo` | GEO | Member = driver id string, coordinates = longitude/latitude (latitude clamped to ±85.05112878) |
| `fleet:locations:updated` | Hash/map | Member = driver id string, value = `updatedAt` ISO-8601 instant |
| `fleet:events` | Pub/Sub topic | JSON frames: `{"type":"LOCATION","location":{...}}` or `{"type":"REMOVED","driverId":2}` |
| `fleet:tickets:{ticket}` | Bucket (TTL 30 s) | One-time fleet WebSocket ticket payload `{"userId":"..."}` |

`DELETE /api/driver/location` removes the PostgreSQL row, sets `is_online = false`, removes GEO + timestamp entries, and publishes `REMOVED`.

Configuration (`FleetProperties`, prefix `fleet`, defaults in code): `fleet.stale-after` = `2m`, `fleet.ticket-ttl` = `30s`, `fleet.max-radius-km` = `50`. Redis connection uses `chat.redis.address` (default `redis://127.0.0.1:6379`) via a Redisson bean with `destroyMethod = "shutdown"`.

### 6.3 Fleet WebSocket (`/fleet`)

Source: `FleetTicketController`, `FleetHandshakeInterceptor`, `FleetWebSocketHandler`, `FleetSessionRegistry`, `FleetSessionRegistry` parsers, `FleetValidation`.

1. Admin requests a ticket: `POST http://localhost:9000/api/fleet/tickets` with the admin JWT (empty body) → `{"ticket":"...","expiresInSeconds":30}`. Stored under `fleet:tickets:{ticket}` with TTL; consumed once during the handshake.
2. Connect: `ws://localhost:9000/fleet?ticket={ticket}`. Invalid ticket → close `4001`; server error → close `1011`. Allowed origins: `chat.allowed-origins` (default `http://localhost:4200,http://localhost:4300`).
3. Client → server frames:

| Frame | Shape | Effect |
|---|---|---|
| `VIEWPORT` | `{"type":"VIEWPORT","latitude":-26.2041,"longitude":28.0473,"radiusKm":15}` | Server runs Redis GEO `searchWithPosition` in that radius (radius must be `> 0` and `<= fleet.max-radius-km`), drops/prunes entries older than `fleet.stale-after`, looks up driver names from PostgreSQL, and replies with `SNAPSHOT`. Invalid viewport → `ERROR` `INVALID_VIEWPORT`. |
| `PING` | `{"type":"PING"}` | Accepted and ignored (no reply). Client sends it every 30 s. |

4. Server → client frames:

| Frame | Shape |
|---|---|
| `SNAPSHOT` | `{"type":"SNAPSHOT","locations":[{"driverId":2,"driverName":"Thabo Mokoena","latitude":-26.2041,"longitude":28.0473,"updatedAt":"2026-...Z"}]}` |
| `LOCATION` | `{"type":"LOCATION","location":{"driverId":2,"driverName":"...","latitude":...,"longitude":...,"updatedAt":"..."}}` — delivered from `fleet:events` only to sessions whose current viewport contains the point |
| `REMOVED` | `{"type":"REMOVED","driverId":2}` — when a driver is deleted/logged out, or moves outside a session's viewport |
| `ERROR` | `{"type":"ERROR","code":"INVALID_FRAME","message":"Invalid frame"}`; codes: `INVALID_FRAME`, `INVALID_VIEWPORT`, `STORAGE_UNAVAILABLE` |

`FleetSessionRegistry` keeps **one** Redis topic listener per backend instance while at least one local `/fleet` session exists and removes the listener when the last local session leaves. Sends per session are synchronized; failed sends remove the session.

### 6.4 Admin live tracking map

Source: `admin/src/app/pages/live-tracking/live-tracking.ts`, `fleet-marker-layer.ts`, `admin/src/app/core/fleet/fleet.models.ts`, `fleet-socket.service.ts`.

- Route `/live-tracking` (guarded by `authGuard`), navigation entry “Live tracking” under Fleet in the dashboard shell.
- Leaflet map with OpenStreetMap tiles, centered on Johannesburg `[-26.2041, 28.0473]` at zoom `12`; a 15 km radius circle (`FLEET_SEARCH_RADIUS_KM = 15`, `FLEET_SEARCH_RADIUS_METERS = 15_000`) shows the subscribed viewport.
- On connect, `FleetSocketService` requests `POST /api/fleet/tickets`, opens `/fleet?ticket=`, sends `VIEWPORT`, and sends `PING` every 30 s. On `moveend` it sends the updated `VIEWPORT`. Reconnect uses exponential backoff (max 5 attempts); close `4001` logs out and navigates to `/login`.
- Markers are Leaflet DivIcons with class `fleet-marker`, `title` and `aria-label` set to the driver name, and a popup with driver name and updated time. Each `LOCATION` update animates over **1 second** (`FLEET_ANIMATION_DURATION_MS = 1_000`) with `requestAnimationFrame`, unless `prefers-reduced-motion` is set.
- Stale markers are swept client-side after **120 seconds** (`FLEET_STALE_AFTER_MS = 120_000`) every 15 seconds (`FLEET_STALE_SWEEP_INTERVAL_MS = 15_000`).
- Status badge uses `.fleet-status[data-state='connected']` when the socket is connected (`Live`); map container `#mapContainer.leaflet-container` signals Leaflet ready. `STORAGE_UNAVAILABLE` shows the service-issue badge.

### 6.5 Automation: `SimulateLiveDriverMonitoring`

Source: `automation_testing/src/main/java/automation/testing/speedoh/quartz/SimulateLiveDriverMonitoring.java`, `LiveTrackingPage.java`, `LocationDriver.java`, `RouteSimulator.java`.

Sequence:

1. Reads users from `users.csv`, requires an admin and at least `MIN_DRIVERS = 2` selected drivers (`scenario.live.drivers` or all CSV drivers). Every selected driver must have a `SeedDirectory` display name and at least one seeded order.
2. Creates one `SimulatedUser` per driver plus the admin. **Every driver starts at `SHARED_START_DISTANCE = 0.0`** — the first waypoint of `route.waypoints` (`-26.2041, 28.0473`) — and moves along the route loop. `sim.stepMeters=40` with `sim.tickMillis=2000` gives 20 m/s: about **600 m by the first 30 s portal broadcast** and about **1.2 km over the 60 s movement window**.
3. Driver tasks (`runDriverTask`):
   - Move via `LocationDriver.moveWhile` (every tick calls `context.setGeolocation(route.at(distance))`) while `movementObserved` is still open, `adminFinished` is still open, the run is not cancelled, and the `scenario.live.movementDurationMillis` deadline has not passed.
   - After moving stops, the driver **keeps its Playwright session open** in the step `"driver holds session for admin verification"` by waiting on `adminFinished` (`awaitAdminFinished` polls every 500 ms, stops on cancellation, and has a bounded timeout of `sim.durationMillis`). This keeps the driver markers visible on the admin map until the admin finishes its checks.
   - Interrupted wait → restores the interrupt flag and throws `ScenarioExecutionException`; timeout → `ScenarioExecutionException("Timed out waiting for admin verification to finish")`.
4. Admin task (`runAdminTask` → `verifyLiveMovement`, wrapped in `try/finally` that counts down `adminFinished`):
   - The admin `SimulatedUser` has already logged in and waited for the admin shell; `verifyLiveMovement` then:
   - Opens `/live-tracking`; `LiveTrackingPage.openAndWaitConnected` waits for `#mapContainer`, `#mapContainer.leaflet-container`, and `.fleet-status[data-state='connected']`.
   - Waits for a `.fleet-marker[title="<displayName>"]` marker for every selected driver within `scenario.live.markerTimeoutMillis`.
   - Captures each marker's initial `style` attribute and takes screenshot `live-tracking-connected-<runToken>`.
   - Waits up to `scenario.live.updateTimeoutMillis` (45 s) for **any** marker's `style` attribute to change (Leaflet updates the marker transform style during its animation). This is the “evident movement” check; it does **not** wait to measure 0.5 km on the map.
   - Validates the moved driver name (blank/null → `ScenarioExecutionException("No marker movement was observed")`), releases `movementObserved.countDown()` so drivers stop moving, waits 1.2 s, takes screenshot `live-tracking-moved-<runToken>`, and re-verifies the moved marker is still visible.
   - The `finally` block counts down `adminFinished` on success or failure, so drivers never hang until `sim.durationMillis`.

Failure behavior: if no marker moves within 45 s, or the admin cannot connect/find markers, the admin task throws; `adminFinished` is released in `finally`; the runner records the failure, captures a failure screenshot (`failure-<email>-<step>`), marks the report `Failed` with the failure message, and returns the run as `Failed`. Existing timing defaults remain `movementDurationMillis=60000`, `updateTimeoutMillis=45000`, `sim.durationMillis=300000`.

---

## 7. Skill: Live chat

The chat feature spans backend order-scoped rooms, Redis-backed history/presence, `/chat` and `/presence` WebSockets, admin and portal chat UIs, and the `SimulateDriverAdminChat` automation scenario. The cross-service contract is documented in the repository root `chat-contract.md`.

### 7.1 Rooms and REST endpoints

Source: backend `ChatRoomController`, `ChatTicketController`, `PresenceTicketController`, `ChatRoomService`, `ChatTicketService`, `PresenceService`; `SecurityConfig`.

Chat is scoped to an order's admin–driver pair. The room id format is:

```
o<orderId>a<adminUserId>d<driverUserId>    e.g. o1a1d2
```

| Method | Path | Auth | Body / response |
|---|---|---|---|
| POST | `/api/chat/rooms` | admin or driver JWT | `{"orderId":1}` → `ChatRoomResponse {roomId, orderId, orderCode, counterpart:{userId,name,role}, counterpartOnline, createdAt}` |
| GET | `/api/chat/conversations` | admin or driver JWT | `ConversationResponse[]`: `roomId, orderId, orderCode, orderStatus, deliveryStatus, counterpart, lastMessagePreview, lastMessageAt, counterpartOnline, createdAt` |
| POST | `/api/chat/tickets` | admin or driver JWT | `{"roomId":"o1a1d2"}` → `{ticket, roomId, expiresInSeconds}` (30 s TTL, single use) |
| POST | `/api/presence/tickets` | admin or driver JWT | empty body → `{ticket, expiresInSeconds}` (30 s TTL, single use) |

Room creation rules (`ChatRoomService`):

- Admin caller: room between the admin and the order's assigned driver; counterpart is the driver.
- Driver caller: must be the order's assigned driver; resolved against the first active admin (role `admin`, guard `web`).
- Admin and driver both call `POST /api/chat/rooms` idempotently; metadata is stored with `trySet` in `chat:room:{roomId}:meta` and rooms are indexed per user in `chat:user:{userId}:rooms`.
- Cancelled orders and orders without an assigned driver are rejected with `409` (`InvalidOrderStateException`); a driver who is not assigned gets `403`; invalid room id/ticket request gets `400`. Conversations filter out deleted/cancelled orders or rooms whose assigned driver no longer matches.

`SecurityConfig` rules relevant to chat/fleet: `/api/chat/**` and `/api/presence/**` allow `ADMIN` or `DRIVER`; `/api/fleet/**` and all other `/api/**` require `ADMIN`; `/api/driver/**` requires `DRIVER`; `/api/auth/login` is public.

### 7.2 Chat WebSocket (`/chat`)

1. Request a ticket with `POST /api/chat/tickets` (requires access to an existing room).
2. Connect: `ws://localhost:9000/chat?room={roomId}&ticket={ticket}`. Allowed origins come from `chat.allowed-origins` (default `http://localhost:4200,http://localhost:4300`, never `*`).
3. Handshake validation consumes the ticket atomically (`getAndDelete`) and stores `userId`/`roomId` in session attributes; clients never send a user id. Close codes: `4002` missing/invalid room; `4001` missing/invalid/expired/used ticket or room mismatch; `1011` server error; `1000` normal close.
4. Frame envelope: every frame is JSON with a `type`. `ChatMessage` fields: `id` (server UUID), `roomId`, `senderId` (JWT subject string), `content` (max 2000 chars), `sentAt` (server ISO-8601 UTC instant).

| Direction | Frame | Shape | Notes |
|---|---|---|---|
| Client → server | `MESSAGE` | `{"type":"MESSAGE","content":"..."}` | Content must be non-blank and ≤ 2000 chars; server assigns id/senderId/sentAt |
| Client → server | `PING` | `{"type":"PING"}` | Sent every 30 s by the frontend; accepted with no reply / no presence side effect on `/chat` |
| Server → client | `ONLINE_USERS` | `{"type":"ONLINE_USERS","userIds":["1","2"]}` | Once after connect, before `HISTORY`; room participants currently online |
| Server → client | `HISTORY` | `{"type":"HISTORY","messages":[ChatMessage...]}` | Once after `ONLINE_USERS`, oldest first, max 200 |
| Server → client | `MESSAGE` | `{"type":"MESSAGE","message":ChatMessage}` | Live message for every session in the room, including the sender's own echo |
| Server → client | `PRESENCE` | `{"type":"PRESENCE","event":"ONLINE"\|"OFFLINE","userId":"..."}` | Presence change published to the room topic |
| Server → client | `ERROR` | `{"type":"ERROR","code":"...","message":"..."}` | Connection stays open |

Error frame codes (`ChatErrorCodes`): `4000` invalid/malformed message or frame, `4003` content exceeds max length, `4004` room no longer available, `5000` server/Redis failure. (If a room's access is revoked while connected, `sendMessage` rejects with `4004`.)

Ordering and delivery guarantees (`ChatWebSocketHandler`, `ChatRoomRegistry`, `ChatService`):

- The local registry subscribes to the room's Redis topic **before** history is read; frames arriving during replay are buffered and flushed after `HISTORY`, deduplicated by message id.
- History is stored in `chat:room:{roomId}:history` (Redis `RList`), trimmed after each add to the last `chat.history-limit` (default `200`) entries.
- One Redis topic listener per local instance per room, shared by all local sessions in that room; removed when the last local session leaves. Per-session sends are synchronized.
- Message persistence/publish order: validate content and room access → append history + trim → publish `MESSAGE` frame to `chat:room:{roomId}`. Sender echo comes back through the topic.

Frontends (`admin/src/app/pages/chat`, `portal/src/app/pages/driver/chat`, `core/chat/chat-socket.service.ts`) fetch a ticket from `${apiBaseUrl}/api/chat/tickets`, open `/chat?room=&ticket=`, send `PING` every 30 s, dedupe/order messages by id/sentAt, show `ERROR` frames near the composer, and reconnect with exponential backoff (base 1 s, factor 2, cap 30 s, jitter ±20 %, max 5 attempts). Close `4001` logs out; `4002` shows a room error; `1000` stops reconnecting.

### 7.3 Presence (`/presence`) and Redis keys

Presence is global per user (across admin and driver portal) and uses its own short-lived ticket and WebSocket so multiple tabs and crashes are handled independently of any chat room.

1. `POST /api/presence/tickets` → `{ticket, expiresInSeconds}`; stored at `chat:presence-ticket:{ticket}` with TTL 30 s, single use.
2. Connect: `ws://localhost:9000/presence?ticket={ticket}`. Invalid ticket → close `4001`; server error → `1011`.
3. On connect the server increments the user's connection count, marks them online, and sends `{"type":"ONLINE_USERS","userIds":[...]}` (all online users sorted numerically).
4. Client sends `{"type":"PING"}` every 30 s; each accepted `PING` refreshes the presence TTL. Any other frame → `ERROR` `4000` (connection stays open).
5. Server publishes `{"type":"PRESENCE","event":"ONLINE"\|"OFFLINE","userId":"..."}` when a user's connection count goes 0→1 or 1→0. Events go to `chat:presence:events` and to each room topic the user belongs to (so `/chat` sessions also see `PRESENCE` frames for room participants).
6. On close/transport error the session registry removes the session and decrements the connection count, marking offline only at zero.

Redis keys and topics (all under `chat:`):

| Purpose | Key / topic | Type | TTL / notes |
|---|---|---|---|
| Chat ticket | `chat:ticket:{ticket}` | Bucket | 30 s, single use (`chat.ticket-ttl`) |
| Presence ticket | `chat:presence-ticket:{ticket}` | Bucket | 30 s, single use |
| Room fan-out | `chat:room:{roomId}` | Topic | One listener per room per backend instance |
| Message history | `chat:room:{roomId}:history` | List | Trimmed to last 200 (`chat.history-limit`) |
| Room metadata | `chat:room:{roomId}:meta` | Bucket | `{roomId, orderId, adminUserId, driverUserId, createdAt}` |
| User room index | `chat:user:{userId}:rooms` | Set | Rooms involving the user |
| Presence connection count | `chat:presence:conn:{userId}` | AtomicLong | TTL 60 s (`chat.presence-ttl`), refreshed on PING |
| Online users | `chat:presence:online` | RSetCache | Per-entry TTL 60 s |
| Global presence events | `chat:presence:events` | Topic | `ONLINE` / `OFFLINE` events |

Chat configuration defaults (`ChatProperties`, prefix `chat`): `chat.redis.address=redis://127.0.0.1:6379`, `chat.allowed-origins=http://localhost:4200,http://localhost:4300`, `chat.max-content-length=2000`, `chat.history-limit=200`, `chat.presence-ttl=60s`, `chat.ticket-ttl=30s`.

### 7.4 Automation: `SimulateDriverAdminChat`

Source: `automation_testing/src/main/java/automation/testing/speedoh/quartz/SimulateDriverAdminChat.java`, pages `AdminPage`, `DriverPortalPage`, `ChatPage`, selectors `Selectors`.

Flow:

1. Provisions users from `users.csv`; requires an admin and at least one driver. Uses `scenario.chat.drivers` (or all drivers) and pairs up to `max(1, min(drivers, concurrency / 2))` drivers — with defaults `concurrency=6`, all 3 demo drivers get a pair. Each driver needs a `SeedDirectory` display name and a seeded order.
2. Messages are tokenised per run and order:
   `Automation admin chat check [run <runToken> / <orderCode>]` and `Automation driver chat check [run <runToken> / <orderCode>]`, rejected if longer than 2000 characters.
3. For each pair, one admin task and one driver task run concurrently, coordinated by a `roomReady` latch:
   - **Admin**: opens the order's chat from the admin orders page (`/orders`): searches `input[aria-label='Search']` for the order code, clicks `button.chat-action[aria-label='Chat']` in `.card.table-wrap tbody tr`, waits for URL `/chat?room=...`, releases `roomReady`. Then waits for `.thread-panel .connection-state[data-state='connected']`, thread title containing order code and driver display name (`section.thread-panel .thread-title strong`), and counterpart online dot (`section.thread-panel .thread-header .online-dot`). Screenshots `admin-chat-open-<orderCode>`; sends its message via `input[aria-label='Message']` + `button[aria-label='Send message']`; waits for the driver's message bubble in `.thread-messages .message-bubble`; re-checks online; screenshots `admin-messages-<orderCode>`.
   - **Driver**: waits for `roomReady` (`scenario.chat.presenceTimeoutMillis`), opens chat via `aside.sidebar a[href='/driver/chat']`, waits for URL `**/driver/chat*`, selects the conversation item `button.conversation-item` filtered by order code and admin display name, waits for connected state/title/counterpart online, screenshots `driver-chat-open-<orderCode>`, sends its message, waits for the admin's message, re-checks online, screenshots `driver-messages-<orderCode>`.
4. Presence online dots are driven by the frontend `/presence` socket; message delivery by `/chat`. Timeouts: `scenario.chat.presenceTimeoutMillis=30000`, `scenario.chat.messageTimeoutMillis=20000`, page actions `sim.defaultTimeoutMillis=20000`.

Screenshots prove “logged-in chat open” and “both messages visible” for each side of each pair.

---

## 8. Skill: Quick automation scaffold for testing

### 8.1 `SimulateAdminDriverChat`: minimal standalone Playwright job

Source: `automation_testing/src/main/java/automation/testing/speedoh/quartz/SimulateAdminDriverChat.java`.

This is the shortest path to a custom browser test. It does not use `SimulationRunner`/`SimulatedUser`; it manages Quartz job status and reports itself:

1. `execute(JobExecutionContext)` looks up the job row by Quartz job name, skips unless status is `Ready`, atomically claims `Ready → In Progress`, creates a report with `ReportService.start`, runs the scenario, completes the report and job on success, or fails both and rethrows `JobExecutionException` on failure.
2. `runScenario(List<ImageReport> screenshots)` launches Chromium with `config.headless()` and optional `sim.browserExecutable`, then logs in:
   - Admin: `config.adminBaseUrl() + config.loginPath()` with hardcoded `ADMIN_EMAIL = admin@speedoh.co.za` and `config.usersPassword()`, waiting for `app-dashboard-shell aside.sidebar`.
   - Portal: `config.portalBaseUrl() + config.loginPath()` with hardcoded `PORTAL_EMAIL = thabo.mokoena@speedoh.co.za`, the same password, browser geolocation `(-26.2041, 28.0473)` with `geolocation` permission, waiting for `app-portal-shell aside.sidebar`.
   - Login helper fills `input[type='email']`, `input[type='password']`, clicks `button[type='submit']`.
   - Takes screenshots `admin-logged-in` and `portal-logged-in` and logs that it is ready for custom steps.

**Where to add steps** — inside `runScenario` between the login block and the closing try-with-resources, marked by the comment block:

```java
// Write your scenario below.
//   adminPage  -> logged-in admin app at http://localhost:4200
//   portalPage -> logged-in driver/customer portal at http://localhost:4300
//
// Example steps:
//   adminPage.locator("xpath=//a[normalize-space()='Orders']").click();
//   portalPage.locator("xpath=//a[normalize-space()='Deliveries']").click();
//   screenshot(adminPage, "admin-orders", screenshots);
```

Playwright supports XPath selectors with the `xpath=` prefix, CSS selectors, role/text selectors, and `filter(...)` on locators. Use `screenshot(page, "label", screenshots)` to attach an `ImageReport` to the scenario report; call it at each meaningful state. For assertions, wait for a locator or URL (`page.waitForURL(...)`, `locator.waitFor(...)`) rather than sleeping; a thrown `RuntimeException` fails the run and preserves the screenshots collected so far.

The current scaffold only verifies that both apps can be logged into; it does not assert any business flow yet.

### 8.2 `SimulateOrderPlacement`: placeholder

Source: `automation_testing/src/main/java/automation/testing/speedoh/quartz/SimulateOrderPlacement.java`.

A stub scenario with no browser work: it finds the job by name and, unless the job is already `In Progress`, sets its status to `Completed`. It does not create a report or screenshots. Use it as a template for the smallest possible Quartz job or replace its body with real order-placement automation.

### 8.3 Adding a new scenario

1. Create a public concrete class in `automation_testing/src/main/java/automation/testing/speedoh/quartz/` that extends `QuartzProcessor` (annotated with `@DisallowConcurrentExecution`, constructor injection for beans). `ScenarioClassResolver` discovers it by scanning that exact package; the API/UI uses its **simple class name** as `clazzJndi`.
2. Choose one of two styles:
   - **Framework style** (recommended for multi-user flows): inject `SimulationRunService`, `SimulationRunner`, `TestUserProvider`; call `runService.runJob(jobName, this::runScenario)`; provision users with `userProvider.provision()`; build `SimulatedUser` tasks with `ScenarioContext` lambdas; use `ctx.step(name, runnable)` for steps (captures a failure screenshot on exception), `ctx.screenshot(label, message)`, `ctx.moveFor(...)`, and `runner.runAll(tasks, runContext)`. See `SimulateDriverAdminChat` and `SimulateLiveDriverMonitoring`.
   - **Standalone style**: inject `SimulationConfig`, `ReportService`, `IAutomationTestingSpeedoh`; launch Playwright yourself as in `SimulateAdminDriverChat`.
3. Put reusable selectors in `Selectors.java` (static nested classes) instead of scattering strings. Put page interactions in a page object extending `BasePage` (`pages/` package) using `waitVisible`, `waitForUrl`, `click`, `fill`, and filtered locators.
4. Capture screenshots through `ScreenShotService.capture(page, label)` (or `ScenarioContext.screenshot` / the local `screenshot` helper). Always close browsers/contexts in try-with-resources or `finally`.
5. If you need schema changes, add a new Liquibase changeset (never edit an applied one).
6. Create a job via the admin UI or API selecting the new class name. Ensure the job `name` is unique.

### 8.4 Legacy `scenarios/` package

`scenarios/Scenario`, `ScenarioContext` are used by the simulation framework (`SimulatedUser`). `ScenarioRegistry`, `MoveOnlyScenario`, and `AdminCloseModalScenario` are legacy and are not wired into any Quartz job; `ScenarioRegistry` reads `scenario.mix.<role>` keys that are intentionally absent from `config.properties` (`SimulationConfigTest.removedDriftKeysAreAbsent` asserts their absence). Do not base new work on `ScenarioRegistry`; add a `QuartzProcessor` scenario instead.

---

## 9. Skill: Using automation to test

### 9.1 Creating a job from the admin UI

1. Log in to admin (`http://localhost:4200/login`) as `admin@speedoh.co.za` / `Speedoh@123`.
2. Open **Automation → Create Automation Test** (`/automation/create`).
3. Fill in:
   - **Name** — required, max 255, must be unique across all jobs.
   - **Description (optional)** — max 2000.
   - **Run at (cron expression)** — required; the job fires once at the next matching time. The form hint shows `*/1 * * * *` (5-field Unix: next minute boundary) and `0 0 12 * * ?` (6-field Quartz: next 12:00).
   - **Scenario** — dropdown populated from `GET /api/automation/scenarios` (falls back to bundled options if the call fails).
4. Submit. On success the UI navigates to **Reports** (`/automation/jobs`). Invalid cron/class or duplicate names are shown as toasts using the server error message.

### 9.2 Creating a job via API

```bash
# Run once at the next minute boundary
curl -sS -X POST http://localhost:8080/api/automation/jobs \
  -H 'Content-Type: application/json' \
  -d '{
    "name": "chat-check-2026-12-21-01",
    "description": "Admin/driver chat smoke check",
    "expression": "*/1 * * * *",
    "clazzJndi": "SimulateDriverAdminChat"
  }'

# Run once at the next 12:00 (Quartz 6-field: sec min hour day month dow)
# expression: "0 0 12 * * ?"

# Run once at 09:30 on weekdays (Quartz 6-field)
# expression: "0 30 9 ? * MON-FRI"

# Five-field Unix expressions are also accepted, e.g. "30 14 * * *" (14:30 daily)
```

Response (`201`):

```json
{
  "id": 12,
  "name": "chat-check-2026-12-21-01",
  "description": "Admin/driver chat smoke check",
  "status": "Ready",
  "expression": "0 */1 * * * ?",
  "clazzJndi": "SimulateDriverAdminChat"
}
```

Note that the stored `expression` is the normalised Quartz form (`0` seconds added to a 5-field Unix expression). To invoke through the backend proxy with an admin JWT, use `http://localhost:9000/api/automation/jobs` with `Authorization: Bearer <admin JWT>` instead of port 8080.

### 9.3 Choosing timing

- Each job is **one-shot at the next cron match**. To run again, create a new job with a new unique name (for example append a timestamp).
- Use `*/1 * * * *` for an immediate smoke run (fires at the next minute boundary, up to ~60 s wait) or a specific future time.
- `sim.durationMillis` caps the whole run (default 300 s). Live monitoring stops moving once the admin observes movement but holds driver sessions until the admin finishes.
- If you restart `automation_testing`, pending one-shot triggers in the in-memory Quartz store are lost; create a new job after restart.

### 9.4 Running visible vs headless

- Default `sim.headless=true`: fast and unattended.
- For debugging a selector or watching live drivers: set `sim.headless=false` in `config.properties` and restart the service. All simulated users open their own Chromium window (4 windows for the live scenario: admin + 3 drivers).
- `sim.browserExecutable` must point to a real Chromium binary, or be blank to use Playwright's bundled browser.

### 9.5 Reading results and screenshots

- Jobs list: admin `/automation/jobs` (or `GET /api/automation/jobs`), showing name, description, status badge.
- Test reports: click a job row → `/automation/tests/:jobId` (`GET /api/automation/jobs/{id}/reports`), showing each run's status, timestamps, and screenshot count.
- Report detail: click a report → `/automation/tests/:jobId/reports/:reportId` (`GET /api/automation/reports/{id}`). Shows test name, status, created/completed, screenshot count, and description — labelled **Failure message** when the status is `Failed`. The failure message is built from the exception and its cause chain, e.g. `ScenarioExecutionException: No marker movement was observed | ...`.
- Screenshot album: the detail page loads screenshots in pages of 12 (`GET /api/automation/reports/{id}/screenshots?page=&size=`) and fetches each image blob from `/api/automation/reports/{id}/images/{index}`; click a thumbnail to open the modal viewer with previous/next navigation.
- Screenshot messages describe the step (for example `Admin live tracking connected with markers for Thabo Mokoena, Pieter van der Merwe, Lerato Dlamini` or `Marker movement observed for Thabo Mokoena`). Framework failures also record `Failure screenshot during '<step>' for <email>` where possible.
- Screenshot files live on disk under `~/screenshots/<yyyy-MM-dd>/` (or `SCREENSHOT_DIR` / `-Dscreenshot.dir`). The report image endpoint returns `404` if a file was deleted or the configured screenshot root changed after capture.

### 9.6 Scenario expectations checklist

| Scenario | Preconditions | What it proves | Expected screenshots |
|---|---|---|---|
| `SimulateLiveDriverMonitoring` | Backend + Redis + admin + portal running; admin + ≥2 seeded drivers; geolocation permission via Playwright; Chromium | Admin map shows all selected drivers at the shared route origin and observes marker movement; drivers hold session until admin verification finishes | `live-tracking-connected-<token>`, `live-tracking-moved-<token>` (+ failure screenshot) |
| `SimulateDriverAdminChat` | Same stack; admin + seeded drivers with display names/orders; Redis for chat/presence | Admin and driver open the order chat, see each other online, and exchange tokenised messages | `admin-chat-open-<order>`, `admin-messages-<order>`, `driver-chat-open-<order>`, `driver-messages-<order>` |
| `SimulateAdminDriverChat` | Backend + admin + portal; seeded demo accounts | Admin and portal login works (scaffold for custom steps) | `admin-logged-in`, `portal-logged-in` |
| `SimulateOrderPlacement` | Service + DB only | Placeholder job transitions to `Completed` | none |

### 9.7 Verification tips

- Check job status transitions (`Ready` → `In Progress` → `Completed`/`Failed`) through `GET /api/automation/jobs/{id}` or the admin UI.
- Check the `report` row description on failure and the screenshots list to see the last successful step.
- For live tracking, confirm the admin `/live-tracking` page shows the connected badge and markers; the scenario fails with `No marker movement was observed` if the 45 s update window expires without a style change.
- For chat, confirm both `/presence` and `/chat` WebSockets connect (connection state `connected` in the thread panel) and the room exists for the order; the admin task creates it by opening the chat.

---

## 10. Scenario catalog

| Class (`clazzJndi`) | Style | Summary | Screenshots |
|---|---|---|---|
| `SimulateLiveDriverMonitoring` | Framework (`SimulationRunService`) | All selected drivers start at the shared route origin (`startDistance = 0.0`), move along the route loop at `sim.stepMeters=40` per 2 s tick, admin opens `/live-tracking`, sees markers, detects first marker style change, captures screenshots, re-verifies marker; drivers hold sessions until admin finishes | `live-tracking-connected-<token>`, `live-tracking-moved-<token>`; failure screenshot on failure |
| `SimulateDriverAdminChat` | Framework (`SimulationRunService`) | Admin opens chat for seeded order; driver opens `/driver/chat` and selects conversation; both see counterpart online and exchange tokenised messages | `admin-chat-open-<code>`, `admin-messages-<code>`, `driver-chat-open-<code>`, `driver-messages-<code>` |
| `SimulateAdminDriverChat` | Standalone Playwright | Logs into admin and portal with demo accounts; scaffold with commented example steps | `admin-logged-in`, `portal-logged-in` |
| `SimulateOrderPlacement` | Minimal Quartz job | Placeholder; marks job `Completed` unless already `In Progress` | none |

Legacy note: `scenarios/MoveOnlyScenario` and `scenarios/AdminCloseModalScenario` exist in the `scenarios/` package with `ScenarioRegistry`, but no Quartz processor uses them.

---

## 11. Troubleshooting

| Symptom | Likely cause / fix |
|---|---|
| `./mvnw` fails with missing wrapper properties | `.mvn/wrapper/maven-wrapper.properties` is absent in `automation_testing`; run system `mvn` instead. |
| Playwright fails to launch Chromium | Verify `sim.browserExecutable` points to an executable Chromium (`/snap/bin/chromium`), or leave it blank and install Playwright's bundled browser. |
| Job stays `Ready` | The one-shot trigger fires at the next matching cron time; check the expression and system clock. A restart loses pending in-memory Quartz triggers (DB rows stay `Ready`) — create a new job. |
| `409 Conflict` on create | Job name already exists (names are unique even though the same scenario class can be reused). Choose a new name. |
| `400` on create | Invalid cron (5-field Unix or 6/7-field Quartz) or unknown/invalid `clazzJndi` (must be a simple class name in `automation.testing.speedoh.quartz`). |
| Login fails in a scenario | Check backend `9000`, admin `4200`, portal `4300`, PostgreSQL seeded by backend Flyway `V1`–`V4`, and credentials in `users.csv` / `users.password`. Admin login redirects to `**/orders*`; driver login requires geolocation permission and redirects to `**/driver/deliveries*`. |
| Driver portal immediately logs out | Browser geolocation not granted over HTTP/origin; `PlaywrightSession` sets the `geolocation` permission for drivers, but a manual browser run must allow location. |
| Live tracking markers never appear | Backend/Redis not running, driver location PUT failing (driver JWT/role), admin not on `/live-tracking` (admin JWT), or Redis GEO/tuple parsing failed. Check backend logs and `fleet:locations:geo` / `fleet:locations:updated`. |
| `No marker movement was observed` | Portal driver did not broadcast a new location within `scenario.live.updateTimeoutMillis=45000`. Confirm `sim.stepMeters` is large enough for the 30 s portal cadence, portal 30 s timer is running, Playwright geolocation permission is set, and `scenario.live.drivers` accounts have seeded names and orders. |
| Driver sessions hang until timeout | Admin task should always release `adminFinished` in `finally`; if a run is manually interrupted, `sim.durationMillis` bounds the wait. Check the admin task failure screenshot/report. |
| Chat room cannot be opened / ticket `403` or `404` | The room must exist first (admin opens the order chat or `POST /api/chat/rooms` with an admin/driver token). The caller must be the room's admin or assigned driver; the order must not be cancelled and must have an assigned driver. |
| Presence dot never turns online | `/presence` WebSocket failed to connect: check `POST /api/presence/tickets`, backend/Redis availability, and `chat.allowed-origins` (default `http://localhost:4200,http://localhost:4300`). Presence requires PING every 30 s and expires after 60 s without one. |
| CORS errors in browser console | Set `SPEEDOH_CORS_ALLOWED_ORIGINS` for backend and `SPEEDOH_CORS_ALLOWED_ORIGINS` (or `app.cors.allowed-origins`) for automation_testing to include the frontend origins. Backend has no default for `SPEEDOH_CORS_ALLOWED_ORIGINS`. |
| Schema validation error at startup | Backend Flyway schema not migrated (run `backend/scripts/create-schema.sh`) or Liquibase changelog not applied to the `speedoh` database. Both services point at the same database by default. |
| Screenshot image endpoint returns `404` | The file was deleted/moved, or the screenshot root changed since capture (`screenshot.dir` / `SCREENSHOT_DIR`). Images must resolve under the current configured root. |
| Port already in use | Check ports: automation_testing `8080`, backend `9000`, admin `4200`, portal `4300`, PostgreSQL `5432`, Redis `6379`. |
| Admin UI cannot reach automation API | The admin `AutomationService` currently targets `http://localhost:8080/api/automation`; run automation_testing on 8080 or update that base URL. |

---

## 12. Testing this project

- Test sources live under `src/test/java` (15 test classes covering configuration, DTO validation, controllers, scheduling, persistence, seed directory/user provider, and simulation runner).
- `SimulationConfigTest` loads `config.properties` and asserts runtime values, including `sim.stepMeters=40.0` and the retained legacy `scenario.live.startSpacingMeters=120.0`; it also asserts keys intentionally removed from config are absent.
- Integration-style tests (`SpeedohApplicationTests`, `SimulationPersistenceIntegrationTest`, `SimulationJobSchedulingRollbackTest` with `@SpringBootTest` / `@ActiveProfiles("test")`) require a reachable PostgreSQL `speedoh` database (default `jdbc:postgresql://localhost:5432/speedoh` or `SPEEDOH_DB_URL`) and run Liquibase on startup; `spring.quartz.auto-startup=false` in `application-test.properties`.
- `mvn -q -DskipTests compile` and `mvn -q -DskipTests test-compile` compile without a database. `mvn test` needs the local PostgreSQL database.
- No new automated tests were added for the live driver monitoring distance change (user constraint: “no new test coverage”); the existing `SimulationConfigTest` expectation was updated for `sim.stepMeters=40.0`.
- Liquibase changesets are append-only; schema changes must be added as new changelog files included in `db.changelog-master.xml`.

---

## 13. References

| Area | Location |
|---|---|
| Cross-service chat contract | `../chat-contract.md` |
| Backend (Spring Boot 3.4.1, port 9000) | `../backend` — fleet: `src/main/java/za/co/speedoh/fleet`, `service/FleetLocationService.java`, `controller/DriverLocationController.java`, `controller/FleetTicketController.java`; chat: `src/main/java/za/co/speedoh/chat`, `presence`, `service/ChatService.java`, `controller/ChatRoomController.java`, `controller/ChatTicketController.java`, `controller/PresenceTicketController.java`; migrations `src/main/resources/db/migration/V1..V4` |
| Admin Angular app (port 4200) | `../admin` — live tracking `src/app/pages/live-tracking`, fleet client `src/app/core/fleet`, chat `src/app/pages/chat`, automation UI `src/app/pages/automation-create`, `automation-jobs`, `automation-test-reports`, `automation-report-detail`, routes `src/app/app.routes.ts` |
| Portal Angular app (port 4300) | `../portal` — driver geolocation `src/app/pages/driver/driver-area`, driver deliveries/chat `src/app/pages/driver`, core services `src/app/core/driver`, `src/app/core/chat`, `src/app/core/presence` |
| Automation service source | `automation_testing/src/main/java/automation/testing/speedoh` |
| Automation configuration | `automation_testing/src/main/resources/config.properties`, `application.properties`, `users.csv` |
| Automation Liquibase changelogs | `automation_testing/src/main/resources/db/changelog/db.changelog-master.xml` |
| Live scenario implementation | `automation_testing/src/main/java/automation/testing/speedoh/quartz/SimulateLiveDriverMonitoring.java` |
| Chat scenario implementation | `automation_testing/src/main/java/automation/testing/speedoh/quartz/SimulateDriverAdminChat.java` |
| Scaffold scenario | `automation_testing/src/main/java/automation/testing/speedoh/quartz/SimulateAdminDriverChat.java` |
