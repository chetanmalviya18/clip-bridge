# ClipBridge

**Real-Time Cross-Device Actionable Clipboard & Link-Dispatch Platform**

ClipBridge eliminates the friction of messaging yourself links, commands, code snippets, or screenshots across devices. Copy anything on your desktop (via a lightweight Java 21 SystemTray daemon) or share directly from your phone (via an installable React PWA with the Android Web Share Target API) to sync items in real time across registered devices, track link lifecycles (`UNOPENED` → `OPENED` → `APPLIED` → `ARCHIVED`), and surface 24-hour overdue link reminders.

Engineered for **8 GB RAM laptops** (Windows 11 + Docker Desktop WSL2) with memory-capped containers and Apache Kafka in KRaft mode (no Zookeeper).

---

## Architecture

```text
[Android / React PWA :5173] ──(HTTPS REST / Share Target)──┐
[Desktop Java 21 Tray Agent] ─(STOMP WS / REST / Guard)────┼──> [device-sync-service :8081]
[Web Vault Dashboard :5173] ──(STOMP /ws-clip + REST)──────┘       │        │        │
                                                                   │        │        └─(PNG <=2MB)─> [clip-vault-service :8082 /internal]
                                                    (ACID Users &  │        │ (Pub/Sub, Presence,
                                                     Devices)      ▼        │  Pairing & Offline Q)
                                                            [PostgreSQL 16] ▼
                                                              (:5433)    [Redis 7 :6379]
                                                                            │
                                                                  (Kafka: clip.events :9092)
                                                                            ▼
                                                              [clip-vault-service :8082]
                                                               (Classifier, SSRF-Safe Jsoup,
                                                                Hybrid Search & 24h Watchdog)
                                                                            │
                                                                            ▼
                                                            [PostgreSQL 16 clipbridge_vault]
```

### Services & Clients

| Component | Stack / Port | Responsibilities |
| --- | --- | --- |
| **`device-sync-service`** | Spring Boot `3.5.16`, Java 21 (Virtual Threads), `:8081` | Email/password JWT auth, 6-digit Redis pairing (`TTL 300s`), `registered_devices` management, Redis instant device revocation (`revoked:device:{uuid}`), STOMP WebSockets (`/ws-clip`), 5s SHA-256 deduplication, offline catch-up queues (`TTL 7d`), Redis Pub/Sub bridge (`user:clips:{userId}`), and Kafka producer (`clip.events`). |
| **`clip-vault-service`** | Spring Boot `3.5.16`, Java 21 (Virtual Threads), `:8082` | Resilient Kafka consumer (`DefaultErrorHandler`), deterministic classification (`URL`, `COMMAND`, `CODE`, `IMAGE`, `TEXT`) + job-board auto-tagging, SSRF-safe `@Async` Jsoup OpenGraph scraping, PostgreSQL `JSONB` + `tsvector` + escaped `ILIKE` hybrid search, `BYTEA` media storage (`<= 2 MB`), and hourly 24-hour `UNOPENED` link watchdog. |
| **`clipbridge-desktop-agent`** | Standalone Java 21, `HttpClient`, `WebSocket`, `SystemTray` | 350ms OS clipboard watcher (`stringFlavor` + `imageFlavor` PNG), SHA-256 echo-loop prevention (`lastLocalHash` / `lastRemoteHash`), **local `SensitiveContentFilter`** (OTPs, Luhn payment cards, passwords, private keys/JWTs/`.env` secrets), **"Pause Sync for 5 min"** tray timer, minimal STOMP 1.2 client, `Auto-Copy`, and `Auto-Open URLs`. |
| **`clipbridge-web`** | React 19, TypeScript, Tailwind CSS v4, Vite 6 PWA, `:5173` | Persistent Vault Dashboard, filter tabs (`All`, `Unopened`, `Overdue >24h`, `Code & Cmd`, `Applied`, `Archived`), 300ms debounced search, `IndexedDB` auth shared with `public/sw.js` (`POST /share-target`), device pairing modal, and live STOMP synchronization. |

---

## Key Security & Reliability Safeguards

* **Multi-Tenant Isolation:** Every clip, image download, lifecycle mutation, and STOMP `/user/queue/*` subscription is strictly scoped by the authenticated JWT `userId`.
* **Instant Device Revocation:** Revoking a device writes `revoked:device:{deviceUuid}` in Redis; both `:8081` and `:8082` JWT filters check it in `O(1)` time before authorizing requests.
* **Local Privacy Guard (`clipbridge-desktop-agent`):** Blocks plain 4–8 digit OTPs/PINs, Luhn-valid payment card numbers, password-shaped single-line tokens, private keys, JWTs, API tokens, and `.env` secret lines locally in memory before any network call, paired with a **"Pause Sync for 5 min"** tray control.
* **SSRF Protection (`clip-vault-service`):** Validates `http`/`https` schemes and checks resolved DNS IPs via `SsrfValidator` (including 1-hop 3xx redirects) to block loopback, private RFC 1918, link-local (`169.254.0.0/16`), and multicast ranges prior to Jsoup requests.

---

## Setup & Running Locally (Windows 8 GB RAM)

### 1. Cap Docker Desktop WSL2 Memory (Recommended)
Create or update `%UserProfile%\.wslconfig` and run `wsl --shutdown` in PowerShell before starting Docker Desktop:

```ini
[wsl2]
memory=2560MB
swap=2GB
processors=2
```

### 2. Configure Environment & Start Infrastructure
Docker Compose exposes PostgreSQL on port `5433` (to avoid conflicting with local WSL Postgres on `5432`), Redis on `6379`, and Kafka KRaft on `9092`:

```bash
cp .env.example .env
docker compose up -d
docker compose ps
```

Total container limits stay under **~896 MB** (`Postgres 256M`, `Redis 128M`, `Kafka KRaft 512M`).

### 3. Run Backend Services & Web Frontend (Git Bash / PowerShell)

```bash
# Terminal 1 — Device Sync Service (:8081)
cd device-sync-service && mvn spring-boot:run -Dspring-boot.run.jvmArguments="-Xmx256m"

# Terminal 2 — Clip Vault Service (:8082)
cd clip-vault-service && mvn spring-boot:run -Dspring-boot.run.jvmArguments="-Xmx256m"

# Terminal 3 — React PWA (:5173)
cd clipbridge-web && npm install && npm run dev
```

* **Web App:** `http://localhost:5173`
* **Swagger UI (`device-sync-service`):** `http://localhost:8081/swagger-ui/index.html`
* **Swagger UI (`clip-vault-service`):** `http://localhost:8082/swagger-ui/index.html`

### 4. Build & Run the Desktop SystemTray Agent

```bash
# Build executable shaded JAR
mvn -f clipbridge-desktop-agent/pom.xml clean package

# First-time run with a 6-digit pairing code generated from ClipBridge Web:
java -Xmx64m -jar clipbridge-desktop-agent/target/clipbridge-desktop-agent-0.1.0-SNAPSHOT.jar --pair=123456

# Subsequent runs reuse saved ~/.clipbridge/credentials.json automatically:
java -Xmx64m -jar clipbridge-desktop-agent/target/clipbridge-desktop-agent-0.1.0-SNAPSHOT.jar
```

Optional CLI flags: `--server=http://localhost:8081`, `--web-url=http://localhost:5173`, `--device-name="Work Laptop"`, `--headless`.

### 5. Android PWA HTTPS Testing (Web Share Target)
Android Chrome requires `https://` to install a PWA and register `share_target`. Expose Vite (`:5173`) over HTTPS with Cloudflare Tunnel (or ngrok):

```bash
cloudflared tunnel --url http://localhost:5173
```

---

## Core API Surface

### `device-sync-service` (`:8081`)
* `POST /api/v1/auth/register` & `POST /api/v1/auth/login` — User registration/login returning JWT.
* `GET /api/v1/auth/me` — Authenticated user profile.
* `POST /api/v1/devices/pairing-code` — Generate 6-digit pairing code (`TTL 300s`).
* `POST /api/v1/devices/pair` — Pair `DESKTOP_AGENT` / `WEB_PWA` and issue long-lived device JWT.
* `POST /api/v1/devices/register-current` — Auto-register the active browser session on login.
* `GET /api/v1/devices` — List devices merged with live Redis presence.
* `PATCH /api/v1/devices/{deviceUuid}/preferences` — Update `autoCopyEnabled` and `autoOpenUrls`.
* `DELETE /api/v1/devices/{deviceUuid}` — Revoke device in Postgres and Redis cache.
* `POST /api/v1/clips/push` & `POST /api/v1/clips/upload` — Push text/URL/code (`<= 100 KB`) or screenshot (`<= 2 MB`).
* `WS /ws-clip` — STOMP WebSocket (`/user/queue/clips`, `/user/queue/updates`, `/app/device.heartbeat`).

### `clip-vault-service` (`:8082`)
* `GET /api/v1/clips?status=&type=&isOverdue=&isPinned=&q=&page=0&size=20` — Paginated hybrid search.
* `GET /api/v1/clips/{clipUuid}/image` — Authenticated screenshot download.
* `PATCH /api/v1/clips/{clipUuid}/status` — Transition `UNOPENED` / `OPENED` / `APPLIED` / `ARCHIVED`.
* `PATCH /api/v1/clips/{clipUuid}/pin` — Pin or unpin clip.
* `DELETE /api/v1/clips/{clipUuid}` — Delete clip and cascaded attachment.

---

## Verification & Tests

```bash
mvn -f device-sync-service/pom.xml test
mvn -f clip-vault-service/pom.xml test
mvn -f clipbridge-desktop-agent/pom.xml test
npm --prefix clipbridge-web run build
```

---

## Repository Structure

```text
clipbridge/
├── .specs/                    # Feature requirements, design, and task specs (SDD)
├── docker-compose.yml         # Memory-capped PostgreSQL 16, Redis 7, Kafka 3.9 (KRaft)
├── postgres-init/             # Creates clipbridge_devices and clipbridge_vault databases
├── device-sync-service/       # Spring Boot :8081 (Auth, Pairing, STOMP, Redis, Kafka producer)
├── clip-vault-service/        # Spring Boot :8082 (Kafka consumer, Jsoup, Search, 24h Watchdog)
├── clipbridge-desktop-agent/  # Standalone Java 21 SystemTray daemon + Privacy Guard
└── clipbridge-web/            # React 19 + TypeScript + Tailwind v4 PWA
```
