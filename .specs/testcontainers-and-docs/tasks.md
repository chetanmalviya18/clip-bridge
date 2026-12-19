# Feature Spec: Credible Documentation & Testcontainers Integration Suite (`tasks.md`)

**Status:** Completed — All Tasks Done (Ready for Docker Testcontainers Run & Merge)  
**Based On:** [requirements.md](file:///d:/My-Projects/Java%20Full%20STack/ClipBridge/.specs/testcontainers-and-docs/requirements.md) & [design.md](file:///d:/My-Projects/Java%20Full%20STack/ClipBridge/.specs/testcontainers-and-docs/design.md)  
**Execution Rule:** Execute **one** `[TASK-X.Y]` per step unless `auto` / `run all` / `/goal` is requested. Remember to commit after completing each task.

---

## Tasks

- [x] [TASK-1.1] Add Testcontainers dependencies (`spring-boot-testcontainers`, `junit-jupiter`, `postgresql`, `kafka`) to `clip-vault-service/pom.xml` and implement `PostgresVaultSearchContainerTest` (2 tests: Flyway + `tsvector`/escaped `ILIKE`/JSONB/isolation + 24h watchdog/cascade delete) and `KafkaClipConsumerContainerTest` (poison-pill retry + idempotent `clip.events` ingestion), verified with `mvn -f clip-vault-service/pom.xml test`.
- [x] [TASK-1.2] Add Testcontainers dependencies (`spring-boot-testcontainers`, `junit-jupiter`, `postgresql`) to `device-sync-service/pom.xml` and implement `RedisOfflineQueueContainerTest` (`OfflineQueueService` bounded `100`-item FIFO, `7d` TTL, drain + `DeviceRevocationStore` real Redis keys/TTLs), verified with `mvn -f device-sync-service/pom.xml test`.
- [x] [TASK-1.3] Refine `README.md` for engineering accuracy: rename **`Verified Guarantee`** to **`Design Goal`**, soften the privacy filter wording to heuristic pattern blocking, add the **Why Text Uses Kafka While Screenshots Use Internal HTTP** explanation, and update the Testing & Quality details.
