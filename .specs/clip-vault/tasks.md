# Feature Spec: Clip Vault, Jsoup Enrichment & 24-Hour Watchdog (`tasks.md`)

**Status:** Completed — All Tasks Done (Ready for Live Testing)  
**Based On:** [requirements.md](file:///d:/My-Projects/Java%20Full%20STack/ClipBridge/.specs/clip-vault/requirements.md) & [design.md](file:///d:/My-Projects/Java%20Full%20STack/ClipBridge/.specs/clip-vault/design.md)  
**Execution Rule:** Execute **one** `[TASK-X.Y]` per step unless `auto` / `run all` / `/goal` is requested. Remember to commit after completing each task.

---

## Tasks

- [x] [TASK-1.1] Implement Kafka consumer & deterministic classification in `clip-vault-service` (`:8082`): `KafkaConsumerConfig` (`DefaultErrorHandler` with `FixedBackOff(1000L, 2L)`), `ClipCreatedEvent` DTO, `ClipClassifier` (`URL` domain + `"Job"` tag, `COMMAND`, `CODE`, `TEXT`), `ClipPersistenceService` (`existsByClipUuid` idempotency), and `ClipEventsKafkaConsumer` (`@KafkaListener` on `clip.events`), with unit tests (`mvn test`).
- [x] [TASK-1.2] Implement SSRF-safe async Jsoup enrichment & Redis Pub/Sub updates in `clip-vault-service` (`:8082`): `SsrfValidator` (scheme + DNS IP validation), `ClipUpdateEvent`, `RedisClipUpdatePublisher` (`user:clips:{userId}`), `UrlEnrichmentService` (`@Async` Virtual Threads, `<= 5s` timeout, `512 KB` cap, safe 1-hop redirect), and post-commit hook in `ClipEventsKafkaConsumer`, with unit tests (`mvn test`).
- [x] [TASK-1.3] Implement hybrid search, lifecycle endpoints & 24-hour watchdog in `clip-vault-service` (`:8082`): `ClipQueryRepository` (`PostgresClipQueryRepository` `@Profile("!test")` with `tsvector` + escaped `ILIKE` & `H2TestClipQueryRepository` `@Profile("test")`), `ClipVaultService`, `ClipVaultController` (`GET /api/v1/clips`, `PATCH /status`, `PATCH /pin`, `DELETE`), and `ForgottenLinkWatchdog` (`@Scheduled` hourly job + single-fire `OVERDUE`), with unit & MockMvc tests (`mvn test`).
- [x] [TASK-1.4] Implement persistent Vault Dashboard UI in `clipbridge-web` (`:5173`): `ClipPageResponse` / `ClipQueryFilters` in `src/types/clip.ts`, vault methods in `src/lib/apiClient.ts`, `src/components/VaultFilters.tsx` (tabs, 300ms debounced search, overdue banner), upgraded `src/components/LiveClipFeed.tsx` (URL previews, status badges, Open/Applied/Archive/Pin/Copy/Delete), and `src/App.tsx` hydration + live STOMP merge + pagination (`npm run build`).
