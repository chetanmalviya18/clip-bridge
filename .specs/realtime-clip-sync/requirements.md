# Feature Spec: Real-Time Clipboard Sync & Offline Queue (`requirements.md`)

**Status:** Draft — Pending User Approval (SDD Stage 1 of 3)  
**Feature Directory:** `.specs/realtime-clip-sync/`  
**Parent Spec:** [requirements.md](file:///d:/My-Projects/Java%20Full%20STack/ClipBridge/.specs/clipbridge/requirements.md)  

---

## 1. Goal & Scope

Implement **real-time cross-device clipboard synchronization, burst deduplication, offline catch-up queueing, `≤ 2 MB` screenshot ingestion, and Android Web Share Target delivery** across `device-sync-service` (`:8081`), `clip-vault-service` (`:8082` media persistence/serving), and `clipbridge-web` (`:5173`).

Out of scope for this feature (covered in subsequent feature specs):
* Internal `/internal/clips/events` vault persistence, Jsoup URL metadata enrichment, hybrid Postgres `tsvector` search, lifecycle transitions (`OPENED`/`APPLIED`/`ARCHIVED`), and 24-hour overdue watchdog (`.specs/clip-vault/`)
* `clipbridge-desktop-agent` Windows/macOS SystemTray & 350ms clipboard watcher (`.specs/desktop-agent/`)

---

## 2. Functional Requirements

### FR-1: STOMP WebSocket Gateway & Live Presence (`device-sync-service :8081`)
* **FR-1.1 (Authenticated STOMP `/ws-clip`):** Expose STOMP endpoint `/ws-clip` requiring a valid Bearer JWT (`Authorization: Bearer <token>`) on STOMP `CONNECT`. Reject missing, invalid, expired, or Redis-revoked (`revoked:device:{deviceUuid}`) tokens during handshake/connect.
* **FR-1.2 (Large Snippet Frame Support):** Configure `WebSocketTransportRegistration` with `messageSizeLimit = 256 KB` and `sendBufferSizeLimit = 512 KB` so large code snippets (≤ 100 KB) deliver cleanly over STOMP without dropping the session.
* **FR-1.3 (Presence & Heartbeat):**
  * Upon STOMP connect and every `/app/device.heartbeat` frame, set/refresh `online:device:{deviceUuid} -> "1"` in Redis with a `30s` TTL.
  * Update `registered_devices.last_seen_at` in PostgreSQL on STOMP connect and disconnect only (not on every 15s/30s heartbeat).
  * Remove `online:device:{deviceUuid}` upon clean STOMP disconnect.
* **FR-1.4 (User-Scoped Destinations):** Route real-time clip deliveries to `/user/queue/clips` and live vault updates to `/user/queue/updates`, strictly scoped to `jwt.userId` / `deviceUuid`.

**Acceptance Criteria:**
1. Connecting to `/ws-clip` without a valid non-revoked JWT is rejected.
2. Sending `/app/device.heartbeat` refreshes `online:device:{deviceUuid}` (`30s` TTL), causing `GET /api/v1/devices` to show `online: true`.

---

### FR-2: Offline Catch-Up Queue & Redis Pub/Sub Bridge (`device-sync-service :8081`)
* **FR-2.1 (Offline Device Queueing):** When broadcasting a clip for `userId`, for every registered device of `userId` (excluding `sourceDeviceUuid`, or targeting only `targetDeviceUuid` if specified) where `online:device:{deviceUuid}` is absent in Redis:
  * Push the serialized `ClipPushMessage` JSON to `offline:queue:{deviceUuid}` (Redis List).
  * Trim the list (`LTRIM -100 -1`) to retain at most the latest `100` items and set a `604800s` (7-day) TTL.
* **FR-2.2 (FIFO Drain on Reconnect):** When a device subscribes to `/user/queue/clips` (or completes STOMP connection), drain all queued items from `offline:queue:{deviceUuid}` in FIFO order to that device and remove the key.
* **FR-2.3 (Redis Pub/Sub Live Bridge):** Subscribe to Redis Pub/Sub pattern `user:clips:*` (`RedisMessageListenerContainer`) and forward received `ClipUpdateEvent` payloads to all connected STOMP sessions for that `userId` on `/user/queue/updates`.

**Acceptance Criteria:**
1. Pushing a clip while Device B is offline queues the clip in `offline:queue:{deviceB}`; when Device B connects to `/ws-clip` and subscribes to `/user/queue/clips`, it receives the queued clip automatically.
2. Queue length never exceeds `100` items per offline device.

---

### FR-3: Text/URL/Code Ingestion, 5s Deduplication & Async Vault Event Delivery (`device-sync-service :8081`)
* **FR-3.1 (REST Clip Push):** `POST /api/v1/clips/push` (authenticated JWT) accepts `{ content, contentType?, targetDeviceUuid? }`:
  * Validates non-blank `content` with UTF-8 byte length `≤ 102,400` bytes (`100 KB`, returning `400`/`413` if exceeded).
  * Derives `userId` and `sourceDeviceUuid` strictly from the validated JWT (if `USER` token without `deviceUuid`, defaults `sourceDeviceUuid` to `"web-session"` or requires `deviceUuid`).
  * Validates `targetDeviceUuid` (if provided) belongs to `jwt.userId` (`403`/`404` otherwise).
* **FR-3.2 (5-Second Burst Deduplication):** Computes SHA-256 hex digest of normalized content and executes atomic Redis `SETNX dedup:{userId}:{sha256} "1" EX 5`. If the key already existed, returns `202 Accepted` with `{ clipUuid: null, deduplicated: true }` without broadcasting or calling the vault.
* **FR-3.3 (Broadcast & Async Vault Event POST):**
  * Delivers `ClipPushMessage` over STOMP `/user/queue/clips` to online target devices (skipping `sourceDeviceUuid` unless explicitly targeted) and queues for offline devices.
  * Posts `ClipCreatedEvent` asynchronously on a Virtual Thread to `clip-vault-service` `POST /internal/clips/events` with `X-Internal-Secret`, retrying up to 2 times with a 1-second pause and logging only `clipUuid` and endpoint at `ERROR` on failure.

**Acceptance Criteria:**
1. Pushing identical content twice within 5 seconds for the same user produces `deduplicated: false` then `deduplicated: true` and dispatches only 1 vault event.
2. Pushing identical content simultaneously by User A and User B is **not** blocked across users.

---

### FR-4: Small Screenshot Upload (`≤ 2 MB` via Internal HTTP) (`:8081` & `:8082`)
* **FR-4.1 (Multipart Upload on `:8081`):** `POST /api/v1/clips/upload` (authenticated JWT, `multipart/form-data`: `file`, `targetDeviceUuid?`):
  * Validates `file` is non-empty, `size <= 2,097,152` bytes (`2 MB`), and MIME type is `image/png`, `image/jpeg`, or `image/webp` (`400` otherwise).
  * Performs 5s SHA-256 burst deduplication on file bytes (`dedup:{userId}:{sha256}`).
  * Calls `clip-vault-service` (`:8082`) internal endpoint `POST /internal/clips/media` (authenticated via `X-Internal-Secret`) to persist the `IMAGE` `clip_items` row + `clip_attachments` (`BYTEA`) atomically **before** broadcasting.
  * Broadcasts lightweight `ClipPushMessage` (`imageUrl: /api/v1/clips/{clipUuid}/image`, `mimeType`, `sizeBytes`) to STOMP/offline queue with no trailing `/internal/clips/events` call.
* **FR-4.2 (Internal Media Store & Authenticated Image Fetch on `:8082`):**
  * `POST /internal/clips/media` verifies `X-Internal-Secret` (`401`/`403` if invalid) and stores `clip_items` (`IMAGE`) + `clip_attachments` (`BYTEA`) in one ACID transaction.
  * `GET /api/v1/clips/{clipUuid}/image` (authenticated JWT) verifies `attachment.userId == jwt.userId` (`403`/`404` otherwise) and returns image bytes with `Content-Type` and `Cache-Control: private, max-age=3600`.

**Acceptance Criteria:**
1. Uploading a 500 KB PNG via `:8081` persists it in `clipbridge_vault`, delivers the image card over STOMP, and allows the owning user to fetch `GET /api/v1/clips/{clipUuid}/image`.
2. Another user requesting that `clipUuid` image receives `403`/`404`.

---

### FR-5: Web PWA Live Sync, Quick Send & Android Share Target (`clipbridge-web :5173`)
* **FR-5.1 (Live STOMP Client):** On authenticated session load, connect via `@stomp/stompjs` to `/ws-clip` with `Authorization: Bearer <deviceToken>`, send `/app/device.heartbeat` every `15s`, subscribe to `/user/queue/clips` & `/user/queue/updates`, and display connection status (`Live` / `Reconnecting`).
* **FR-5.2 (Quick Send & Live Feed):**
  * Provide a Quick Send bar (paste/type text, URL, code, or upload/paste a screenshot `≤ 2 MB`) + **"Read Clipboard"** button (`navigator.clipboard.readText()`).
  * Render received real-time clips immediately (newest first) with type badge, source device name, timestamp, 1-click **Copy** button, **Open Link** link (for URLs), and inline authenticated image preview (fetching via `Authorization: Bearer` blob URL for `IMAGE` clips).
* **FR-5.3 (Android Web Share Target Service Worker):**
  * Update `public/sw.js` to intercept `POST /share-target` (`multipart/form-data` from Android Share Sheet), read `deviceToken` from IndexedDB `clipbridge-db`:
    * If a `file` (`image/*`) is attached, upload to `/api/v1/clips/upload`.
    * Otherwise combine `title` / `text` / `url` and push to `/api/v1/clips/push`.
    * Redirect (`303 See Other`) back to `/` cleanly (with `?shared=ok` or `?shared=auth-required` status indicator).

---

## 3. Non-Functional Requirements
* **Memory:** No large in-memory byte buffers retained after upload; `offline:queue` bounded at `100` items; STOMP heartbeat interval `15s` vs `30s` Redis TTL.
* **Testing:** JUnit 5 + Mockito & MockMvc integration tests across `:8081` and `:8082`, plus `npm run build` (`tsc -b && vite build`) for `clipbridge-web`.
