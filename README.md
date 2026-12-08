# SmartChat

[![CI](https://github.com/surya-doc/smartchat/actions/workflows/ci.yml/badge.svg)](https://github.com/surya-doc/smartchat/actions/workflows/ci.yml)

A real-time chat platform: public and private rooms, direct messages, file sharing with an in-chat file converter, an AI assistant, profiles, Google sign-in and a Premium plan, with replies, reactions, typing indicators, presence and notifications, built with **Spring Boot 4, STOMP over WebSocket, MySQL, Redis and Kafka** and an **Angular 22** web app.

> 🚧 In active development. See the [roadmap](#roadmap) below.

## Features

- **Auth:** register/login with JWT, or **Sign in with Google** (the Google ID token is verified on the server against Google's published keys, then exchanged for the app's own JWT); every new user joins `#general`
- **Profiles:** profile photo (cropped, resized and re-encoded on the server, which also strips photo metadata) and a short bio; click anyone's name to see their profile card
- **File sharing:** send images, PDFs, Office documents, ZIP and text files in rooms and DMs; the type is detected from the file's bytes (not its name), files are served through short-lived signed URLs, and unsent or deleted files are cleaned up automatically
- **In-chat file converter:** attach a file, pick "Convert", send the result without leaving the chat. Images (PNG, JPG, GIF, WebP) to PNG, JPEG or PDF with size and quality presets; PDF to page images or plain text; CSV to JSON and back. Conversions run on a bounded worker pool, status is pushed over WebSocket, and decoding is capped so a small file can't exhaust memory (pixel limit, page limit, DPI scaled down for huge pages)
- **AI assistant (SmartBot):** chat with an AI in a pinned DM. Answers stream in word by word, are rendered as Markdown, and can read text files and PDFs you attach. Questions go through the outbox to Kafka, so slow model calls never block a request, survive restarts and are answered exactly once. Works with any OpenAI-compatible API, including free ones: a local model with Ollama, or Groq's free tier. Per-user daily question limit (higher for Premium)
- **Premium:** a ₹199 / 30-day plan with a bigger upload limit, more SmartBot questions and a badge. Pay with **Razorpay** (test mode: its real checkout, no money moves), Stripe, or a built-in test checkout when neither is configured. Razorpay results are signature-checked and confirmed with Razorpay's API before Premium starts; webhooks are signature-checked and idempotent; full transaction history
- **Rooms:** public rooms (join instantly) and private rooms (invite links or admin-approved join requests)
- **Messaging:** real-time room messages and DMs over STOMP; replies, edit, delete (room admins can moderate), emoji reactions, search, typing indicators and paged history in both rooms and DMs
- **Presence:** online/offline from server-side WebSocket session events, shared across instances in Redis, correct across tabs, and self-healing if an instance crashes
- **Horizontal scaling:** WebSocket events fan out through Redis Pub/Sub, so users on different instances still see each other's messages
- **Rate limiting:** per-user message limit shared by all instances (HTTP 429 + `Retry-After`)
- **Event pipeline:** messages emit events through a transactional outbox to Kafka; consumers are idempotent, retry with backoff and park poison messages in a dead-letter topic
- **Unread counts:** per user and room, maintained asynchronously by a Kafka consumer in Redis and pushed live to every open tab
- **Notifications:** stored, and pushed live to the user's open sessions
- **Security:** JWT on REST and on STOMP CONNECT; room membership enforced on every read, write and subscription
- **Errors:** consistent RFC 9457 ProblemDetail JSON for every failure
- **Web app (Angular):** live chat over one shared WebSocket connection (reconnects and catches up by itself); typing indicators and online dots; replies, edits, deletes and emoji reactions; message search; older history on demand; direct messages; live unread badges; a notifications bell; join requests with an admin approval panel; invite links; light and dark mode; works on phones

## Tech stack

| Layer | Tech |
|---|---|
| Backend | Java 17, Spring Boot 4, Spring Security, Spring WebSocket (STOMP), Spring Data JPA, JJWT (app tokens and Google ID tokens) |
| Frontend | Angular 22 (standalone components, signals, zoneless), Angular Material 3, RxJS |
| Data | MySQL 8.4 with Flyway migrations (`ddl-auto: validate`) |
| Real-time & state | Redis (Pub/Sub fan-out, presence, rate limiting, cache) |
| Events | Kafka (transactional outbox, idempotent consumers, retries, DLT) |
| Files | Pluggable `FileStorage` (local disk by default), HMAC-signed download URLs |
| Payments | Razorpay Orders API + checkout.js, Stripe Checkout over its REST API, or the built-in simulated checkout; HMAC-SHA256 signatures |
| File conversion | Apache PDFBox, JDK ImageIO with the TwelveMonkeys WebP plugin |
| AI | Any OpenAI-compatible chat API over the JDK `HttpClient` with server-sent events (Ollama locally, or Groq's free tier); `marked` for Markdown in the browser |
| Tests | JUnit 5, Mockito, Testcontainers, MockMvc; Vitest for the frontend |
| CI | GitHub Actions |

## Run it locally

Prerequisites: JDK 17+, Docker Desktop, Node.js 22.22+ or 24.15+.

```bash
git clone https://github.com/surya-doc/smartchat.git
cd smartchat
docker compose up -d          # MySQL on 3307, Redis on 6379, Kafka on 9092
./mvnw spring-boot:run        # Windows PowerShell: .\mvnw spring-boot:run
```

The API runs on `http://localhost:8080` using the `dev` profile (`src/main/resources/application-dev.yml`).

Start the web app in a second terminal:

```bash
cd frontend
npm install
npm start                     # http://localhost:4200
```

Run the tests:

```bash
./mvnw verify                 # backend (Docker must be running)
cd frontend && npm test       # frontend unit tests
```

## Configuration

`application.yml` reads all environment-specific values from environment variables:

| Variable | Purpose |
|---|---|
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | MySQL connection |
| `JWT_SECRET` | HS256 signing key, at least 32 bytes |
| `JWT_EXPIRATION_MS` | Token lifetime (default 24h) |
| `FRONTEND_URL` | Used to build invite links |
| `CORS_ALLOWED_ORIGINS` | Comma-separated list of allowed frontend origins |
| `REDIS_URL` | Redis connection, e.g. `redis://localhost:6379` or `rediss://user:pass@host:port` |
| `KAFKA_BOOTSTRAP_SERVERS` | Kafka brokers (default `localhost:9092`) |
| `FILES_STORAGE_DIR` | Where uploaded files are stored (default `./data/uploads`) |
| `FILES_SIGNING_SECRET` | Signs file download URLs, at least 32 bytes |
| `GOOGLE_CLIENT_ID` | OAuth client id for "Sign in with Google"; leave empty to hide the button |
| `BILLING_WEBHOOK_SECRET` | Payment webhook secret: Stripe's `whsec_...`, or any long random string for the simulated checkout |
| `RAZORPAY_KEY_ID`, `RAZORPAY_KEY_SECRET` | Razorpay test keys (`rzp_test_...`); when set, payments use Razorpay's checkout |
| `RAZORPAY_WEBHOOK_SECRET` | Optional: secret of a Razorpay webhook pointing at `/api/billing/razorpay/webhook` (deployed only) |
| `STRIPE_SECRET_KEY` | Optional `sk_test_...` key; without it (and without Razorpay) payments use the built-in simulated checkout |
| `ASSISTANT_BASE_URL` | OpenAI-compatible API for SmartBot, e.g. `http://localhost:11434/v1` (Ollama) or `https://api.groq.com/openai/v1`; empty = not connected |
| `ASSISTANT_API_KEY` | API key for that service (not needed for Ollama) |
| `ASSISTANT_MODEL` | Model name, e.g. `llama3.2:3b` for Ollama, or a model id from the Groq console |

### Turning on Google sign-in

1. In [Google Cloud Console](https://console.cloud.google.com/apis/credentials), create an **OAuth client ID** of type *Web application* (free, no billing needed).
2. Under **Authorized JavaScript origins**, add `http://localhost:4200` (and your deployed frontend's URL later).
3. Start the backend with `GOOGLE_CLIENT_ID=<the client id>`. The login and sign-up pages then show the Google button; no frontend rebuild is needed.

### Payments

Three options, picked automatically:

1. **Razorpay test mode** (recommended; free, no KYC, works in India). "Upgrade to Premium" opens Razorpay's real checkout over the page; no money moves.
   1. Sign up at [dashboard.razorpay.com](https://dashboard.razorpay.com/signup), switch to **Test Mode**, and under **Account & Settings → API Keys** generate a test key.
   2. Start the backend with `RAZORPAY_KEY_ID=rzp_test_...` and `RAZORPAY_KEY_SECRET=...`.
   3. Pay with one of the test cards from Razorpay's docs, or pick Netbanking and click **Success** on the test bank page.

   After paying, the app sends Razorpay's result to `POST /api/billing/razorpay/verify`; the server checks its signature, reads the payment from Razorpay's API (capturing it if needed) and only then starts Premium. Once deployed, also add a webhook in the Razorpay dashboard (URL `https://<backend>/api/billing/razorpay/webhook`, events `payment.captured` and `order.paid`) and set its secret as `RAZORPAY_WEBHOOK_SECRET`, so a payment still completes if the browser closes too early.
2. **Stripe**, with `STRIPE_SECRET_KEY`: checkout on Stripe's page, completed by `POST /api/billing/webhook`. (New Stripe accounts are invite-only in India.)
3. **Neither**: SmartChat's own test checkout page, no card details. Paying there makes the server sign a Stripe-format `checkout.session.completed` event and run it through the same webhook code a real Stripe call uses.

### AI assistant (free)

SmartBot works out of the box, but until it's connected to a model it only replies with these setup steps. Two free ways to connect it:

**Option 1: Ollama, on your own computer** (no account, nothing leaves your machine; needs a few GB of free RAM)

```bash
docker compose --profile ai up -d ollama        # or install Ollama from ollama.com
docker compose exec ollama ollama pull llama3.2:3b
```
Then start the backend with `ASSISTANT_BASE_URL=http://localhost:11434/v1` and `ASSISTANT_MODEL=llama3.2:3b`. Any model from the Ollama library works; small ones (1-4B) answer quickly on a laptop CPU.

**Option 2: Groq's free tier** (hosted and fast; no credit card)

1. Sign up at [console.groq.com](https://console.groq.com) and create an API key.
2. Start the backend with `ASSISTANT_BASE_URL=https://api.groq.com/openai/v1`, `ASSISTANT_API_KEY=<your key>` and `ASSISTANT_MODEL=openai/gpt-oss-120b` (or another chat model your key can use; list them with `curl https://api.groq.com/openai/v1/models -H "Authorization: Bearer <your key>"`).

The free tier has rate limits; when they're hit, SmartBot says so instead of failing. Other OpenAI-compatible services (OpenRouter, Google's Gemini OpenAI endpoint, LM Studio) work the same way.

Each user can ask 20 questions a day (100 with Premium); `/clear` starts a fresh conversation and `/help` lists what SmartBot can do. Tune limits and context size under `app.assistant` in `application.yml`.

## API overview

Ready-to-run requests: [`docs/api-examples.http`](docs/api-examples.http) (VS Code REST Client or IntelliJ HTTP Client).

| Method | Path | Description |
|---|---|---|
| POST | `/api/auth/register` | Create an account, returns a JWT |
| POST | `/api/auth/login` | Log in, returns a JWT |
| POST | `/api/auth/google` | Sign in with a Google ID token (`{ credential }`), returns a JWT |
| GET | `/api/auth/providers` | Which sign-in options are on (`googleClientId`) |
| GET | `/api/users/me` | Current user's profile: avatar, bio, plan, upload limit |
| PUT | `/api/users/me` | Update the bio |
| POST / DELETE | `/api/users/me/avatar` | Upload (multipart `file`) / remove the profile photo |
| GET | `/api/users/online` | Usernames online right now |
| GET | `/api/users/search?q=` | Find other users by name (no emails) |
| GET | `/api/users/{id}` | Another user's public profile: avatar, bio, Premium badge |
| POST | `/api/files` | Upload a file to attach (multipart `file`); send its `id` as `attachmentId` |
| GET | `/api/files/{id}/conversions` | What an unsent upload can be converted to (`format`, `label`, size/quality options) |
| POST | `/api/files/{id}/conversions` | Start a conversion (`{ target, maxDimension?, quality? }`), returns 202 with the job |
| GET | `/api/conversions/{id}` | A conversion job; once `DONE`, `result` is the new attachment to send |
| GET | `/api/assistant` | SmartBot's user id, whether a model is connected, and today's questions left; ask it by sending a DM |
| GET | `/api/files/{id}?expires=&signature=` | Download through a signed URL (no JWT needed) |
| GET | `/api/billing` | Plans, Premium status and whether payments are in test mode |
| POST | `/api/billing/checkout` | Start a checkout (`{ plan }`), returns the `checkoutUrl` |
| GET | `/api/billing/payments` | Transaction history |
| GET | `/api/billing/payments/{id}` | One payment (polled after returning from checkout) |
| POST | `/api/billing/checkout/{sessionId}/simulate` | The test checkout's Pay / Cancel buttons |
| POST | `/api/billing/webhook` | Payment provider webhook (signature-checked, idempotent) |
| POST | `/api/billing/razorpay/verify` | Verify Razorpay's checkout result (`{ paymentId, razorpayPaymentId, razorpaySignature }`) and complete the payment |
| POST | `/api/billing/razorpay/webhook` | Razorpay webhook (`X-Razorpay-Signature`, idempotent by `X-Razorpay-Event-Id`) |
| GET | `/api/rooms` | Public rooms |
| GET | `/api/rooms/mine` | Rooms I'm a member of, with my `role` (ADMIN or MEMBER) |
| GET | `/api/rooms/unread` | Unread count per room for me (`{ roomId: count }`) |
| POST | `/api/rooms/{id}/read` | Mark a room as read |
| POST | `/api/rooms` | Create a room (`isPrivate` for private) |
| POST | `/api/rooms/{id}/join` | Join a public room / request to join a private one |
| GET | `/api/rooms/{id}/messages?before=` | Latest 50 messages, newest first; `before=<messageId>` pages back through older ones (members only) |
| POST | `/api/rooms/{id}/messages` | Post a message: `content`, `attachmentId`, or both (REST alternative to STOMP `/app/chat.send`) |
| GET | `/api/rooms/{id}/messages/search?q=` | Search messages |
| POST | `/api/rooms/{id}/invites` | Create an invite link (admins, private rooms) |
| POST | `/api/rooms/invites/{token}/accept` | Accept an invite |
| GET | `/api/rooms/{id}/join-requests` | Pending requests (admins) |
| POST | `/api/rooms/{id}/join-requests/{reqId}/approve` \| `reject` | Review a request |
| PUT / DELETE | `/api/messages/{id}` | Edit / delete a message |
| POST | `/api/messages/{id}/reactions` | Toggle an emoji reaction |
| POST | `/api/dm` | Send a direct message |
| GET | `/api/dm` | My conversations: latest message and unread count per person |
| GET | `/api/dm/{userId}?before={messageId}` | One conversation, newest first, 50 per page (`before` is optional) |
| GET | `/api/dm/{userId}/search?q=` | Search one conversation |
| POST | `/api/dm/{userId}/read` | Mark a conversation as read |
| PUT | `/api/dm/messages/{id}` | Edit your own DM |
| DELETE | `/api/dm/messages/{id}` | Delete your own DM |
| POST | `/api/dm/messages/{id}/reactions` | Toggle an emoji reaction on a DM |
| GET | `/api/notifications`, `/api/notifications/unread` | Notifications |

### WebSocket (STOMP)

Connect to `/ws` (SockJS) with header `Authorization: Bearer <jwt>` on CONNECT.

| Direction | Destination | Payload |
|---|---|---|
| send | `/app/chat.send` | `{ roomId, content, replyToId?, attachmentId? }` |
| send | `/app/dm.send` | `{ receiverId, content, replyToId?, attachmentId? }` |
| send | `/app/chat.typing` | `{ roomId, typing }` |
| send | `/app/dm.typing` | `{ recipientId, typing }` |
| subscribe | `/topic/room.{id}` | new or updated message (upsert by `id`) |
| subscribe | `/topic/room.{id}.typing` | `{ roomId, username, typing }` |
| subscribe | `/topic/presence` | `{ username, online }` |
| subscribe | `/user/queue/dm` | new direct messages (sent and received) |
| subscribe | `/user/queue/dm-updates` | edited, deleted or reacted-to DMs, as the full message |
| subscribe | `/user/queue/dm-typing` | `{ userId, username, typing }` from the person you're talking to |
| subscribe | `/user/queue/notifications` | notifications |
| subscribe | `/user/queue/unread` | `{ roomId, count }` whenever your unread count for a room changes |
| subscribe | `/user/queue/conversions` | a conversion job whenever its status changes |
| subscribe | `/user/queue/assistant` | `{ requestMessageId, text, done }` while SmartBot writes an answer |
| subscribe | `/user/queue/errors` | `{ message }` when a frame is rejected |

## Roadmap

- [x] Flyway-managed schema, ProblemDetail errors, room-level authorization on REST and STOMP, integration tests, CI
- [x] Redis: shared presence, rate limiting, caching, cross-instance WebSocket fan-out
- [x] Kafka: transactional outbox, unread counters, idempotent consumers, retries and a dead-letter topic
- [x] Angular frontend: auth, rooms sidebar with unread badges, create/browse/join rooms, invite links, message history and sending
- [x] Live chat: WebSocket messages, typing, presence, live unread badges, notifications, replies, edits, deletes, reactions, search, history paging, direct messages, join-request approvals
- [x] Direct messages on par with rooms: replies, edits, deletes, reactions, typing, search and paged history
- [x] Profiles (photo and bio), file sharing in rooms and DMs, Google sign-in, Premium checkout with webhooks and transaction history
- [x] In-chat file converter (images, PDF, CSV/JSON) and SmartBot, an AI assistant on free models (Ollama or Groq)
- [x] Razorpay test-mode checkout for Premium
- [ ] Office documents to PDF in the converter (LibreOffice in its own container, e.g. Gotenberg)
- [ ] SmartBot in rooms (`@smartbot`), "summarize what I missed", suggested replies
- [ ] Deployment with a live demo, architecture diagram and API docs (OpenAPI)

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md) for conventions and the development workflow.
