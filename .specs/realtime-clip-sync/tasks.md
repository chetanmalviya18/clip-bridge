# Feature Spec: Real-Time Clipboard Sync & Offline Queue (`tasks.md`)

**Status:** Draft — Pending User Approval (SDD Stage 3 of 3)  
**Based On:** [requirements.md](file:///d:/My-Projects/Java%20Full%20STack/ClipBridge/.specs/realtime-clip-sync/requirements.md) & [design.md](file:///d:/My-Projects/Java%20Full%20STack/ClipBridge/.specs/realtime-clip-sync/design.md)  
**Execution Rule:** Execute **one** `[TASK-X.Y]` per step unless `auto` / `run all` / `/goal` is requested. Remember to commit after completing each task.

---

## Tasks

- [x] [TASK-1.1] Implement STOMP `/ws-clip` gateway in `device-sync-service` (`:8081`): `StompDevicePrincipal`, `WebSocketConfig` (`256 KB` / `512 KB` limits), `StompAuthChannelInterceptor` (JWT + Redis `revoked:device` check), `WebSocketSessionRegistry`, `StompHeartbeatController` (`/app/device.heartbeat`), and `SecurityConfig` `/ws-clip/**` handshake rule with unit tests (`mvn test`).
- [x] [TASK-1.2] Implement `OfflineQueueService` (Redis List `LTRIM -100 -1`, `7d` TTL), `WebSocketSessionEventListener` (presence `online:device`, Postgres `last_seen_at` on connect/disconnect, FIFO drain on `/user/queue/clips` subscribe), and `RedisClipUpdateSubscriber` (`user:clips:*` → `/user/queue/updates`) in `device-sync-service` (`:8081`) with unit tests (`mvn test`).
- [x] [TASK-1.3] Implement media persistence & retrieval in `clip-vault-service` (`:8082`): `ClipItem` & `ClipAttachment` entities, `InternalSecretFilter` (`X-Internal-Secret`), `MediaStorageService`, `POST /internal/clips/media`, and `GET /api/v1/clips/{clipUuid}/image` (`userId` ownership check) with unit & MockMvc tests (`mvn test`).
- [x] [TASK-1.4] Implement clip ingestion & fan-out in `device-sync-service` (`:8081`): `VaultEventClient` (`POST /internal/clips/events`), `ClipIngestService` (`100 KB` text / `2 MB` image + magic-byte checks, 5s SHA-256 Redis dedup, `:8082` `RestClient` media & async event delivery, STOMP/offline dispatch), and `ClipController` (`/push`, `/upload`) with unit & MockMvc tests (`mvn test`).
- [x] [TASK-1.5] Implement `clipbridge-web` (`:5173`) real-time client (`@stomp/stompjs` in `stompClient.ts`, `clipApi` in `apiClient.ts`, `QuickSendBar`, `LiveClipFeed` with authenticated image previews, `App.tsx` integration, and `public/sw.js` `POST /share-target` IndexedDB upload handler) and verify with `npm run build`.
