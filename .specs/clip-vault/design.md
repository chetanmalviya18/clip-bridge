# Feature Spec: Clip Vault, Jsoup Enrichment & 24-Hour Watchdog (`design.md`)

**Status:** Draft — Pending User Approval (SDD Stage 2 of 3)  
**Based On:** [requirements.md](file:///d:/My-Projects/Java%20Full%20STack/ClipBridge/.specs/clip-vault/requirements.md)  
**Branch:** `feat/clip-vault`  

---

## 1. Architecture & Event Flow

```text
[Kafka: clip.events]
        │
        ▼
[ClipEventsKafkaConsumer (:8082)]  ──(DefaultErrorHandler: 2 retries @ 1s)
        │
        ▼
[ClipPersistenceService]  ──(Idempotent INSERT + ClipClassifier -> Postgres clip_items)
        │
        ├──(if URL, after TX commit)──► [UrlEnrichmentService (@Async Virtual Thread)]
        │                                  ├── SsrfValidator (DNS -> block private/loopback/link-local)
        │                                  ├── Jsoup (<= 5s, 512 KB cap, safe 1-hop redirect check)
        │                                  └── Update metadata JSONB + Redis Pub/Sub (ENRICHED)
        │
[ForgottenLinkWatchdog (@Scheduled hourly)]
        │  └── JPQL: URL + UNOPENED + !overdue + createdAt <= now-24h
        │  └── Set overdue=true + Redis Pub/Sub (OVERDUE)
        │
[ClipVaultController (:8082)]
        ├── GET  /api/v1/clips                  (Hybrid Postgres tsvector + escaped ILIKE)
        ├── PATCH /api/v1/clips/{uuid}/status   (OPENED/APPLIED/ARCHIVED + Redis STATUS_UPDATED)
        ├── PATCH /api/v1/clips/{uuid}/pin      (isPinned + Redis PIN_UPDATED)
        └── DELETE /api/v1/clips/{uuid}         (Cascade clip_attachments + Redis DELETED)
```

---

## 2. Backend Module Design (`clip-vault-service :8082`)

### 2.1 Kafka Consumer & Classification (`com.clipbridge.vault.kafka` & `clip/`)
* `KafkaConsumerConfig`:
  * Declares `@Bean DefaultErrorHandler kafkaErrorHandler()` using `new FixedBackOff(1000L, 2L)` so malformed or transient failing records retry twice before logging and skipping.
* `ClipCreatedEvent` DTO (matching `:8081` JSON schema without coupling class names—deserialized via `ObjectMapper` from `String` payload).
* `ClipClassifier` (`@Component`):
  * Pure deterministic classifier returning `ClassifiedClip(ClipContentType contentType, Map<String, Object> initialMetadata)`:
    * `URL`: extracts `domain` (`URI.getHost()`, stripping `www.`), adds `"Job"` tag if domain/path matches `linkedin.com/jobs`, `indeed.`, `naukri.com`, `greenhouse.io`, `lever.co`, `wellfound.com`.
    * `COMMAND`: detects CLI prefixes (`docker`, `git`, `mvn`, `npm`, `kubectl`, `curl`, `ssh`, `sudo`).
    * `CODE`: detects multi-line code (`lineCount`, basic language hint `java` / `python` / `sql` / `typescript` / `code`).
    * `TEXT`: fallback.
* `ClipPersistenceService`:
  * `persistIfAbsent(ClipCreatedEvent event)` (`@Transactional`): checks `existsByClipUuid(event.clipUuid())` (handles `IMAGE` items already persisted via `/internal/clips/media` and Kafka duplicates), builds & saves `ClipItem`, returns `Optional<ClipItem>`.
* `ClipEventsKafkaConsumer`:
  * `@KafkaListener(topics = "clip.events", groupId = "${spring.kafka.consumer.group-id:clip-vault-group}")`
  * Calls `clipPersistenceService.persistIfAbsent(event)` **outside** `@Async` so the DB transaction commits before triggering `urlEnrichmentService.enrichAsync(...)` when `contentType == URL`.

### 2.2 SSRF-Safe Jsoup Enrichment (`com.clipbridge.vault.enrichment`)
* `SsrfValidator`:
  * Rejects non-`http`/`https` schemes, missing hosts, `"localhost"`, `*.local`, `*.internal`.
  * Resolves `InetAddress.getAllByName(host)` and rejects any `isAnyLocalAddress()`, `isLoopbackAddress()`, `isLinkLocalAddress()`, `isSiteLocalAddress()`, or `isMulticastAddress()`.
* `UrlEnrichmentService`:
  * `@Async` (runs on Java 21 Virtual Threads via `spring.threads.virtual.enabled=true`).
  * Validates URL with `SsrfValidator`, runs `Jsoup.connect(url).timeout(5000).maxBodySize(512 * 1024).followRedirects(false).userAgent("ClipBridgeBot/1.0").execute()`; if HTTP 3xx with `Location`, re-validates redirect target with `SsrfValidator` before following 1 hop.
  * Extracts `<title>`, `og:description` / `meta[name=description]` (trimmed ≤ 300 chars), `domain`, and `faviconUrl` (`link[rel~=(?i)^(shortcut )?icon]`, else `https://{host}/favicon.ico`).
  * Persists merged `metadata` JSONB onto `ClipItem` and emits `ClipUpdateEvent(ENRICHED, ...)` via `RedisClipUpdatePublisher`.

### 2.3 Hybrid Search, Lifecycle & Watchdog (`com.clipbridge.vault.clip` & `watchdog/`)
* **Redis Pub/Sub Publisher (`RedisClipUpdatePublisher`):**
  * Publishes `ClipUpdateEvent(eventType, clipUuid, userId, status, pinned, overdue, metadata, openedAt)` JSON to `user:clips:{userId}`.
* **Hybrid Search Strategy (`ClipQueryRepository`):**
  * `PostgresClipQueryRepository` (`@Profile("!test")`): executes native PostgreSQL query using `search_vector @@ plainto_tsquery('english', :q)` OR escaped `ILIKE` (`ESCAPE '\'`) across `raw_content`, `metadata->>'title'`, and `metadata->>'domain'`, ordered `is_pinned DESC, created_at DESC`, with `LIMIT`/`OFFSET` + count query. Escapes `\`, `%`, `_` before wrapping `%term%`.
  * `H2TestClipQueryRepository` (`@Profile("test")`): executes equivalent filtering/search over JPA criteria/stream for H2 integration tests where PostgreSQL `tsvector`/`->>` operators do not exist.
* **Vault Service & Controller (`ClipVaultService`, `ClipVaultController`):**
  * `GET /api/v1/clips?status=&type=&isOverdue=&isPinned=&q=&page=0&size=20` → `PageResponse<ClipResponse>` (clamps `size` to `1..50`).
  * `PATCH /api/v1/clips/{clipUuid}/status` → `{ status }`: enforces `clip.userId == jwt.userId` (`403`/`404`), sets `openedAt` on first `OPENED`, clears `overdue = false` when leaving `UNOPENED`, saves, emits `STATUS_UPDATED`.
  * `PATCH /api/v1/clips/{clipUuid}/pin` → `{ pinned }`: enforces ownership, updates `pinned`, saves, emits `PIN_UPDATED`.
  * `DELETE /api/v1/clips/{clipUuid}` → enforces ownership, deletes `ClipItem` (cascades `clip_attachments`), emits `DELETED`, returns `204`.
* **24-Hour Watchdog (`ForgottenLinkWatchdog`):**
  * `@Scheduled(fixedDelayString = "${clipbridge.watchdog.interval-ms:3600000}")`
  * Calls JPQL query `findOverdueCandidates(Instant.now().minus(Duration.ofHours(24)))` (`URL` + `UNOPENED` + `overdue = false` + `createdAt <= cutoff`), sets `overdue = true`, saves, and publishes `OVERDUE` per clip to `user:clips:{userId}`.

---

## 3. Web Vault Dashboard Design (`clipbridge-web :5173`)

* **`src/types/clip.ts`:** Add `ClipPageResponse` (`content`, `page`, `size`, `totalElements`, `totalPages`, `hasNext`) and `ClipQueryFilters`.
* **`src/lib/apiClient.ts`:** Add `clipApi.listClips(token, filters)`, `clipApi.updateStatus(token, clipUuid, status)`, `clipApi.updatePin(token, clipUuid, pinned)`, `clipApi.deleteClip(token, clipUuid)`.
* **`src/components/VaultFilters.tsx`:** Tabs (`All`, `Unopened`, `Overdue >24h`, `Code & Cmd`, `Applied`, `Archived`) + debounced (`300ms`) keyword search input + overdue alert banner when overdue count > 0.
* **`src/components/LiveClipFeed.tsx`:** Upgraded clip cards showing enriched URL preview (`faviconUrl`, `title`, `domain`, `description`, tag pills), lifecycle status badge (`UNOPENED`/`OPENED`/`APPLIED`/`ARCHIVED`), pinned indicator, **Open Link** (triggers `OPENED`), **Mark Applied**, **Archive**, **Pin/Unpin**, **Copy**, and **Delete**.
* **`src/App.tsx`:** Hydrates persisted clips via `clipApi.listClips` on login/filter change, merges incoming STOMP `/user/queue/clips` & `/user/queue/updates` frames live, and supports "Load More" pagination.

---

## 4. Verification Strategy
* **`:8082`:**
  * Unit tests for `ClipClassifier`, `SsrfValidator` (blocks `127.0.0.1`, `10.0.0.1`, `169.254.169.254`, `localhost`, `ftp://`), `UrlEnrichmentService`, `ClipPersistenceService` (idempotency), `ForgottenLinkWatchdog` (single-fire `OVERDUE`), and `PostgresClipQueryRepository` (`ILIKE` escaping & query structure).
  * `@SpringBootTest` MockMvc tests for `GET /api/v1/clips` (filters, partial search, pagination), `PATCH /status`, `PATCH /pin`, `DELETE`, and cross-user `403` isolation.
* **`clipbridge-web`:** `npm run build` (`tsc -b && vite build`) passes cleanly.
