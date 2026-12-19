# Feature Spec: Credible Documentation & Testcontainers Integration Suite (`design.md`)

**Status:** Draft — Pending User Approval (SDD Stage 2 of 3)  
**Based On:** [requirements.md](file:///d:/My-Projects/Java%20Full%20STack/ClipBridge/.specs/testcontainers-and-docs/requirements.md)  
**Branch:** `feat/testcontainers-and-docs`

---

## 1. Documentation Changes (`README.md`)

1. **Core Engineering Highlights Table:**
   * Rename column header **`Verified Guarantee`** → **`Design Goal`**.
   * Soften privacy claim from *"Sensitive credentials never leave the PC"* to *"Heuristic filter blocks common sensitive patterns (OTPs, Luhn-checked payment cards, password-shaped tokens, private keys, JWTs, API tokens, and `.env` secrets) before upload; unrecognized secrets are covered by the 5-minute Privacy Pause"*.
   * Ensure all claims match what the implementation and tests actually prove.
2. **Transport Architecture Explanation (`Text via Kafka vs. Media via Internal HTTP`):**
   * Add a short **Why Text Uses Kafka While Screenshots Use Internal HTTP** subsection directly below the Architecture Mermaid diagram:
     * **Text/URL/Code/Command clips** dispatch fast over STOMP/Redis and publish lightweight metadata/text events asynchronously to Kafka (`clip.events`) for classification, `tsvector` persistence, and Jsoup OpenGraph scraping.
     * **Screenshots (`<= 2 MB`)** upload synchronously from `:8081` → `:8082` (`POST /internal/clips/media` with `X-Internal-Secret`) **before** `:8081` broadcasts `ClipPushMessage` to STOMP subscribers. Keeping binary `BYTEA` blobs off Kafka keeps broker logs compact, and synchronous pre-storage prevents `404` races when online clients immediately fetch `/api/v1/clips/{clipUuid}/image`. When the trailing `IMAGE` `ClipCreatedEvent` arrives on Kafka, `ClipPersistenceService.persistIfAbsent` sees `existsByClipUuid(clipUuid) == true` and skips it idempotently.
3. **Testing Section Update:**
   * Document both the fast unit/H2 MockMvc tests and the Docker-backed `@Tag("testcontainers")` integration tests (`mvn test` / `mvn test -Dgroups=testcontainers`), including updated test counts after execution.

---

## 2. Testcontainers Architecture (`:8081` & `:8082`)

### 2.1 Maven Dependencies (`pom.xml` in both services)
Add Spring Boot `3.5.16`-managed test dependencies (`<scope>test</scope>`):
* `org.springframework.boot:spring-boot-testcontainers`
* `org.testcontainers:junit-jupiter`
* `org.testcontainers:postgresql`
* `org.testcontainers:kafka` *(for `clip-vault-service`)*

### 2.2 Container Integration Tests (`*ContainerTest.java`)

All container tests use `@Tag("testcontainers")` and `@Testcontainers(disabledWithoutDocker = true)` so environments without a running Docker daemon skip them cleanly instead of failing `mvn test`, while Docker-enabled runs execute against real containers.

1. **`clip-vault-service` — `PostgresVaultSearchContainerTest`** (`com.clipbridge.vault.clip`):
   * Boots `PostgreSQLContainer<>("postgres:16-alpine")` via `@ServiceConnection`.
   * Runs with `@ActiveProfiles("tc")` (ensuring Flyway `V1__init_vault.sql` runs and `@Profile("!test")` activates real `PostgresClipQueryRepository`, with `spring.kafka.listener.auto-startup=false` and `@MockitoBean StringRedisTemplate`).
   * **Test 1 — Hybrid `tsvector` + escaped `ILIKE` search, JSONB & user isolation:**
     * Inserts clips across 2 users (`URL` with JSONB `title`/`domain`, `COMMAND`, `CODE`, pinned vs unpinned, wildcard string `100%_coverage`).
     * Verifies `PostgresClipQueryRepository` / `ClipVaultService.listClips`: partial substring (`q="jav"` matches `"Java Spring Boot Engineer"`), English stemmed `tsvector` query, escaped literal `100%_` wildcard match (does not match unrelated rows), `is_pinned DESC, created_at DESC` ordering, and zero cross-user leakage.
   * **Test 2 — Real Postgres 24h watchdog query & `clip_attachments` cascade delete:**
     * Saves an `IMAGE` clip + `ClipAttachment` (`BYTEA`) and deletes via `ClipVaultService.deleteClip`, confirming real DB cascade deletion (`existsByClipUuid == false`, attachment gone); verifies `findOverdueCandidates` selects only `URL + UNOPENED + !overdue + <= cutoff`.

2. **`clip-vault-service` — `KafkaClipConsumerContainerTest`** (`com.clipbridge.vault.kafka`):
   * Boots `PostgreSQLContainer<>("postgres:16-alpine")` (`@ServiceConnection`) + `org.testcontainers.kafka.KafkaContainer` (`DockerImageName.parse("apache/kafka:3.9.0")`, `@ServiceConnection`).
   * Runs with `@ActiveProfiles("tc")` (`spring.kafka.listener.auto-startup=true`, `spring.kafka.consumer.auto-offset-reset=earliest`, `@MockitoBean StringRedisTemplate`, `@MockitoBean DocumentFetcher` so async enrichment never hits the public internet).
   * **Test — Idempotent Kafka consumption & poison-pill resilience:**
     * Publishes a malformed JSON string (verifying `DefaultErrorHandler` 2x retry & skip without stalling the consumer), a valid `ClipCreatedEvent` (`"https://www.linkedin.com/jobs/view/4123"`), and a duplicate `clipUuid` event via `KafkaTemplate<String, String>`.
     * Uses `Awaitility` (already included via `spring-boot-starter-test`!) to assert exactly **1** persisted row in real Postgres `clip_items` with `contentType == URL`, `domain == "linkedin.com"`, and `"Job"` tag in `metadata`.

3. **`device-sync-service` — `RedisOfflineQueueContainerTest`** (`com.clipbridge.sync.clip`):
   * Boots `PostgreSQLContainer<>("postgres:16-alpine")` (`@ServiceConnection`) + `GenericContainer<>("redis:7-alpine").withExposedPorts(6379)` wired via `@DynamicPropertySource` (`spring.data.redis.host`, `spring.data.redis.port`).
   * Runs with `@ActiveProfiles("tc")` (Flyway `V1__init_devices.sql` runs cleanly on real Postgres, `clipbridge.redis.pubsub.enabled=false`).
   * **Test — Bounded FIFO offline queue, 7-day TTL, and instant revocation in real Redis:**
     * Enqueues 105 `ClipPushMessage` items via `OfflineQueueService`, verifies Redis `LLEN == 100` (`LTRIM -100 -1`), `getExpire(...) > 6 days`, and FIFO `drain(...)` empties the key (`LLEN == 0`) starting from message #6 (`index 5` retained!).
     * Calls `DeviceRevocationStore.revokeDevice` & `markOnline` / `refreshOnline` and verifies real Redis keys (`revoked:device:{uuid}`, `online:device:{uuid}`) and TTLs.

---

## 3. Verification Strategy
* Run `mvn -f device-sync-service/pom.xml test`, `mvn -f clip-vault-service/pom.xml test`, `mvn -f clipbridge-desktop-agent/pom.xml test`, and `npm --prefix clipbridge-web run build`.
* Confirm Testcontainers classes compile cleanly and run when Docker is active (or skip cleanly via `disabledWithoutDocker = true` if Docker Desktop is stopped in the local Windows session, reporting exact run/skip counts honestly).
