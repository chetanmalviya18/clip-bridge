# Feature Spec: Clip Vault, Jsoup Enrichment & 24-Hour Watchdog (`requirements.md`)

**Status:** Draft — Pending User Approval (SDD Stage 1 of 3)  
**Feature Directory:** `.specs/clip-vault/`  
**Parent Spec:** [requirements.md](file:///d:/My-Projects/Java%20Full%20STack/ClipBridge/.specs/clipbridge/requirements.md)  

---

## 1. Goal & Scope

Implement **durable clip persistence from Kafka `clip.events`**, **deterministic classification & auto-tagging**, **SSRF-safe async Jsoup URL enrichment**, **hybrid PostgreSQL search & lifecycle APIs**, **hourly 24-hour forgotten-link watchdog**, and the **full persistent Vault Dashboard** in `clipbridge-web`.

Out of scope for this feature (covered in the next feature spec):
* `clipbridge-desktop-agent` standalone Java 21 SystemTray daemon & 350ms clipboard watcher (`.specs/desktop-agent/`)

---

## 2. Functional Requirements

### FR-1: Resilient Kafka Consumer & Classification (`clip-vault-service :8082`)
* **FR-1.1 (Kafka Listener & Error Handling):** Consume JSON `ClipCreatedEvent` messages from Kafka topic `clip.events` (`group-id: clip-vault-group`). Configure `DefaultErrorHandler` with `FixedBackOff(1000L, 2L)` (2 short retries before logging and skipping poison-pill payloads so the partition never stalls).
* **FR-1.2 (Idempotent Persistence):** Persist `clip_items` in `clipbridge_vault` idempotently (skipping gracefully if `clip_uuid` already exists, such as `IMAGE` clips saved via `/internal/clips/media` or redelivered Kafka messages).
* **FR-1.3 (Classification & Auto-Tagging):**
  * Classify text clips deterministically into `URL`, `COMMAND`, `CODE`, or `TEXT` (preserving `IMAGE` for uploaded screenshots).
  * Populate initial polymorphic `JSONB` `metadata`: `domain` + `tags` (e.g., `"Job"` for `linkedin.com/jobs`, `indeed.com`, `naukri.com`, `greenhouse.io`, `lever.co`, `wellfound.com`) for `URL`, `lineCount` / `language` hint for `CODE`/`COMMAND`.

**Acceptance Criteria:**
1. Publishing a `ClipCreatedEvent` to `clip.events` inserts one row in `clip_items`; re-delivering the same `clipUuid` does not create duplicates or throw unhandled errors.
2. A malformed JSON payload is retried twice and skipped without halting subsequent events.

---

### FR-2: SSRF-Safe Async Jsoup URL Metadata Enrichment (`clip-vault-service :8082`)
* **FR-2.1 (SSRF Validation):** Before making any outbound HTTP request for a `URL` clip, validate scheme (`http` or `https` only) and resolve host DNS via `InetAddress.getAllByName(host)`. Reject loopback (`127.0.0.0/8`, `::1`), private/site-local (`10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16`), link-local (`169.254.0.0/16`), any-local (`0.0.0.0`), and multicast IP addresses.
* **FR-2.2 (Async Virtual-Thread Scraping):** Fetch page HTML asynchronously via `@Async` on Java 21 Virtual Threads using Jsoup with ≤ `5000ms` timeout, bounded `maxBodySize`, and `followRedirects(false)` (or re-validating redirect target with `SsrfValidator`). Extract `<title>`, OpenGraph `og:description` (fallback `meta[name=description]`), `domain`, and `faviconUrl`.
* **FR-2.3 (Live UI Refresh via Redis Pub/Sub):** Update `clip_items.metadata` in PostgreSQL and publish `ClipUpdateEvent` (`eventType: "ENRICHED"`) to Redis Pub/Sub channel `user:clips:{userId}` so `device-sync-service` pushes the title/description/icon live to `/user/queue/updates`.

**Acceptance Criteria:**
1. A public URL clip receives extracted `title` / `domain` / `faviconUrl` in `metadata` and triggers an `ENRICHED` message on `user:clips:{userId}`.
2. URLs pointing to `http://127.0.0.1:8081`, `http://localhost:5433`, or `http://169.254.169.254` are blocked by SSRF validation before any socket connection.

---

### FR-3: Vault Search, Lifecycle Tracking & Deletion (`clip-vault-service :8082`)
* **FR-3.1 (Paginated Listing & Hybrid Search):** `GET /api/v1/clips` (authenticated JWT, strictly scoped to `jwt.userId`) supports `?status=&type=&isOverdue=&isPinned=&q=&page=0&size=20`:
  * Ordered by `is_pinned DESC, created_at DESC`.
  * When `q` is non-blank, matches either PostgreSQL full-text search (`search_vector @@ plainto_tsquery('english', q)`) **or** escaped case-insensitive substring (`ILIKE` on `raw_content`, `metadata->>'title'`, `metadata->>'domain'`) so partial words like `"jav"` match `"Java Spring Boot"`.
* **FR-3.2 (Lifecycle Transitions):** `PATCH /api/v1/clips/{clipUuid}/status` accepts `{ status }` (`UNOPENED | OPENED | APPLIED | ARCHIVED`), verifies `clip.userId == jwt.userId` (`403`/`404` otherwise), sets `openedAt` when moving to `OPENED` (if null), clears `isOverdue = false` when moved out of `UNOPENED`, persists, and publishes `STATUS_UPDATED` to Redis `user:clips:{userId}`.
* **FR-3.3 (Pinning & Deletion):**
  * `PATCH /api/v1/clips/{clipUuid}/pin` accepts `{ pinned }` (`boolean`), verifies ownership, persists, and publishes `PIN_UPDATED` to `user:clips:{userId}`.
  * `DELETE /api/v1/clips/{clipUuid}` verifies ownership, deletes `clip_items` (cascading `clip_attachments`), returns `204 No Content`, and publishes `DELETED` to `user:clips:{userId}`.

**Acceptance Criteria:**
1. User A cannot read, update status, pin, or delete User B's clips (`403 Forbidden`).
2. Searching `q=jav` returns a clip titled `"Java Engineer"`.
3. Marking an `UNOPENED` link `OPENED` records `openedAt` and broadcasts `STATUS_UPDATED` to `user:clips:{userId}`.

---

### FR-4: 24-Hour Forgotten-Link Watchdog (`clip-vault-service :8082`)
* **FR-4.1 (Hourly Watchdog Scheduler):** A `@Scheduled` job (default every 1 hour, configurable via `clipbridge.watchdog.interval-ms`) queries `clip_items` where `content_type = 'URL'`, `status = 'UNOPENED'`, `is_overdue = false`, and `created_at <= NOW() - INTERVAL '24 hours'`.
* **FR-4.2 (Single-Fire Overdue Alert):** Sets `is_overdue = true` on matching clips and publishes `ClipUpdateEvent` (`eventType: "OVERDUE"`) to Redis Pub/Sub `user:clips:{userId}` once so subsequent hourly runs do not re-trigger alerts for already-flagged clips.

**Acceptance Criteria:**
1. An `UNOPENED` URL older than 24 hours flips to `isOverdue = true` once and emits one `OVERDUE` event on `user:clips:{userId}`.
2. Already `OPENED` / `APPLIED` / `ARCHIVED` URLs or non-URL clips are never marked overdue.

---

### FR-5: Persistent Vault Dashboard & Lifecycle UI (`clipbridge-web :5173`)
* **FR-5.1 (Initial Hydration & Seamless Real-Time Merge):** On login/load, fetch `GET /api/v1/clips` from `:8082` (proxied via Vite) and merge with incoming STOMP `/user/queue/clips` & `/user/queue/updates` events without duplicates.
* **FR-5.2 (Search & Action Tabs):** Filter tabs (`All`, `Unopened`, `Overdue >24h`, `Code/Cmd`, `Applied`, `Archived`), debounced keyword search bar (`q`), pagination / Load More, and a top alert banner when overdue links exist.
* **FR-5.3 (Rich Clip Cards & Lifecycle Actions):**
  * Render enriched URL cards (`faviconUrl`, `title`, `domain`, `description`, `tags`), code/command blocks, and authenticated screenshot previews.
  * Clicking **Open Link** opens the URL and calls `PATCH /status` with `OPENED`.
  * Action buttons for **Mark Applied**, **Archive**, **Pin/Unpin**, **Copy**, and **Delete** reflecting across all open browser sessions in real time.

---

## 3. Non-Functional Requirements
* **Security:** Strict `userId` ownership enforcement on every query/mutation; SSRF IP validation prior to Jsoup requests; escaped `ILIKE` wildcards (`%`, `_`, `\`) to avoid injection/wildcard abuse.
* **Performance:** Bounded Virtual-Thread Jsoup timeout (`≤ 5s`), indexed PostgreSQL queries (`idx_clips_user_status_created`, `idx_clips_watchdog`, `idx_clips_search_gin`).
* **Verification:** JUnit 5 + Mockito & MockMvc tests in `:8082` (`mvn test`), plus `npm run build` (`tsc -b && vite build`) in `clipbridge-web`.
