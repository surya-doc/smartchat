# Contributing to SmartChat

## Stack

- **Backend:** Java 17, Spring Boot 4, Spring Security (JWT), STOMP over WebSocket, Spring Data JPA, MySQL 8.4, Flyway, Redis, Kafka
- **Frontend:** Angular 22 in `frontend/` (standalone components, signals, zoneless), Angular Material 3, RxJS
- **Tests:** JUnit 5, Mockito, Testcontainers (real MySQL, Redis and Kafka), MockMvc, Spring's STOMP client, Awaitility; Vitest for the frontend
- **CI:** GitHub Actions (`.github/workflows/ci.yml`) runs `./mvnw verify` and the frontend build and tests on every push

## Conventions

- **Layers:** controller → service → repository. Controllers stay thin; services return DTOs, never entities.
- **Errors:** throw `ResourceNotFoundException` (404), `ForbiddenException` (403), `ConflictException` (409), `BadRequestException` (400), `UnauthorizedException` (401), `FileTooLargeException` (413) or `UnsupportedFileTypeException` (415). `GlobalExceptionHandler` turns them into RFC 9457 ProblemDetail JSON. Never throw a bare `RuntimeException`.
- **Identity:** the Spring Security principal name is the user's **email**, both for REST (`@AuthenticationPrincipal UserDetails#getUsername`) and STOMP (`Principal#getName`). User WebSocket destinations are addressed by email.
- **Authorization:** room access goes through `RoomAccessService` (REST, STOMP handlers, and SUBSCRIBE in `StompAuthChannelInterceptor`).
- **Real-time:** services publish `RoomMessageEvent` / `UserQueueEvent`; `RealtimeEventRelay` pushes them **after the transaction commits** through `WebSocketPublisher`, which goes via Redis Pub/Sub so every instance delivers to its own sessions. Only `RealtimeRedisSubscriber` talks to `SimpMessagingTemplate`.
- **Shared state lives in Redis**, never in instance memory (presence, rate limits, unread counts). Key prefix: `smartchat:`.
- **Domain events go through the outbox:** call `OutboxService` inside the same transaction as the change; never send to Kafka directly from a service. Kafka keys are the aggregate id (room id) so related events stay ordered.
- **Consumers must be idempotent:** deduplicate on `eventId` atomically with the side effect (see `UnreadService`). Unparseable payloads go straight to the DLT; other failures retry with backoff first.
- **Schema:** Flyway owns it (`src/main/resources/db/migration`). Hibernate runs with `ddl-auto: validate`. Never edit a migration that has been merged; add a new `V<n>__...sql`.
- **Queries:** avoid N+1 (use `@EntityGraph` or batch queries); use bulk `@Modifying` updates for mass changes.
- **Config:** everything environment-specific comes from env vars (`application.yml`); local values live in `application-dev.yml`. Personal overrides go in `application-local.yml` (gitignored).
- **Files:** uploads go through `FileService` (type detected from the bytes by `FileTypeDetector`, bytes in `FileStorage`, metadata in `stored_files`). Responses only ever contain signed URLs from `FileUrlSigner`; never expose a storage key or a permanent file URL.
- **Payments:** only a signature-checked webhook (`BillingService#handleWebhook`) may complete a payment or grant Premium. Prices come from `PremiumPlan`, never from the request. New provider events must stay idempotent (event ids in `payment_webhook_events`).
- **Time:** inject `Clock` (from `ClockConfig`) instead of calling `LocalDateTime.now()` in new code, so tests can control it.
- **Tests:** API tests extend `IntegrationTestBase` (shared context + MySQL container); each test registers its own users so tests stay independent. Google is never called from tests: stub `googleTokenVerifier` (a `@MockitoBean` on the base class).

### Frontend (`frontend/`)

- **Structure:** `core/` holds app-wide services (auth, HTTP interceptors, API clients, UI helpers); `features/` holds pages and dialogs grouped by feature. Every route is lazy-loaded.
- **Components:** standalone, `inject()` instead of constructor parameters, signals for state, `input()`/`output()` functions, built-in control flow (`@if`, `@for`).
- **State:** small signal-based stores (`RoomStore`). A store that belongs to a logged-in session is provided by `Shell`, so it is discarded on logout.
- **Real-time:** one STOMP connection per login (`RealtimeService`). Use `realtime.watch(destination)`, which returns an Observable and re-subscribes after a reconnect; listen to `realtime.reconnected` to reload anything missed. Only subscribe to a room topic once the room loaded with a `role` (the server drops the connection on a forbidden SUBSCRIBE).
- **Per-login services** (`RealtimeService`, `RoomStore`, `DmStore`, `PresenceStore`, `NotificationStore`, `ProfileStore`) are provided by `Shell`. A dialog that needs them must be opened with `injector` set, because MatDialog uses the root injector by default.
- **Direct-message queues:** `/user/queue/dm` is only for new messages (they count as unread and can notify); edits, deletes and reactions go to `/user/queue/dm-updates`. Keep it that way, or an edit will show up as a new unread message.
- **HTTP:** API calls go through the `core/api` clients. `authInterceptor` adds the JWT and logs out on 401; `errorInterceptor` shows the ProblemDetail `detail` as a snackbar. Pass `skipErrorToast()` when a component shows the error itself (forms).
- **Forms:** reactive forms with the same rules as the backend DTOs; server field errors are put on the controls with `applyServerErrors`.
- **Avatars and files:** show users with `<app-avatar [name] [url]>` (falls back to initials); turn the API's relative signed URLs into full ones with `fileUrl()`.
- **Styling:** only Material system variables (`--mat-sys-*`), so light and dark mode both work. Format with Prettier (`npx prettier --write src`).

## Workflow

- One branch and one pull request per feature, named after what it does: `feature/<functionality>` (e.g. `feature/redis-presence-fanout-rate-limiting`), `fix/<problem>`, `docs/<topic>`.
- Pull requests are squash-merged. CI must be green before review.
- PR descriptions explain the design decisions, not just the diff.

## Run locally

```bash
docker compose up -d        # MySQL :3307, Redis :6379, Kafka :9092
./mvnw spring-boot:run      # http://localhost:8080 (dev profile)
./mvnw verify               # all backend tests (needs Docker for Testcontainers)

cd frontend
npm install
npm start                   # http://localhost:4200
npm test                    # frontend unit tests (Vitest)
```
