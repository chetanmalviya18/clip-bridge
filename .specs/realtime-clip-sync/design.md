# Feature Spec: Real-Time Clipboard Sync & Offline Queue (`design.md`)

**Status:** Draft — Pending User Approval (SDD Stage 2 of 3)  
**Based On:** [requirements.md](file:///d:/My-Projects/Java%20Full%20STack/ClipBridge/.specs/realtime-clip-sync/requirements.md)  
**Branch:** `feat/realtime-clip-sync`  

---

## 1. Architecture & Routing Flow

```text
[clipbridge-web / Agent]
   │
   ├── POST /api/v1/clips/push (≤100KB JSON) ──► [device-sync-service :8081]
   │                                                 ├── Redis SETNX dedup:{userId}:{sha256} (5s)
   │                                                 ├── Online target devices ──► STOMP /user/queue/clips
   │                                                 ├── Offline target devices ─► Redis offline:queue:{uuid} (7d, cap 100)
   │                                                 └── Async Virtual Thread ───► POST :8082/internal/clips/events (2 retries @ 1s)
   │
   ├── POST /api/v1/clips/upload (≤2MB Image) ──► [device-sync-service :8081]
   │                                                 ├── RestClient + X-Internal-Secret ──► POST :8082/internal/clips/media
   │                                                 └── Broadcasts lightweight ClipPushMessage over STOMP / offline queue
   │
   └── WS/STOMP /ws-clip ───────────────────────► [device-sync-service :8081]
       ├── CONNECT: Authorization: Bearer <jwt> (checks Redis revoked:device)
       ├── SUBSCRIBE /user/queue/clips   ──► Drains offline:queue:{deviceUuid} FIFO
       ├── SEND /app/device.heartbeat    ──► Refreshes online:device:{deviceUuid} (30s TTL)
       └── Redis Pub/Sub (user:clips:*)  ──► Forwards updates to /user/queue/updates
```

---

## 2. STOMP Principal & WebSocket Design (`device-sync-service :8081`)

### 2.1 `StompDevicePrincipal` Routing
Spring's `SimpMessagingTemplate.convertAndSendToUser(user, dest, payload)` routes by `Principal.getName()`.  
To target individual online devices, skip `sourceDeviceUuid`, and drain `offline:queue:{deviceUuid}` exclusively to the reconnecting device:
* `StompDevicePrincipal(ClipBridgePrincipal delegate)` returns `delegate.deviceUuid()` as `getName()` (falling back to `"user:" + delegate.userId()` only if `deviceUuid == null`).
* `SecurityConfig` permits HTTP `/ws-clip/**` upgrade requests because browser `WebSocket` APIs cannot set custom `Authorization` headers on the upgrade request; authentication is strictly enforced in `StompAuthChannelInterceptor` on `StompCommand.CONNECT`.

### 2.2 `com.clipbridge.sync.ws` Package
* `WebSocketConfig` (`@EnableWebSocketMessageBroker`):
  * `registerStompEndpoints`: `/ws-clip` with `setAllowedOriginPatterns(allowedOrigins)` (supports raw WebSocket + optional SockJS).
  * `configureMessageBroker`: `enableSimpleBroker("/queue")`, `setApplicationDestinationPrefixes("/app")`, `setUserDestinationPrefix("/user")`.
  * `configureWebSocketTransport`: `setMessageSizeLimit(256 * 1024)`, `setSendBufferSizeLimit(512 * 1024)`, `setSendTimeLimit(20_000)`.
  * `configureClientInboundChannel`: registers `StompAuthChannelInterceptor`.
* `StompAuthChannelInterceptor` (`ChannelInterceptor`):
  * Intercepts `StompCommand.CONNECT`, extracts `Authorization: Bearer <token>`, validates via `JwtService.parseAndValidate`, rejects revoked devices via `DeviceRevocationStore.isRevoked`, requires non-blank `deviceUuid`, and attaches `StompDevicePrincipal`.
* `WebSocketSessionRegistry`:
  * Thread-safe map tracking `userId -> Set<deviceUuid>` and active `sessionCount` per `deviceUuid` (prevents premature offline state if two browser tabs share one `deviceUuid`).
* `WebSocketSessionEventListener`:
  * `SessionConnectedEvent`: marks `online:device:{deviceUuid} = "1"` (`TTL 30s`), updates `registered_devices.last_seen_at` in PostgreSQL, registers in `WebSocketSessionRegistry`.
  * `SessionSubscribeEvent`: when destination is `/user/queue/clips`, drains `offline:queue:{deviceUuid}` via `OfflineQueueService` and dispatches FIFO over `SimpMessagingTemplate`.
  * `SessionDisconnectEvent`: decrements `WebSocketSessionRegistry`; when count hits `0`, deletes `online:device:{deviceUuid}` and updates `registered_devices.last_seen_at`.
* `StompHeartbeatController`:
  * `@MessageMapping("/device.heartbeat")` refreshes `online:device:{deviceUuid}` (`TTL 30s`).

---

## 3. Clip Ingestion, Deduplication, Offline Queue & Async Vault Events (`device-sync-service :8081`)

### 3.1 `com.clipbridge.sync.clip`
* **DTOs (`clip/dto/`):**
  * `ClipContentType`: `URL`, `COMMAND`, `CODE`, `IMAGE`, `TEXT`
  * `PushClipRequest(@NotBlank String content, ClipContentType contentType, String targetDeviceUuid)`
  * `ClipPushResponse(UUID clipUuid, boolean deduplicated)`
  * `ClipUploadResponse(UUID clipUuid, boolean deduplicated, String imageUrl)`
  * `ClipPushMessage(UUID clipUuid, Long userId, String sourceDeviceUuid, String sourceDeviceName, String targetDeviceUuid, ClipContentType contentType, String rawContent, String contentHash, String status, Map<String, Object> metadata, Instant createdAt)`
  * `ClipCreatedEvent(UUID clipUuid, Long userId, String sourceDeviceUuid, String targetDeviceUuid, String contentType, String rawContent, String contentHash, Map<String, Object> metadata, Instant createdAt)`
* `OfflineQueueService`:
  * `enqueue(String deviceUuid, ClipPushMessage msg)`: `rightPush` JSON to `offline:queue:{deviceUuid}`, `trim(-100, -1)`, `expire(7 days)`.
  * `drain(String deviceUuid)`: pops/reads all items cleanly and deletes key.
* `RedisClipUpdateSubscriber` (`MessageListener`):
  * Configured via `RedisMessageListenerContainer` listening to `PatternTopic("user:clips:*")`.
  * Extracts `userId` from channel name (`user:clips:{userId}`), reads online `deviceUuid`s from `WebSocketSessionRegistry`, and pushes JSON update to each device's `/user/queue/updates`.
* `VaultEventClient`:
  * Spring `RestClient` client posting `ClipCreatedEvent` JSON with `X-Internal-Secret` to `${clipbridge.internal.vault-base-url}/internal/clips/events`.
* `ClipIngestService`:
  * Validates `content` UTF-8 size `<= 102_400` bytes (for `/push`), or validates image `<= 2_097_152` bytes & magic bytes/MIME (`image/png`, `image/jpeg`, `image/webp`) for `/upload`.
  * Computes SHA-256 hex digest (`MessageDigest`) and checks `SETNX dedup:{userId}:{sha256} "1" EX 5`.
  * Validates `targetDeviceUuid` ownership if non-null (`ForbiddenException`/`ResourceNotFoundException`).
  * For `/upload`, forwards multipart payload via Spring `RestClient` (`X-Internal-Secret`) to `${clipbridge.internal.vault-base-url}/internal/clips/media` **before** STOMP broadcast (with no trailing event call).
  * Fans out `ClipPushMessage` to all registered devices of `userId` (excluding `sourceDeviceUuid` unless explicitly targeted): online devices via `SimpMessagingTemplate.convertAndSendToUser(deviceUuid, "/queue/clips", msg)`, offline devices via `OfflineQueueService.enqueue`.
  * Dispatches `ClipCreatedEvent` asynchronously off the request thread (Virtual Thread) via `VaultEventClient.postEvent(event)`, retrying up to 2 times with a 1-second pause and logging only `clipUuid` and endpoint at `ERROR` if all attempts fail.
* `ClipController`:
  * `POST /api/v1/clips/push` (`202 Accepted`)
  * `POST /api/v1/clips/upload` (`202 Accepted`, `multipart/form-data`)

---

## 4. Internal Media Persistence & Image Serving (`clip-vault-service :8082`)

### 4.1 `com.clipbridge.vault.security.InternalSecretFilter`
* Intercepts `/internal/**` requests and verifies `X-Internal-Secret` against `clipbridge.internal.secret` using constant-time `MessageDigest.isEqual`. Rejects mismatches with `401 Unauthorized` JSON; grants `ROLE_INTERNAL` on match.
* Updated `SecurityConfig` permits `/internal/**` only with `hasRole("INTERNAL")`.

### 4.2 `com.clipbridge.vault.clip`
* Entities matching `V1__init_vault.sql`:
  * `ClipItem`: mapped to `clip_items` (`@JdbcTypeCode(SqlTypes.JSON)` for `Map<String, Object> metadata`; `search_vector` marked `insertable = false, updatable = false`).
  * `ClipAttachment`: mapped to `clip_attachments` (`clipUuid` PK, `userId`, `mimeType`, `sizeBytes`, `byte[] data`, `createdAt`).
* `ClipItemRepository` & `ClipAttachmentRepository`.
* `MediaStorageService`:
  * `saveMedia(...)`: `@Transactional` idempotently inserts `ClipItem` (`IMAGE`, `status = UNOPENED`, `metadata = { mimeType, sizeBytes, imageUrl }`) + `ClipAttachment` (`BYTEA`).
  * `getMediaForUser(UUID clipUuid, Long userId)`: fetches `ClipAttachment` (`404` if missing), checks `attachment.getUserId().equals(userId)` (`403` if mismatch).
* Controllers:
  * `InternalMediaController`: `POST /internal/clips/media` (`multipart/form-data` with `clipUuid`, `userId`, `sourceDeviceUuid`, `targetDeviceUuid`, `contentHash`, `file`).
  * `ClipMediaController`: `GET /api/v1/clips/{clipUuid}/image` (`@AuthenticationPrincipal ClipBridgePrincipal`).

---

## 5. Web PWA Live Sync & Share Target (`clipbridge-web :5173`)

* **Dependencies:** Add `@stomp/stompjs` to `clipbridge-web/package.json`.
* **`src/lib/stompClient.ts`:** Connects over `ws://` or `wss://` (`/ws-clip`) matching `window.location.protocol`, attaches `Authorization: Bearer ${deviceToken}`, sends `/app/device.heartbeat` every `15s`, subscribes `/user/queue/clips` & `/user/queue/updates`, reports live connection state (`connected` | `connecting` | `disconnected`).
* **`src/lib/apiClient.ts`:** Add `clipApi.pushClip(...)`, `clipApi.uploadScreenshot(...)`, and `clipApi.fetchImageBlobUrl(...)` (authenticated `fetch` returning object URL).
* **`src/components/QuickSendBar.tsx`:** Text/Code/URL composer, `Ctrl+V` screenshot paste, file upload (`≤ 2 MB`), and "Read Clipboard" button (`navigator.clipboard.readText()`).
* **`src/components/LiveClipFeed.tsx`:** Real-time list of received/sent clips during the session with type badge, source device name, timestamp, 1-click Copy, Open Link, and authenticated image preview (revoking blob URLs cleanly on unmount).
* **`public/sw.js`:** Handles `POST /share-target` (`multipart/form-data`), reads `session` from IndexedDB `clipbridge-db` (`auth` store), dispatches to `/api/v1/clips/upload` or `/api/v1/clips/push`, and redirects `303` to `/?shared=ok` (or `/?shared=auth` / `/?shared=error`).

---

## 6. Verification Strategy
* **`:8081`:** Unit + `@SpringBootTest` MockMvc tests for `ClipIngestService` (100 KB limit, 5s SHA-256 dedup, cross-user isolation, offline queue `LTRIM 100` & FIFO drain, async `VaultEventClient` retries & safe failure logging), `StompAuthChannelInterceptor` (valid vs revoked vs missing JWT), and `ClipController` (`/push` & `/upload` mocking `VaultMediaClient`/`VaultEventClient`).
* **`:8082`:** Unit + MockMvc tests for `InternalSecretFilter` (`401` on bad secret, `200`/`201` on valid), `POST /internal/clips/media`, and `GET /api/v1/clips/{clipUuid}/image` (`200` for owner, `403` for other user, `404` when missing).
* **`clipbridge-web`:** `npm install` + `npm run build` (`tsc -b && vite build`) succeeds cleanly.
