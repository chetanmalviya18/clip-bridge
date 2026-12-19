# Feature Spec: Credible Documentation & Testcontainers Integration Suite (`requirements.md`)

**Status:** Draft — Pending User Approval (SDD Stage 1 of 3)  
**Feature Directory:** `.specs/testcontainers-and-docs/`  
**Branch:** `feat/testcontainers-and-docs`

---

## 1. Goal & Scope

Close interview/engineering credibility gaps in **`README.md`** and add **real container-backed integration tests (Testcontainers)** across `device-sync-service` (`:8081`) and `clip-vault-service` (`:8082`) to verify real PostgreSQL `tsvector` + `ILIKE`, Redis offline queues, and Kafka consumption end to end instead of relying solely on H2 / mocked Redis / disabled Kafka listeners.

---

## 2. Functional Requirements

### FR-1: Accurate, Non-Overclaimed `README.md`
* **FR-1.1 (Honest Privacy Framing):** Update the privacy/credential guard claim in `README.md` from *"Sensitive credentials never leave the PC"* to clear, realistic wording: *"A heuristic filter blocks common sensitive patterns (OTPs, Luhn-checked payment cards, password-shaped tokens, private keys, JWTs, API tokens, and `.env` secrets) locally before upload"*, noting that timed **"Pause Sync for 5 min"** covers unrecognized secrets.
* **FR-1.2 (Table Column Framing):** Rename the third column of **Core Engineering Highlights** from **`Verified Guarantee`** to **`Design Goal`** (so un-benchmarked behavioral claims are presented accurately as architectural goals alongside test-verified invariants).
* **FR-1.3 (Kafka vs. Internal HTTP Media Transport Explanation):** Add a concise architecture subsection/paragraph in `README.md` explaining clearly:
  * Why **text/URL/code/command clips** persist asynchronously over Kafka (`clip.events`) after real-time STOMP delivery;
  * Why **binary screenshots (`<= 2 MB`)** upload synchronously via `:8081 -> :8082` (`POST /internal/clips/media`) *before* STOMP fan-out (avoiding large binary payloads inside Kafka broker logs and preventing `404` image races when online clients immediately fetch `/api/v1/clips/{clipUuid}/image`), while the trailing `IMAGE` `ClipCreatedEvent` is skipped idempotently (`existsByClipUuid`) when `:8082` consumes it from Kafka.
* **FR-1.4 (Updated Test Counts & Commands):** Update test class/method counts and document running the Testcontainers tests when Docker is available.

### FR-2: Testcontainers Integration Tests (`:8081` & `:8082`)
* **FR-2.1 (PostgreSQL 16 Full-Text + `ILIKE` + Flyway Integration Test in `:8082`):**
  * Boot a real `postgres:16-alpine` container via Testcontainers with Flyway migrations (`V1__init_vault.sql`) enabled and `@Profile("!test")` (active `PostgresClipQueryRepository`)!
  * Verify:
    1. Generated `search_vector` (`tsvector`) + `PostgresClipQueryRepository` handles English stemmed full-text matches (e.g., `"applying"` matching `"apply"` / `"Engineer"`), partial escaped `ILIKE` queries (`"jav"` matching `"Java Spring Boot Engineer"`), special wildcard characters (`100%_test`), JSONB `metadata->>'title'` / `metadata->>'domain'`, `is_pinned DESC, created_at DESC` ordering, and strict `userId` isolation.
    2. Real PostgreSQL `FORGOTTEN` 24h watchdog candidate query & cascade `clip_attachments` deletion behave identically against real Postgres `JSONB`/`BYTEA`.
* **FR-2.2 (Kafka Consumer Integration Test in `:8082`):**
  * Boot a real Kafka broker (`apache/kafka:3.9.0` or Testcontainers `KafkaContainer` with KRaft) + PostgreSQL 16 container (or `@SpringBootTest` with real Kafka listener enabled!).
  * Publish a real JSON `ClipCreatedEvent` record to topic `clip.events`, verify `ClipEventsKafkaConsumer` consumes and persists the classified row into `clip_items` idempotently (and publishing a malformed poison-pill record + duplicate `clipUuid` does not stall subsequent valid records).
* **FR-2.3 (Redis 7 Offline Queue + Revocation/Dedup Integration Test in `:8081`):**
  * Boot a real `redis:7-alpine` container via Testcontainers (alongside `:8081` `OfflineQueueService` & `DeviceRevocationStore` / Postgres 16 container).
  * Verify against real Redis `LRANGE`/`LPOP`/`LTRIM`/`EXPIRE`/`SET`:
    1. `OfflineQueueService` preserves FIFO order, caps bounded list size at `100` (`LTRIM -100 -1`), sets a `7`-day TTL (`> 0`), and `drain(...)` empties the Redis list completely.
    2. `DeviceRevocationStore` persists `revoked:device:{uuid}` and `online:device:{uuid}` with positive TTL against real Redis.

**Acceptance Criteria:**
1. Every Testcontainers test uses `@Testcontainers(disabledWithoutDocker = true)` so builds without a running Docker daemon do not crash (`Tests run` gracefully skips container specs with clear JUnit skip reason), while running with Docker Desktop active executes all Postgres, Redis, and Kafka container specs against real containers cleanly.
2. No production application code or `H2` test profiles are broken (`mvn test` across all modules remains green).

---

## 3. Non-Functional Requirements
* **Compatibility with Spring Boot `3.5.16`:** Use `@ServiceConnection` (`spring-boot-testcontainers`) and Spring Boot BOM-managed Testcontainers dependencies (`org.testcontainers:junit-jupiter`, `org.testcontainers:postgresql`, `org.testcontainers:kafka`) without hardcoding conflicting transitive versions.
* **Clean Separation:** Annotate Testcontainers classes with `@Tag("testcontainers")` and `@Testcontainers(disabledWithoutDocker = true)` so developers can either run everything (`mvn test`) or target container tests specifically (`mvn test -Dgroups=testcontainers`).
