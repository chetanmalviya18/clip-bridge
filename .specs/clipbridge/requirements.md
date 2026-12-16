# ClipBridge — Software Requirements Specification (`requirements.md`)

**Status:** Draft — Pending User Approval (SDD Stage 1 of 3)  
**Target Workspace:** `d:\My-Projects\Java Full STack\ClipBridge`  
**Version:** 2.0 (Lean V1 Blueprint)  

---

## 1. Overview & Problem Statement

**ClipBridge** is an event-driven, multi-user, real-time cross-device actionable clipboard and link-dispatch platform.

### Problem
Moving job links, terminal commands, code snippets, or screenshots between mobile and desktop devices typically relies on messaging apps ("Message Yourself" on WhatsApp/Telegram), which:
* Clutter chat history and strip metadata/context.
* Require manual copy-pasting on both ends.
* Lack actionable lifecycle tracking, causing saved job links to be forgotten.

### Solution
ClipBridge automatically captures desktop clipboard changes (via a lightweight Java 21 system-tray daemon) and one-tap Android shares (via an installable React PWA implementing the Web Share Target API), delivering clips in real time across paired devices via WebSockets (`STOMP`), enriching URLs asynchronously via Kafka, tracking clip lifecycle (`UNOPENED`, `OPENED`, `APPLIED`, `ARCHIVED`), and flagging forgotten `UNOPENED` links after 24 hours.

---

## 2. Confirmed Technology Stack & Hardware Constraints

| Layer | Technology Choice |
| :--- | :--- |
| **Language & Runtime** | **Java 21 (LTS)** with Virtual Threads enabled (`spring.threads.virtual.enabled=true`) |
| **Backend Framework** | **Spring Boot `3.5.x`** (Zero Jackson 3 friction with JJWT, Spring Kafka, and Flyway) |
| **API Docs / OpenAPI** | **`springdoc-openapi-starter-webmvc-ui` `2.10.1`** (`/swagger-ui/index.html` on both services) |
| **Microservices** | `device-sync-service` (`:8081`) & `clip-vault-service` (`:8082`) |
| **Relational & Document Store** | **PostgreSQL 16** (single container, two isolated DBs/schemas via Flyway: `clipbridge_devices` & `clipbridge_vault` using `JSONB` + GIN/full-text indexes + `BYTEA` `clip_attachments` for `≤ 2 MB` screenshots) |
| **In-Memory / PubSub** | **Redis 7** (presence, 6-digit pairing codes, revoked-device cache, 5s dedup, Pub/Sub `user:clips:{userId}`, bounded 7d offline queues) |
| **Event Streaming** | **Apache Kafka `3.9.0`** (single-node **KRaft mode** — no Zookeeper, topic `clip.events`) |
| **Security** | Spring Security + BCrypt password hashing + Stateless JWT (`user` access tokens & `device-scoped` JWTs) |
| **Web Client (PWA)** | **React 19 + TypeScript + Tailwind CSS + Vite** (`clipbridge-web`, `:5173`) with `IndexedDB` token store & Service Worker `share_target` |
| **Mobile HTTPS Access** | **Cloudflare Tunnel / ngrok** `https://` pointing to Vite `:5173` (proxying `/api` & `/ws-clip` to `:8081` / `:8082`) |
| **Desktop OS Agent** | Standalone **Java 21 SystemTray daemon** (`clipbridge-desktop-agent`) |
| **Target Hardware** | **8 GB RAM** Windows (WSL2 + Docker Desktop), Intel Core i5 7th Gen, 256 GB SSD |

---

## 3. Functional Requirements

### FR-1: Email/Password Authentication & Multi-User Isolation
* **FR-1.1 (User Registration & Login):** `device-sync-service` (`:8081`) shall expose `POST /api/v1/auth/register` and `POST /api/v1/auth/login` backed by PostgreSQL (`clipbridge_devices.users`). Emails shall be normalized to lowercase (`UNIQUE`), passwords hashed with BCrypt, and responses shall return `{ accessToken, user }`.
* **FR-1.2 (Stateless JWT Validation Across Services):** Both `device-sync-service` (`:8081`) and `clip-vault-service` (`:8082`) shall validate stateless JWTs signed with a shared secret key.
* **FR-1.3 (Strict Multi-Tenant Isolation):** Separate users (e.g., User A and User B) shall have strictly isolated devices, clips, attachments, Redis dedup keys, and STOMP queues. All protected endpoints shall extract `userId` exclusively from the verified JWT—never from client-supplied fields.

**Acceptance Criteria:**
1. Registering two users creates two isolated accounts; User B cannot view, search, open, update, download, or delete User A's clips, screenshots, or devices (`403`/`404`).
2. Submitting an invalid password returns `401 Unauthorized`.

---

### FR-2: Ephemeral 6-Digit Device Pairing & Device Management
* **FR-2.1 (Pairing Code Generation):** An authenticated user (from Web Dashboard or an already-paired device) shall generate a single-use 6-digit pairing code via `POST /api/v1/devices/pairing-code`, stored in Redis as `pair:{6DigitCode} -> {userId}` with a `300s` TTL.
* **FR-2.2 (Device Pairing):** A new device (Desktop Java Agent or Mobile PWA) shall pair via `POST /api/v1/devices/pair` with `{ pairingCode, deviceName, deviceType, deviceUuid }`. Upon valid lookup, `device-sync-service` shall atomically consume/delete `pair:{6DigitCode}`, upsert/insert the device in `registered_devices`, and return `{ deviceToken, deviceUuid, userId }` (long-lived device-scoped JWT containing `userId`, `deviceUuid`, `deviceType`).
* **FR-2.3 (Brute-Force Protection):** Failed pairing attempts shall be rate-limited per IP in Redis (`pair:fail:{ip}`, max 5 attempts per 60 seconds, returning `429 Too Many Requests`).
* **FR-2.4 (Device List, Preferences & Revocation):**
  * `GET /api/v1/devices` returns the user's `registered_devices` merged with live Redis online presence (`online:device:{deviceUuid}`).
  * `PATCH /api/v1/devices/{deviceUuid}/preferences` updates `autoCopyEnabled` and `autoOpenUrls`.
  * `DELETE /api/v1/devices/{deviceUuid}` deletes the device row and writes `revoked:device:{deviceUuid} -> "1"` to Redis. JWT filters in **both** `:8081` and `:8082` shall reject requests presenting a revoked `deviceUuid` (`401 Unauthorized`).

**Acceptance Criteria:**
1. A 6-digit pairing code works once, fails immediately on reuse, and expires after 300 seconds.
2. Calling `:8082` (`clip-vault-service`) with a revoked device's JWT immediately returns `401 Unauthorized`.

---

### FR-3: Real-Time Clip Ingestion, Deduplication & STOMP Delivery
* **FR-3.1 (REST Text / URL / Code / Command Ingestion):** `device-sync-service` (`:8081`) shall accept clip pushes via REST `POST /api/v1/clips/push` (`{ content, contentType?, targetDeviceUuid? }`, max `100 KB` text) rather than over STOMP client-send frames, deriving `userId` and `sourceDeviceUuid` from the JWT.
* **FR-3.2 (5-Second Burst Deduplication):** Before broadcasting or publishing to Kafka, `:8081` shall compute SHA-256 of the normalized payload and run atomic Redis `SETNX dedup:{userId}:{sha256} "1" EX 5`. Duplicate submissions within 5 seconds for the same user shall be suppressed cleanly (`200`/`202` no-op).
* **FR-3.3 (STOMP Real-Time Fan-Out):** `:8081` shall publish clips to Redis Pub/Sub (`user:clips:{userId}`) and deliver payloads over STOMP `/ws-clip` (`Authorization: Bearer <token>` in `CONNECT` header):
  * `/user/queue/clips` for incoming live clips & offline catch-up drains (skipping `sourceDeviceUuid` unless targeted).
  * `/user/queue/updates` for async Jsoup enrichment, lifecycle status updates, 24h overdue alerts, and deletions.
  * Transport limits configured to `setMessageSizeLimit(256 * 1024)` and `setSendBufferSizeLimit(512 * 1024)` to prevent Spring's default 64 KB frame disconnect on large code snippets.
* **FR-3.4 (Live Presence Heartbeat):** Sending `/app/device.heartbeat` over STOMP shall refresh `online:device:{deviceUuid} -> "1"` (`TTL 30s`) in Redis. PostgreSQL `last_seen_at` shall update only on STOMP connect/disconnect.

**Acceptance Criteria:**
1. Submitting the same text twice within 5 seconds produces only one persisted clip and one broadcast.
2. Pushing a 90 KB code snippet succeeds via REST and delivers cleanly over STOMP `/user/queue/clips` without dropping the WebSocket.

---

### FR-4: Offline Device Catch-Up Queue
* **FR-4.1 (Offline Queueing):** For each target device of `userId` where `online:device:{deviceUuid}` is absent in Redis, `:8081` shall append the serialized clip JSON to `offline:queue:{deviceUuid}` (Redis List), capped (`LTRIM`) to the latest `100` items with a `604800s` (7-day) TTL.
* **FR-4.2 (Drain on Reconnect):** When a device establishes an authenticated STOMP session, `:8081` shall drain all queued items from `offline:queue:{deviceUuid}` in FIFO order over `/user/queue/clips` and clear the key.

**Acceptance Criteria:**
1. Clips sent while the Desktop Agent is offline are queued and delivered automatically upon reconnect.

---

### FR-5: Small Screenshot Handling (`≤ 2 MB` in PostgreSQL)
* **FR-5.1 (Multipart Screenshot Upload):** `device-sync-service` (`:8081`) shall expose `POST /api/v1/clips/upload` (`multipart/form-data`: `file`, `targetDeviceUuid?`) accepting `PNG`, `WebP`, and `JPEG` images up to **2 MB** (`2,097,152` bytes), rejecting oversized or disallowed MIME types with `400`/`413`.
* **FR-5.2 (Zero Binary Blobs in Kafka/Redis):** `:8081` shall check SHA-256 dedup in Redis, store the binary `BYTEA` in `clip-vault-service` (`:8082`, `clipbridge_vault.clip_attachments` linked to `clip_items` via `ON DELETE CASCADE`) over internal REST (`RestClient` on Virtual Threads), and then publish only lightweight clip metadata (`clipUuid`, `imageUrl: /api/v1/clips/{clipUuid}/image`, dimensions/mimeType) to STOMP & Kafka `clip.events`.
* **FR-5.3 (Authenticated Image Retrieval):** `clip-vault-service` (`:8082`) shall expose `GET /api/v1/clips/{clipUuid}/image` (JWT protected), verifying `attachment.userId == jwt.userId` before returning the image bytes with `Content-Type` and cache headers.

**Acceptance Criteria:**
1. Uploading a 1.5 MB screenshot stores the binary in `clip_attachments`, broadcasts the clip card in real time without placing binary data on Kafka, and renders in the PWA only for the owning user.
2. Uploading a > 2 MB file fails validation cleanly.

---

### FR-6: Async Vault Persistence, Classification & URL Enrichment (`clip-vault-service`)
* **FR-6.1 (Kafka KRaft Topic & Resilient Consumer):** Declare `NewTopic("clip.events", 1, (short) 1)` as a Spring `@Bean`. `clip-vault-service` (`:8082`) shall consume `clip.events` with a `DefaultErrorHandler` (2 short retries, then log & skip/DLQ) and idempotently persist into `clipbridge_vault.clip_items` (enforced by `UNIQUE (clip_uuid)`).
* **FR-6.2 (Polymorphic `JSONB` Metadata & Classification):** `clip_items` shall store `content_type` (`URL`, `COMMAND`, `CODE`, `IMAGE`, `TEXT`), `status` (`UNOPENED`, `OPENED`, `APPLIED`, `ARCHIVED`), `is_pinned`, `is_overdue`, and polymorphic `metadata JSONB` (e.g., `title`, `description`, `domain`, `faviconUrl`, `tags` for `URL`; `language`, `lineCount` for `CODE`/`COMMAND`; `mimeType`, `sizeBytes`, `imageUrl` for `IMAGE`).
* **FR-6.3 (Async SSRF-Safe Jsoup Enrichment):** For `URL` clips, `:8082` shall asynchronously (on Virtual Threads) fetch `<title>`, OpenGraph `og:description`, `domain`, and `faviconUrl` via Jsoup (≤ 5s timeout, blocking non-HTTP(S) schemes and loopback/private/link-local IPs), update `clip_items.metadata`, and publish a `ClipEnrichedEvent` to Redis Pub/Sub (`user:clips:{userId}`) so `:8081` pushes a live refresh to `/user/queue/updates`.

**Acceptance Criteria:**
1. A shared LinkedIn/Indeed job URL appears immediately on connected clients and updates in place with its extracted title/icon once Jsoup finishes.
2. Submitting `http://127.0.0.1:8081` or `http://169.254.169.254` skips Jsoup enrichment safely without leaking internal responses.

---

### FR-7: Lifecycle Tracking, Postgres Hybrid Search & 24-Hour Watchdog
* **FR-7.1 (Lifecycle Mutations):** `clip-vault-service` (`:8082`) shall expose:
  * `PATCH /api/v1/clips/{clipUuid}/status` (`UNOPENED`, `OPENED` with `openedAt`, `APPLIED`, `ARCHIVED`)
  * `PATCH /api/v1/clips/{clipUuid}/pin` (toggle `isPinned`)
  * `DELETE /api/v1/clips/{clipUuid}` (deletes `clip_items` + cascades to `clip_attachments`)
  Each mutation shall verify `userId == jwt.userId` and publish a live event to Redis Pub/Sub (`user:clips:{userId}`) for real-time sync on `/user/queue/updates`.
* **FR-7.2 (Hybrid Search & Filtering):** `GET /api/v1/clips` (`?status=&type=&isOverdue=&isPinned=&q=&page=0&size=20`) shall filter by `userId` and support PostgreSQL full-text search (`tsvector` + GIN) combined with escaped case-insensitive partial matching (`ILIKE`) across `raw_content` and `metadata->>'title'` / `metadata->>'domain'` so partial queries like `"jav"` match `"Java"`.
* **FR-7.3 (24-Hour Forgotten-Link Watchdog):** A `@Scheduled` hourly job in `:8082` shall mark `UNOPENED` `URL` clips where `is_overdue = false` and `created_at <= NOW() - INTERVAL '24 hours'` as `is_overdue = true`, and publish `ClipOverdueEvent` to Redis Pub/Sub (`user:clips:{userId}`) once (never repeating on subsequent hourly ticks).

**Acceptance Criteria:**
1. Searching `q=jav` returns clips containing `"Java Spring Boot"`.
2. An `UNOPENED` job link older than 24 hours flips to `isOverdue: true` once and triggers a live desktop/PWA alert.

---

### FR-8: Client Applications (`clipbridge-web` & `clipbridge-desktop-agent`)
* **FR-8.1 (`clipbridge-desktop-agent` — Java 21 SystemTray Daemon):**
  * Runs with `java.awt.SystemTray` menu (`Status`, `Pause/Resume Sync`, `Pair New Device`, `Open Dashboard`, `Exit`).
  * Polls `Toolkit.getDefaultToolkit().getSystemClipboard()` every `350ms`: explicitly checks `isDataFlavorAvailable(DataFlavor.stringFlavor)` and `isDataFlavorAvailable(DataFlavor.imageFlavor)` before calling `getData()`, silently ignoring unsupported flavors (e.g., file copies) and locked-clipboard `IllegalStateException` ticks.
  * Enforces `≤ 100 KB` text / `≤ 2 MB` PNG size guard before uploading (shows tray warning if exceeded).
  * Computes SHA-256 and skips upload if `hash.equals(lastRemoteHash)` or Sync is Paused.
  * On incoming STOMP clip (when not Paused): if `auto_copy_enabled` is true, records `lastRemoteHash` **before** calling `setContents(...)`; if `contentType == URL` and `auto_open_urls` is true, opens the URL via `Desktop.getDesktop().browse(URI)`. Shows tray notifications for `ClipOverdueEvent` reminders.
  * Stores credentials locally in `~/.clipbridge/credentials.json`.
* **FR-8.2 (`clipbridge-web` — React 19 TypeScript Tailwind PWA):**
  * Installable PWA with `manifest.json` `share_target` (`POST /share-target`, `multipart/form-data`) intercepted by a Service Worker.
  * Stores `deviceToken` / `accessToken` in **IndexedDB** (accessible to both React and the Service Worker) so background/cold-start Android Share Target uploads authenticate cleanly.
  * Provides Login/Register screen, Paired Devices & 6-digit Pairing Code modal (`autoCopyEnabled` & `autoOpenUrls` toggles, revoke button), live STOMP clip feed with action filters (`Unopened`, `Overdue >24h`, `Code/Text`, `Applied`, `Archived`), one-click Copy, Open Link (auto-marking `OPENED`), status actions, Pin, Delete, Screenshot viewer, and "Read Phone Clipboard" button.
  * Configured with Vite proxy (`/api/sync` or `/api/v1/auth|devices|clips/push|clips/upload` → `:8081`, `/api/v1/clips` → `:8082`, `/ws-clip` → `:8081`) so exposing `:5173` via **Cloudflare Tunnel / ngrok** provides full HTTPS PWA + Web Share Target support on Android.

---

## 4. Non-Functional Requirements

### NFR-1: 8 GB RAM / Windows WSL2 Resource Budget
* `docker-compose.yml` shall run **3 containers** (`postgres:16-alpine`, `redis:7-alpine`, `apache/kafka:3.9.0` KRaft) bound to `127.0.0.1` with strict memory limits:
  * **PostgreSQL 16:** `256M` (`shared_buffers=64MB`, `max_connections=30`)
  * **Redis 7:** `128M` (`--maxmemory 96mb --maxmemory-policy allkeys-lru`)
  * **Kafka 3.9 KRaft:** `512M` (`KAFKA_HEAP_OPTS="-Xmx384M -Xms256M"`, `CLUSTER_ID`, `1` partition default)
* Both Spring Boot services run natively during local dev with `-Xmx256m` and Virtual Threads enabled; `.wslconfig` (`memory=3072MB`) shall be documented for Windows hosts.

### NFR-2: Security & API Documentation
* Zero hardcoded credentials; JWT secrets and DB passwords read from environment variables (`.env` / defaults clearly marked for local dev only).
* Both `:8081` and `:8082` expose Swagger UI (`/swagger-ui/index.html`) via `springdoc-openapi-starter-webmvc-ui:2.10.1` and `/actuator/health`.

---

## 5. Out of Scope (Deferred to V2)
* MinIO / S3 large binary uploads (> 2 MB files).
* MongoDB (replaced by PostgreSQL `JSONB`).
* Chrome Manifest V3 extension (`auto_open_urls` handled by `clipbridge-desktop-agent`).
* Passwordless workspace recovery keys (replaced by standard email/password auth).
