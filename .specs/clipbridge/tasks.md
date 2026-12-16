# ClipBridge — Project Setup Tasks (`tasks.md`)

**Status:** Draft — Pending User Approval (SDD Stage 3 of 3)  
**Scope:** Initial monorepo, Docker infrastructure, and compilable project skeletons only. Individual features will be specified and built separately under `.specs/<feature-name>/`.  
**Execution Rule:** Execute **one** `[TASK-X.Y]` per step unless `auto` / `run all` / `/goal` is requested.

---

## Phase 1: Project Setup & Monorepo Skeletons

- [x] [TASK-1.1] Initialize root infrastructure and documentation (`docker-compose.yml` with RAM-capped PostgreSQL 16, Redis 7, and Kafka 3.9.0 KRaft, `postgres-init/01-init-databases.sql`, `.env.example`, `.gitignore`, `README.md` with `.wslconfig` & Cloudflare Tunnel guide) and verify with `docker compose config`.
- [x] [TASK-1.2] Scaffold `device-sync-service` (`:8081`) Maven skeleton (Java 21, Spring Boot `3.5.x`, Virtual Threads, `springdoc-openapi-starter-webmvc-ui:2.10.1`, Flyway `V1__init_devices.sql`, `application.yml`, Actuator health endpoint, base Spring Boot test) and verify with `mvn test`.
- [x] [TASK-1.3] Scaffold `clip-vault-service` (`:8082`) Maven skeleton (Java 21, Spring Boot `3.5.x`, Virtual Threads, `springdoc-openapi-starter-webmvc-ui:2.10.1`, Flyway `V1__init_vault.sql` with `JSONB` + `tsvector` + `clip_attachments`, `application.yml`, Actuator health endpoint, base Spring Boot test) and verify with `mvn test`.
- [x] [TASK-1.4] Scaffold `clipbridge-desktop-agent` Maven skeleton (Java 21 `pom.xml`, minimal `Main` entrypoint, base JUnit 5 test) and verify with `mvn test`.
- [x] [TASK-1.5] Scaffold `clipbridge-web` Vite + React 19 + TypeScript + Tailwind CSS PWA skeleton (`package.json`, `vite.config.ts` with proxy & `allowedHosts: true`, `tsconfig.json`, `public/manifest.json`, placeholder `App.tsx`) and verify with `npm run build`.
