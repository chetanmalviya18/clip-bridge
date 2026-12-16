# ClipBridge — Technical Design Specification (`design.md`)

**Status:** Draft — Pending User Approval (SDD Stage 2 of 3)  
**Based On:** Approved [requirements.md](file:///d:/My-Projects/Java%20Full%20STack/ClipBridge/.specs/clipbridge/requirements.md)  
**Target Workspace:** `d:\My-Projects\Java Full STack\ClipBridge`  

---

## 1. High-Level Architecture & Service Boundaries

ClipBridge uses a **2-microservice backend**, **3-container infrastructure**, and **2 client applications** tailored to an 8 GB RAM Windows (WSL2) development machine.

```text
[Android PWA (Share Target)] ──(HTTPS via Tunnel -> Vite :5173)──┐
[Desktop Java OS Agent]      ──(REST Push + STOMP WS)────────────┼──> [device-sync-service :8081]
[React Web Dashboard]        ──(REST + STOMP WS)─────────────────┘      │     │            │
                                                                        │     │            │ (Internal RestClient:
                                                                (ACID)  │     │ (Pub/Sub,  │  ≤2MB Screenshot)
                                                                        ▼     │  Presence, ▼
                                                          [Postgres DB:       │  Revoked, [clip-vault-service :8082]
                                                           clipbridge_devices]│  Offline Q)  │          │
                                                                              ▼              │          │
                                                                          [Redis 7] <────────┘          ▼
                                                                              ▲               [Postgres DB:
                                                                              │                clipbridge_vault]
                                                            (Kafka: clip.events)              (JSONB + tsvector +
                                                                              └──────────────► BYTEA attachments)
```

### Key Design Guarantees
1. **Single Postgres Container, Strict Service Isolation:** `postgres:16-alpine` hosts two separate databases initialized via `postgres-init/01-init-databases.sql`:
   * `clipbridge_devices` (owned exclusively by `device-sync-service :8081`)
   * `clipbridge_vault` (owned exclusively by `clip-vault-service :8082`)
2. **No Binary Blobs in Kafka or Redis:** Screenshots (`≤ 2 MB`) uploaded to `POST /api/v1/clips/upload` (`:8081`) are persisted synchronously to `:8082` via internal `RestClient` (`POST /internal/clips/media`) inside an atomic transaction creating both `clip_items` (`IMAGE`) and `clip_attachments` (`BYTEA` with `ON DELETE CASCADE`). `:8081` then publishes only lightweight metadata (`imageUrl`, `mimeType`, `sizeBytes`) to STOMP and Kafka `clip.events` (where `:8082`'s consumer performs `ON CONFLICT (clip_uuid) DO NOTHING` for idempotency).
3. **Closed Live-Update Loop (`8082 → Redis Pub/Sub → 8081 → STOMP`):** `clip-vault-service` (`:8082`) publishes `ClipUpdateEvent` JSON messages to Redis channel `user:clips:{userId}` whenever URL enrichment completes, status/pin changes, 24h watchdog flags an item overdue, or a clip is deleted. `device-sync-service` (`:8081`) subscribes via `RedisMessageListenerContainer` and forwards updates to `/user/queue/updates`.
4. **Tunnel-Ready Vite Proxy:** `clipbridge-web` configures `server.allowedHosts: true` in `vite.config.ts` (required when accessed through Cloudflare Tunnel / ngrok) and proxies REST + WebSocket traffic cleanly across `:8081` and `:8082`.

---

## 2. Monorepo Structure

```text
clipbridge/
├── .env.example
├── docker-compose.yml
├── postgres-init/
│   └── 01-init-databases.sql
├── device-sync-service/              # Port 8081 (Spring Boot 3.5.x, Java 21)
├── clip-vault-service/               # Port 8082 (Spring Boot 3.5.x, Java 21)
├── clipbridge-desktop-agent/         # Standalone Java 21 SystemTray daemon
└── clipbridge-web/                   # Port 5173 (React 19 + TS + Tailwind + Vite PWA)
```

---

## 3. PostgreSQL Schemas & Flyway Migrations

### 3.1 `clipbridge_devices` (`device-sync-service` — `V1__init_devices.sql`)

```sql
CREATE TABLE users (
    id BIGSERIAL PRIMARY KEY,
    email VARCHAR(255) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    full_name VARCHAR(120) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE UNIQUE INDEX idx_users_email_lower ON users (LOWER(email));

CREATE TABLE registered_devices (
    id BIGSERIAL PRIMARY KEY,
    device_uuid VARCHAR(64) NOT NULL UNIQUE,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    device_name VARCHAR(100) NOT NULL,
    device_type VARCHAR(30) NOT NULL CHECK (device_type IN ('DESKTOP_AGENT', 'WEB_PWA')),
    auto_copy_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    auto_open_urls BOOLEAN NOT NULL DEFAULT FALSE,
    last_seen_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_devices_user_id ON registered_devices(user_id);
```

### 3.2 `clipbridge_vault` (`clip-vault-service` — `V1__init_vault.sql`)

```sql
CREATE TABLE clip_items (
    id BIGSERIAL PRIMARY KEY,
    clip_uuid UUID NOT NULL UNIQUE,
    user_id BIGINT NOT NULL,
    source_device_uuid VARCHAR(64) NOT NULL,
    target_device_uuid VARCHAR(64),
    content_type VARCHAR(20) NOT NULL CHECK (content_type IN ('URL', 'COMMAND', 'CODE', 'IMAGE', 'TEXT')),
    raw_content TEXT NOT NULL,
    content_hash VARCHAR(64) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'UNOPENED' CHECK (status IN ('UNOPENED', 'OPENED', 'APPLIED', 'ARCHIVED')),
    is_pinned BOOLEAN NOT NULL DEFAULT FALSE,
    is_overdue BOOLEAN NOT NULL DEFAULT FALSE,
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    search_vector tsvector GENERATED ALWAYS AS (
        to_tsvector(
            'english',
            coalesce(raw_content, '') || ' ' ||
            coalesce(metadata->>'title', '') || ' ' ||
            coalesce(metadata->>'domain', '') || ' ' ||
            coalesce(metadata->>'description', '')
        )
    ) STORED,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    opened_at TIMESTAMP WITH TIME ZONE
);

CREATE INDEX idx_clips_user_status_created ON clip_items (user_id, status, created_at DESC);
CREATE INDEX idx_clips_watchdog ON clip_items (status, is_overdue, created_at) WHERE content_type = 'URL';
CREATE INDEX idx_clips_metadata_gin ON clip_items USING GIN (metadata);
CREATE INDEX idx_clips_search_gin ON clip_items USING GIN (search_vector);

CREATE TABLE clip_attachments (
    clip_uuid UUID PRIMARY KEY REFERENCES clip_items(clip_uuid) ON DELETE CASCADE,
    user_id BIGINT NOT NULL,
    mime_type VARCHAR(100) NOT NULL,
    size_bytes INTEGER NOT NULL CHECK (size_bytes > 0 AND size_bytes <= 2097152),
    data BYTEA NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
```

---

## 4. Event, Redis & WebSocket Contracts

### 4.1 Redis Keyspace (`Redis 7`)

| Key / Channel | Value | TTL | Purpose |
| :--- | :--- | :--- | :--- |
| `online:device:{deviceUuid}` | `"1"` | `30s` | Live STOMP presence refreshed by `/app/device.heartbeat` |
| `revoked:device:{deviceUuid}` | `"1"` | `30d` (or token max lifetime) | Written on `DELETE /api/v1/devices/{deviceUuid}`; checked in JWT filters on `:8081` & `:8082` |
| `pair:{6DigitCode}` | `{userId}` | `300s` | Single-use pairing code consumed via `GETDEL` |
| `pair:fail:{ip}` | counter | `60s` | Brute-force guard (max 5 failed attempts / min) |
| `dedup:{userId}:{sha256}` | `"1"` | `5s` | Atomic `SETNX` burst deduplication |
| `offline:queue:{deviceUuid}` | List of JSON | `604800s` (7d) | Capped to latest `100` items via `LTRIM -100 -1`; drained on STOMP connect |
| `user:clips:{userId}` | Pub/Sub JSON | N/A | Live bridge between `:8081` & `:8082` |

### 4.2 Kafka Topic & Payloads (`clip.events`)
* **Topic:** `clip.events` (`partitions = 1`, `replicationFactor = 1`, message key = `String.valueOf(userId)`).
* **`ClipCreatedEvent` DTO:**
```json
{
  "clipUuid": "c8f9a12b-44e1-4b9a-9c12-88a1b2c3d4e5",
  "userId": 42,
  "sourceDeviceUuid": "dev-android-01",
  "targetDeviceUuid": null,
  "contentType": "URL",
  "rawContent": "https://www.linkedin.com/jobs/view/4123456789",
  "contentHash": "9f86d081...",
  "metadata": {
    "imageUrl": null,
    "mimeType": null,
    "sizeBytes": null
  },
  "createdAt": "2026-12-16T13:05:00Z"
}
```
* **Consumer Resilience (`:8082`):** `DefaultErrorHandler` configured with `FixedBackOff(1000L, 2L)` (2 retries, 1s apart) before logging and skipping poison-pill records.

### 4.3 STOMP Destinations & `ClipUpdateEvent`
* **Endpoint:** `/ws-clip` (`Authorization: Bearer <token>` on STOMP `CONNECT`).
* **`WebSocketTransportRegistration`:** `messageSizeLimit = 256 KB`, `sendBufferSizeLimit = 512 KB`, `sendTimeLimit = 20s`.
* **Client Subscriptions:**
  * `/user/queue/clips`: receives `ClipPushMessage` (new clips & offline queue drains).
  * `/user/queue/updates`: receives `ClipUpdateEvent`:
    ```json
    {
      "eventType": "ENRICHED | STATUS_UPDATED | PIN_UPDATED | OVERDUE | DELETED",
      "clipUuid": "c8f9a12b-44e1-4b9a-9c12-88a1b2c3d4e5",
      "userId": 42,
      "status": "UNOPENED",
      "isPinned": false,
      "isOverdue": true,
      "metadata": { "title": "...", "domain": "...", "faviconUrl": "...", "tags": ["Job"] },
      "openedAt": null
    }
    ```

---

## 5. REST API Contracts & Vite Proxy Routing

### 5.1 `device-sync-service` (`:8081`)
* `POST /api/v1/auth/register` *(Public)* → `{ email, password, fullName }` → `201 { accessToken, user }`
* `POST /api/v1/auth/login` *(Public)* → `{ email, password }` → `200 { accessToken, user }`
* `POST /api/v1/devices/register-current` *(USER/DEVICE JWT)* → `{ deviceName, deviceType, deviceUuid }` → `200 { deviceToken, deviceUuid, userId }` (seamless 1-click PWA browser registration after login)
* `POST /api/v1/devices/pairing-code` *(JWT)* → `200 { pairingCode, expiresInSeconds: 300 }`
* `POST /api/v1/devices/pair` *(Public, IP rate-limited)* → `{ pairingCode, deviceName, deviceType, deviceUuid }` → `200 { deviceToken, deviceUuid, userId }`
* `GET /api/v1/devices` *(JWT)* → `200 List<DeviceResponse>` (Postgres rows + Redis `online` status)
* `PATCH /api/v1/devices/{deviceUuid}/preferences` *(JWT)* → `{ autoCopyEnabled, autoOpenUrls }` → `200 DeviceResponse`
* `DELETE /api/v1/devices/{deviceUuid}` *(JWT)* → `204` (deletes device + sets `revoked:device:{deviceUuid}` in Redis)
* `POST /api/v1/clips/push` *(JWT)* → `{ content, contentType?, targetDeviceUuid? }` (`≤ 100 KB`) → `202 { clipUuid, deduplicated }`
* `POST /api/v1/clips/upload` *(JWT)* → `multipart/form-data` (`file ≤ 2 MB`, `targetDeviceUuid?`) → `202 { clipUuid, imageUrl }`

### 5.2 `clip-vault-service` (`:8082`)
* `GET /api/v1/clips` *(JWT)* → `?status=&type=&isOverdue=&isPinned=&q=&page=0&size=20` → `200 Page<ClipResponse>`
* `GET /api/v1/clips/{clipUuid}/image` *(JWT)* → `200 image/*` bytes (`userId` ownership checked)
* `PATCH /api/v1/clips/{clipUuid}/status` *(JWT)* → `{ status }` → `200 ClipResponse` + Redis Pub/Sub `STATUS_UPDATED`
* `PATCH /api/v1/clips/{clipUuid}/pin` *(JWT)* → `{ pinned }` → `200 ClipResponse` + Redis Pub/Sub `PIN_UPDATED`
* `DELETE /api/v1/clips/{clipUuid}` *(JWT)* → `204` + Redis Pub/Sub `DELETED`
* `POST /internal/clips/media` *(Internal `X-Internal-Secret`)* → stores `IMAGE` `clip_items` + `clip_attachments` atomically.

### 5.3 Vite Dev Proxy (`clipbridge-web/vite.config.ts`)
* `/api/v1/auth`, `/api/v1/devices`, `/api/v1/clips/push`, `/api/v1/clips/upload` → `http://localhost:8081`
* `/api/v1/clips` → `http://localhost:8082`
* `/ws-clip` (`ws: true`) → `ws://localhost:8081`

---

## 6. Security & Component Internals

### 6.1 Shared Stateless JWT Model
* Signed with HMAC-SHA256 (`CLIPBRIDGE_JWT_SECRET`, min 256-bit key from env).
* Claims: `sub` (email), `userId` (`Long`), `deviceUuid` (`String`, nullable for pure `USER` tokens), `deviceType`, `tokenType` (`USER` | `DEVICE`).
* `JwtAuthenticationFilter` (in both `:8081` and `:8082`) validates signature/expiry AND checks Redis `revoked:device:{deviceUuid}` whenever `deviceUuid != null`.

### 6.2 Content Classification & SSRF Guard (`clip-vault-service`)
* **Classifier (`ClipClassifier`):**
  1. `IMAGE` if uploaded via `/upload`
  2. `URL` if valid `http`/`https` URI (`URI.create` + host present)
  3. `COMMAND` if matches common CLI prefixes (`docker `, `git `, `kubectl `, `mvn `, `npm `, `curl `, `sudo `, etc.) or pipe/flag patterns
  4. `CODE` if multi-line with braces/semicolons/indentation or language keywords (`public class`, `def `, `const `, `SELECT `, etc.)
  5. `TEXT` fallback
  * Auto-tags `Job` for `linkedin.com/jobs`, `indeed.com`, `naukri.com`, `greenhouse.io`, `lever.co`, `wellfound.com`.
* **SSRF Guard (`SsrfValidator`):** Resolves hostname via `InetAddress.getAllByName(host)` before Jsoup connects; rejects `isLoopbackAddress()`, `isSiteLocalAddress()`, `isLinkLocalAddress()`, `isAnyLocalAddress()`, `isMulticastAddress()`, and non-`http`/`https` schemes. Jsoup timeout ≤ `5000ms`, `followRedirects(false)` (or re-validates redirect target).

### 6.3 `clipbridge-desktop-agent` (Java 21 Standalone)
* Pure JDK + `jackson-databind` + minimal STOMP 1.2 client over `java.net.http.WebSocket` (lightweight ~50 MB RSS, no Spring Boot).
* **Modules:**
  * `CredentialsStore`: loads/saves `~/.clipbridge/credentials.json` (`serverUrl`, `deviceUuid`, `deviceToken`, `userId`, `autoCopyEnabled`, `autoOpenUrls`).
  * `ClipboardWatcher`: `ScheduledExecutorService` every `350ms`; checks `isDataFlavorAvailable(stringFlavor)` / `imageFlavor`, ignores `IllegalStateException`, hashes via SHA-256, compares against `lastRemoteHash` + `paused` flag, enforces `≤ 100 KB` text / `≤ 2 MB` PNG before calling `ClipApiClient` (`HttpClient`).
  * `StompWebSocketClient`: connects `/ws-clip` with reconnect backoff, sends `/app/device.heartbeat` every `15s`, subscribes `/user/queue/clips` & `/user/queue/updates`.
  * `TrayManager`: `SystemTray` icon + menu (`Connected/Paused`, `Pair Device`, `Open Web Dashboard`, `Exit`) + `displayMessage()` for overdue 24h alerts.

### 6.4 `clipbridge-web` (React 19 + TS + Tailwind PWA)
* **IndexedDB Auth Store (`idbAuth.ts`):** Persists `{ accessToken, deviceToken, deviceUuid, user }` in IndexedDB `clipbridge-db` (`auth` object store) so **both** React components and `public/sw.js` read the token seamlessly.
* **Service Worker (`public/sw.js`):** Handles `fetch` for `POST /share-target` (`manifest.json` `share_target`), reads `deviceToken` from IndexedDB, calls `/api/v1/clips/upload` (if `files` present) or `/api/v1/clips/push` (combining `title`/`text`/`url`), and responds with `Response.redirect('/', 303)` (falling back to caching pending share payload if offline/unauthenticated).
* **UI Views:**
  * Auth view (Login / Register) + auto-registers `WEB_PWA` device.
  * Main Dashboard: Action tabs (`Unopened`, `Overdue >24h`, `Code/Cmd`, `Applied`, `Archived`), real-time STOMP indicator, search bar, "Read Phone Clipboard" button, clip cards (title/favicon/tags/image preview, Copy, Open Link → `OPENED`, Mark Applied, Pin, Archive, Delete).
  * Devices & Pairing Modal: Generate 6-digit code, list paired devices with live green/gray online dots, toggle `autoCopyEnabled` / `autoOpenUrls`, Revoke button.

---

## 7. `docker-compose.yml` (8 GB Laptop Tuned)

```yaml
services:
  postgres:
    image: postgres:16-alpine
    container_name: clipbridge-postgres
    command: ["postgres", "-c", "shared_buffers=64MB", "-c", "max_connections=30"]
    environment:
      POSTGRES_DB: clipbridge_devices
      POSTGRES_USER: ${POSTGRES_USER:-clipbridge}
      POSTGRES_PASSWORD: ${POSTGRES_PASSWORD:-clipbridge_pass}
    ports:
      - "127.0.0.1:5432:5432"
    volumes:
      - postgres_data:/var/lib/postgresql/data
      - ./postgres-init:/docker-entrypoint-initdb.d:ro
    deploy:
      resources:
        limits:
          memory: 256M

  redis:
    image: redis:7-alpine
    container_name: clipbridge-redis
    command: ["redis-server", "--maxmemory", "96mb", "--maxmemory-policy", "allkeys-lru"]
    ports:
      - "127.0.0.1:6379:6379"
    deploy:
      resources:
        limits:
          memory: 128M

  kafka:
    image: apache/kafka:3.9.0
    container_name: clipbridge-kafka
    environment:
      CLUSTER_ID: "Mk3OEYBSD34-W1W34wXR7A"
      KAFKA_NODE_ID: 1
      KAFKA_PROCESS_ROLES: "broker,controller"
      KAFKA_CONTROLLER_QUORUM_VOTERS: "1@localhost:9093"
      KAFKA_LISTENERS: "PLAINTEXT://0.0.0.0:9092,CONTROLLER://0.0.0.0:9093"
      KAFKA_ADVERTISED_LISTENERS: "PLAINTEXT://localhost:9092"
      KAFKA_CONTROLLER_LISTENER_NAMES: "CONTROLLER"
      KAFKA_INTER_BROKER_LISTENER_NAME: "PLAINTEXT"
      KAFKA_LISTENER_SECURITY_PROTOCOL_MAP: "CONTROLLER:PLAINTEXT,PLAINTEXT:PLAINTEXT"
      KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR: 1
      KAFKA_TRANSACTION_STATE_LOG_REPLICATION_FACTOR: 1
      KAFKA_TRANSACTION_STATE_LOG_MIN_ISR: 1
      KAFKA_GROUP_INITIAL_REBALANCE_DELAY_MS: 0
      KAFKA_NUM_PARTITIONS: 1
      KAFKA_HEAP_OPTS: "-Xmx384M -Xms256M"
    ports:
      - "127.0.0.1:9092:9092"
    volumes:
      - kafka_data:/tmp/kraft-combined-logs
    deploy:
      resources:
        limits:
          memory: 512M

volumes:
  postgres_data:
  kafka_data:
```

---

## 8. Verification Strategy
* **Infra:** `docker compose config` validates syntax; `docker compose up -d` starts all 3 containers cleanly within ~900 MB total.
* **Backend (`:8081` & `:8082`):** JUnit 5 + Mockito unit tests covering JWT revocation filter, pairing rate-limiting, deduplication, `ClipClassifier`, `SsrfValidator`, and watchdog marking; `mvn test` must pass per service.
* **Desktop Agent:** JUnit 5 tests for SHA-256 anti-loop hash tracking, STOMP frame encode/decode, and size guard; `mvn test` passes.
* **Web PWA:** `npm run build` (`tsc` + `vite build`) passes with zero TypeScript errors and valid PWA `manifest.json` + `sw.js`.
