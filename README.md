# ClipBridge — Real-Time Cross-Device Actionable Clipboard & Link-Dispatch Platform

[![CI](https://github.com/chetanmalviya18/clip-bridge/actions/workflows/ci.yml/badge.svg)](https://github.com/chetanmalviya18/clip-bridge/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/chetanmalviya18/clip-bridge)](https://github.com/chetanmalviya18/clip-bridge/releases)
![Java](https://img.shields.io/badge/Java-21%20Virtual%20Threads-orange?style=flat-square&logo=openjdk)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.5.16-brightgreen?style=flat-square&logo=springboot)
![Redis](https://img.shields.io/badge/Redis-7-DC382D?style=flat-square&logo=redis)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-16%20%2B%20JSONB-4169E1?style=flat-square&logo=postgresql)
![React](https://img.shields.io/badge/React%2019-TypeScript%20PWA-61DAFB?style=flat-square&logo=react)
![Tests](https://img.shields.io/badge/Automated%20Tests-107%20Tests%20%7C%2043%20Classes-blue?style=flat-square)

ClipBridge is a multi-user, cross-device clipboard and link-dispatch platform that syncs text, code snippets, terminal commands, URLs, and screenshots between your phone and laptop. It eliminates the clutter of messaging yourself links and snippets across devices while tracking saved links from `UNOPENED` through `ARCHIVED`. The platform combines two Spring Boot 3.5.16 microservices (`device-sync-service` and `clip-vault-service`), a standalone Java 21 SystemTray desktop agent, and a React 19 TypeScript PWA backed by PostgreSQL 16 and Redis 7. Everything is tuned to run locally within 8 GB RAM on Windows 11 with Docker Desktop.

- [Demo](#demo)
- [Try ClipBridge](#try-clipbridge)
- [Features](#features)
- [System Architecture](#system-architecture)
- [Core Engineering Highlights](#core-engineering-highlights)
- [Design Decisions](#design-decisions)
- [Known Limitations & Future Work](#known-limitations--future-work)
- [Getting Started](#getting-started)
- [Deployment (AWS EC2 + Vercel)](#deployment-aws-ec2--vercel)
- [API Reference](#api-reference)
- [Testing & Quality](#testing--quality)
- [Repository Structure](#repository-structure)

---

## Demo

<img src="docs/images/demo.gif" alt="ClipBridge two-way clipboard sync demo: copying a Spring guide URL on Windows Desktop pushes and enriches it in ClipBridge Web, and pushing git status from Quick Dispatch copies straight to the Windows clipboard" width="100%" />

*Two-way real-time sync: copying a Spring guide URL on Windows Desktop pushes and enriches it in ClipBridge Web, while pushing `git status` from Quick Dispatch triggers a tray alert and copies straight to the PC clipboard.*

| Clip Vault Feed | Devices & 6-Digit Pairing |
| :---: | :---: |
| <img src="docs/images/vault-feed.png" alt="ClipBridge Web vault feed showing Quick Dispatch bar, search filters, and synced clips from Windows Laptop" width="440" /><br/><sub>Quick Dispatch composer, search filters, and live vault feed synced from Windows Laptop.</sub> | <img src="docs/images/devices-pairing.png" alt="ClipBridge Devices and 6-digit pairing modal showing an active pairing code and both Windows Laptop and Chrome on Windows online" width="440" /><br/><sub>Single-use 6-digit pairing code with 5-minute timer and online device presence.</sub> |
| <img src="docs/images/desktop-tray.png" alt="ClipBridge Java 21 SystemTray menu showing Pause Sync for 5 min, Auto-Copy Incoming, and Auto-Open URLs" width="260" /><br/><sub>Java 21 SystemTray menu with 5-minute Privacy Pause, Auto-Copy, and Auto-Open URLs.</sub> | |

---

## Try ClipBridge

- **Live Web App:** https://clip-bridge-mauve.vercel.app
- **Desktop Agent Downloads:** [Latest Release Downloads](https://github.com/chetanmalviya18/clip-bridge/releases/latest)

| Platform | Packages | Download |
| --- | --- | --- |
| Windows | MSI installer + portable ZIP | [Latest Release](https://github.com/chetanmalviya18/clip-bridge/releases/latest) |
| macOS | DMG (Apple Silicon) | [Latest Release](https://github.com/chetanmalviya18/clip-bridge/releases/latest) |
| Linux | DEB + portable `tar.gz` *(experimental)* | [Latest Release](https://github.com/chetanmalviya18/clip-bridge/releases/latest) |

**Quick setup (no server configuration needed — the agent already knows the server address):**
1. Open [clip-bridge-mauve.vercel.app](https://clip-bridge-mauve.vercel.app) and register an account.
2. Download, install, and open the ClipBridge desktop agent.
3. Copy the 6-digit pairing code from the web app's **Devices** screen and paste it into the agent window.

**Install notes (all installers are unsigned):**
- **Windows:** If SmartScreen warns on first launch, click **More info > Run anyway**.
- **macOS:** Right-click `ClipBridge.app` and choose **Open**, or allow it in **System Settings > Privacy & Security**.
- **Linux:** Tray icons require a desktop environment that supports them (marked experimental).

> **Note:** Registration is open. Clips are stored on the server in plain text (no end-to-end encryption), so avoid copying sensitive secrets — although the desktop agent filters common sensitive patterns locally before upload. The live demo server is a small hosted instance and may be offline at times.

---

## Features

- **Real-time multi-device sync:** Syncs text, commands, code snippets, URLs (`<= 100 KB`), and screenshots (`<= 2 MB`) over STOMP WebSockets with 5-second SHA-256 deduplication and echo-loop prevention.
- **Offline catch-up queues:** Buffers missed clips for offline targets in bounded Redis lists (`100` items max, `7`-day TTL) and drains them in FIFO order on reconnect.
- **Local credential and privacy guard:** Inspects clipboard text in memory before upload for OTPs/PINs, Luhn-checked payment cards, password-shaped tokens, private keys, JWTs, API tokens, and `.env` secrets, alongside a 5-minute Privacy Pause.
- **Device pairing and instant revocation:** Pairs devices with IP-rate-limited 6-digit Redis codes (`TTL 300s`), issues HS256 JWTs, and checks `revoked:device:{deviceUuid}` in `O(1)` across both services.
- **SSRF-safe URL enrichment:** Classifies clips and scrapes page metadata asynchronously via Jsoup (`<= 5s`, `512 KB` cap) on Java 21 Virtual Threads after `SsrfValidator` DNS checks.
- **Hybrid PostgreSQL search and lifecycle tracking:** Combines GIN `tsvector` ranking with wildcard-escaped `ILIKE` search and tracks clip states (`UNOPENED` → `OPENED` → `APPLIED` → `ARCHIVED`).
- **Mobile PWA Share Target:** Registers Android `POST /share-target` via `public/sw.js` and IndexedDB auth for one-tap sharing from mobile apps.
- **24-hour forgotten-link reminders:** Runs an hourly `@Scheduled` `ForgottenLinkWatchdog` that flags stale `UNOPENED` URLs as overdue and broadcasts alerts once.

---

## System Architecture

```mermaid
flowchart LR
    WEB["React 19 PWA (:5173)<br/>Vault UI • IndexedDB • SW /share-target"] -->|"JWT + REST /api/v1/clips/push & upload"| SYNC["device-sync-service (:8081)<br/>Auth • 6-Digit Pairing • STOMP • Offline Q"]
    WEB <-->|"STOMP WS /ws-clip + Heartbeat"| SYNC
    AGENT["Java 21 SystemTray Agent<br/>350ms Poll • Privacy Guard • Auto-Copy/Open"] <-->|"STOMP 1.2 + REST /push & /upload"| SYNC

    SYNC -->|"Flyway V1 + JPA"| PG_DEV[("PostgreSQL 16 (:5433)<br/>clipbridge_devices")]
    SYNC -->|"Presence • Pairing • Dedup • Pub/Sub • Offline Q"| REDIS[("Redis 7 (:6379)")]
    SYNC -->|"Internal Secret /internal/clips/media (<=2MB PNG)"| VAULT["clip-vault-service (:8082)<br/>Internal Events • Jsoup • Search • 24h Watchdog"]
    SYNC -->|"Async Virtual Thread POST /internal/clips/events (2x 1s retry)"| VAULT
    VAULT -->|"SSRF-Safe Jsoup (@Async Virtual Threads)"| WEB_EXT["External Websites (title, og:description, favicon)"]
    VAULT -->|"JSONB + tsvector + BYTEA"| PG_VAULT[("PostgreSQL 16 (:5433)<br/>clipbridge_vault")]
    VAULT -->|"ENRICHED / STATUS_UPDATED / OVERDUE"| REDIS
    REDIS -->|"user:clips:{userId} -> /user/queue/updates"| SYNC
```

### Microservices & Clients Breakdown

| Component | Port / Runtime | Data Store / Infra | Key Responsibilities |
|---|---|---|---|
| **`device-sync-service`** | `:8081` (Spring Boot `3.5.16`) | PostgreSQL (`clipbridge_devices`), Redis 7 | Email/password JWT auth (`AuthService`), IP-rate-limited 6-digit pairing (`DevicePairingService`), STOMP `/ws-clip` gateway (`StompAuthChannelInterceptor`, `WebSocketSessionRegistry`), `OfflineQueueService`, `RedisClipUpdateSubscriber`, `VaultEventClient` (`/internal/clips/events`), and `ClipIngestService` (`<= 100 KB` text, `<= 2 MB` image + magic bytes). |
| **`clip-vault-service`** | `:8082` (Spring Boot `3.5.16`) | PostgreSQL (`clipbridge_vault`), Redis 7 | Idempotent internal HTTP ingestion (`InternalEventController`, `ClipPersistenceService`), deterministic classifier (`ClipClassifier`), `SsrfValidator` + `@Async` `UrlEnrichmentService`, hybrid `PostgresClipQueryRepository` (`tsvector` + escaped `ILIKE`), `ClipVaultController`, `ClipMediaController`, and `ForgottenLinkWatchdog`. |
| **`clipbridge-desktop-agent`** | Standalone Java 21 Fat JAR (`-Xmx64m`) | `SystemTray`, `SystemClipboard`, JDK 21 `HttpClient` & `WebSocket` | 350ms `ClipboardWatcher` with SHA-256 anti-loop, `SensitiveContentFilter` (OTPs, Luhn cards, passwords, dev secrets), `CredentialsStore` (`~/.clipbridge/credentials.json`), minimal `StompFrameCodec` + `StompWebSocketClient`, `BrowserOpener`, and `TrayController` (`Pause 5m`, `Auto-Copy`, `Auto-Open`). |
| **`clipbridge-web`** | `:5173` (React 19 + TS + Tailwind v4 PWA) | IndexedDB (`idbAuth.ts`), Service Worker (`public/sw.js`) | `AuthScreen`, `DevicesModal` (6-digit pairing & live presence/preferences), `QuickSendBar`, `VaultFilters` (tabs, overdue alert, 300ms debounced search), `LiveClipFeed` (URL previews, authenticated screenshots, lifecycle actions), and `stompClient.ts`. |

---

## Core Engineering Highlights

An event-driven, multi-user **Cross-Device Clipboard & Link-Dispatch Platform** engineered with **Java 21 (Virtual Threads)**, **Spring Boot 3.5.16**, **STOMP WebSockets**, **PostgreSQL 16 (`JSONB` + `tsvector` + Flyway)**, **Redis 7 (Presence, Pub/Sub & Offline Queues)**, **React 19 + TypeScript PWA**, and a standalone **Java 21 OS SystemTray Daemon**.

Built to eliminate the clutter of messaging yourself job links, terminal commands, code snippets, and screenshots across phone and laptop—delivering **real-time multi-device sync**, **offline catch-up queues**, **local credential/OTP/card privacy guards**, **SSRF-safe Jsoup link enrichment**, **lifecycle tracking (`UNOPENED` → `OPENED` → `APPLIED` → `ARCHIVED`)**, and **24-hour forgotten-link reminders**, all tuned to run smoothly within **8 GB RAM** on Windows 11 + Docker Desktop (WSL2).

| Challenge | Solution Implemented | Design Goal |
|---|---|---|
| **Echo-loop & burst prevention** | Dual-layer SHA-256 deduplication: `ClipboardWatcher` tracks `lastLocalHash` & `lastRemoteHash` locally before uploading, while `device-sync-service` enforces Redis `SETNX dedup:{userId}:{sha256}` (`TTL 5s`) | Writing an incoming clip to the Windows clipboard does not echo back, and rapid double-copies are deduplicated within a 5-second window |
| **Everyday credential & privacy guard** | `SensitiveContentFilter` inspects clipboard text locally in memory **before** any HTTP call—detecting 4–8 digit OTPs/PINs, Luhn-checked 13–19 digit payment cards, password-shaped tokens (`Bank@2026#`), private keys, JWTs, API tokens, and `.env` secrets—paired with **"Pause Sync for 5 min"** in SystemTray | Heuristic filter blocks common sensitive patterns without logging raw values; unrecognized plain strings can be shielded manually with the 5-minute Privacy Pause |
| **Offline delivery & multi-device fan-out** | STOMP `/ws-clip` tracks live `online:device:{deviceUuid}` heartbeats (`TTL 30s`); offline targets buffer payloads into bounded Redis Lists (`offline:queue:{deviceUuid}`, `LTRIM -100`, `TTL 7d`) drained automatically on `/user/queue/clips` subscribe | Missed mobile shares or desktop copies arrive in FIFO order (capped at latest 100 items) when an offline device reconnects |
| **Zero-trust auth & instant revocation** | Stateless **HS256 JWTs** (`USER` + long-lived `DEVICE` tokens paired via 6-digit Redis codes with IP rate limiting), strict `userId` isolation, and `revoked:device:{deviceUuid}` Redis cache checked in `O(1)` by both `:8081` and `:8082` | Revoking a lost phone or desktop blocks both REST and STOMP access via Redis cache lookup without extra database writes per request |
| **SSRF-safe async URL enrichment** | Internal `POST /internal/clips/events` persists `clip_items` idempotently (`clipUuid`), then triggers `@Async` Java 21 Virtual Thread scraping via Jsoup (`<= 5s`, `512 KB` cap, `followRedirects(false)` + 1-hop check) guarded by `SsrfValidator` DNS IP filtering, broadcasting `ENRICHED` updates via Redis Pub/Sub → `/user/queue/updates` | Blocks loopback, RFC 1918, link-local (`169.254.0.0/16`), and redirect SSRF targets without blocking clip delivery |
| **Hybrid PostgreSQL search & 24h watchdog** | `PostgresClipQueryRepository` combines GIN `tsvector` ranking with wildcard-escaped `ILIKE` (`raw_content`, `metadata->>'title'`, `metadata->>'domain'`) plus `BYTEA` media storage (`<= 2 MB`), alongside hourly `@Scheduled` `ForgottenLinkWatchdog` single-fire `OVERDUE` alerts | Partial keywords (`"jav"` → `"Java Engineer"`) and stemmed queries match in one query, while stale `UNOPENED` links trigger overdue alerts once |
| **Mobile share & Service Worker auth** | Installable React 19 PWA (`clipbridge-web`) registers Android Web Share Target (`POST /share-target`), storing `deviceToken` in **IndexedDB** so `public/sw.js` can upload shared text/URLs/images even before opening the UI | One-tap **Share → ClipBridge** directly from LinkedIn, Chrome, or Photos without manual copy-paste |

---

## Design Decisions

### Why events go to the vault over internal HTTP

Text clips (`<= 100 KB`) are delivered live first over STOMP or queued in Redis for offline devices, then posted asynchronously off the request thread (on a Java 21 Virtual Thread) to `clip-vault-service` via `POST /internal/clips/events` with `X-Internal-Secret`, keeping the same internal HTTP pattern used by screenshots (`/internal/clips/media`). Failed posts retry up to 2 times with a 1-second pause, and `clip-vault-service` checks `existsByClipUuid` so retries remain idempotent and never create duplicate rows. Screenshots (up to 2 MB) upload synchronously to `/internal/clips/media` before STOMP broadcast so both `clip_items` and `clip_attachments` are saved before any client requests `/api/v1/clips/{clipUuid}/image`, with no trailing event call needed. The main tradeoff is that if the vault stays down after retries, the clip is delivered live but not saved; the failure is logged with `clipUuid` and the endpoint name, and a transactional outbox would fix this.

---

## Known Limitations & Future Work

- **No transactional outbox for vault events:** If `clip-vault-service` stays unreachable after 2 retries (1s pause), live sync succeeds but persistence fails (failures are logged); add a transactional outbox table.
- **Ephemeral offline queue:** Redis caps queues at 100 items (7-day TTL) without AOF or volumes; enable Redis AOF persistence or back queues with PostgreSQL.
- **No end-to-end encryption:** `clip_items.raw_content` is stored as plaintext `TEXT` so the server can classify and search clips; add client-side encryption for private clips.
- **Single-instance watchdog:** `ForgottenLinkWatchdog` uses Spring `@Scheduled` without a distributed lock, risking duplicate alerts across replicas; add ShedLock or PostgreSQL advisory locks.
- **Missed status updates while disconnected:** Redis Pub/Sub skips offline devices and STOMP reconnect does not refetch; call `GET /api/v1/clips` on reconnect.
- **Heuristic privacy filter:** Multi-line text skips OTP, card, and password checks, and 8–48-char symbol strings can false-positive; add user allowlists or tighter match rules.
- **IP-only pairing rate limit:** Pairing throttles invalid codes only per client IP (5 tries per 60s); add per-account lockouts and longer pairing tokens.
- **Shared HS256 JWT secret:** Both services share one symmetric secret so `clip-vault-service` could mint tokens; switch to asymmetric RS256 or EdDSA signing.
- **Unindexed partial-text search:** Substring queries fall back to leading-wildcard `ILIKE` without `pg_trgm`, risking sequential scans at scale; add a PostgreSQL `pg_trgm` GIN index.
- **Unautomated PWA and tray UI:** Mobile Share Target, `sw.js`, and `TrayController` menu clicks rely on manual testing; add Playwright and headless tray-action tests.
- **Database-stored screenshots:** Images up to 2 MB live in PostgreSQL `BYTEA`, bloating backups over time; offload media blobs to S3 or MinIO.
- **Open self-registration:** `/api/v1/auth/register` allows anyone who reaches the server to create an account; add invite codes, email verification, or OAuth before public hosting.

---

## Getting Started

### 1. Prerequisites

* **Java 21+** (JDK 21 / JDK 25 compiling `--release 21`) & **Maven 3.9+**
* **Node.js 20+**
* **Docker Desktop (WSL2 on Windows)** running **PostgreSQL 16 (`256M`)** and **Redis 7 (`128M`)** (~384 MB total limit)

*(Optional Windows 8 GB RAM tip)* Cap Docker Desktop's WSL2 VM in `%UserProfile%\.wslconfig` (`memory=2560MB`, `swap=2GB`, `processors=2`) and run `wsl --shutdown` before starting Docker Desktop.

### 2. Configure Root `.env` & Start Infrastructure

Docker Compose maps PostgreSQL to **`127.0.0.1:5433`** (avoiding conflicts with any local WSL PostgreSQL on `5432`) and auto-initializes both `clipbridge_devices` and `clipbridge_vault` via `postgres-init/01-init-databases.sql`:

```bash
cp .env.example .env
docker compose up -d
docker compose ps
```

All Spring Boot services load variables from the root `.env` via `spring.config.import`.

### 3. Run Microservices & Web PWA (`-Xmx256m` JVM Caps)

```bash
# 1. Device Sync Service (:8081)
cd device-sync-service && mvn spring-boot:run -Dspring-boot.run.jvmArguments="-Xmx256m"

# 2. Clip Vault Service (:8082)
cd clip-vault-service && mvn spring-boot:run -Dspring-boot.run.jvmArguments="-Xmx256m"

# 3. React PWA Dashboard (:5173)
cd clipbridge-web && npm install && npm run dev
```

* **ClipBridge Web UI:** `http://localhost:5173`
* **Swagger UI (`device-sync-service`):** `http://localhost:8081/swagger-ui/index.html`
* **Swagger UI (`clip-vault-service`):** `http://localhost:8082/swagger-ui/index.html`

### 4. Run the Desktop Java 21 SystemTray Agent

```bash
# Build executable shaded JAR
mvn -f clipbridge-desktop-agent/pom.xml clean package

# Launch GUI mode (opens a first-run pairing window when unpaired; subsequent runs reuse ~/.clipbridge/credentials.json)
java -Xmx64m -jar clipbridge-desktop-agent/target/clipbridge-desktop-agent-0.1.0-SNAPSHOT.jar

# Or pair / run headless directly from the terminal
java -Xmx64m -jar clipbridge-desktop-agent/target/clipbridge-desktop-agent-0.1.0-SNAPSHOT.jar --pair=123456 --headless
```

* **First-run & Tray UX:** When started with a display and no saved token, a compact Swing pairing window opens with a browser button, 6-digit code box, and collapsible Advanced Server URL override. Tray controls include **Open ClipBridge in browser**, **Pair Device...**, **Sign out / unpair this PC**, **Pause Sync**, **Auto-Copy Incoming**, **Auto-Open URLs**, and **Quit**. A single-instance lock (`~/.clipbridge/agent.lock`) prevents duplicate runs.
* **Logs & Config Precedence:** Logs rotate at `~/.clipbridge/agent.log` (never logging clip content, tokens, or pairing codes). URL precedence: CLI flags (`--server=`, `--web-url=`) > environment variables (`CLIPBRIDGE_SERVER_URL`, `CLIPBRIDGE_WEB_URL`) > saved `~/.clipbridge/credentials.json` > bundled `agent-defaults.properties`.
* **Supported CLI flags:** `--server=http://localhost:8081`, `--web-url=http://localhost:5173`, `--pair=<6-digit-code>`, `--device-name="Work Laptop"`, `--credentials=/path/to/creds.json`, `--headless`.

### 5. Android PWA Share Target (HTTPS Tunnel)

Android Chrome requires `https://` to install PWAs and register `share_target`. Expose Vite (`:5173`) over HTTPS using Cloudflare Tunnel (or ngrok):

```bash
cloudflared tunnel --url http://localhost:5173
```

---

## Deployment (AWS EC2 + Vercel)

The backend stack (`postgres`, `redis`, `device-sync-service`, `clip-vault-service`, and `caddy`) runs on a single EC2 host via `docker-compose.prod.yml`, with only Caddy ports `80`/`443` exposed and automatic TLS via `SITE_ADDRESS`.  
Caddy routes REST and `/ws-clip` WebSocket traffic across both services while blocking `/internal/*` and `/actuator/*`.  
The `clipbridge-web` PWA deploys separately on Vercel (`clipbridge-web/vercel.json`) with exact cross-origin access controlled by `ALLOWED_ORIGINS`.

```bash
# On EC2 (set POSTGRES_PASSWORD, CLIPBRIDGE_JWT_SECRET, CLIPBRIDGE_INTERNAL_SECRET, ALLOWED_ORIGINS=<vercel-url>, SITE_ADDRESS=<your-domain> in .env)
docker compose -f docker-compose.prod.yml up -d --build
```

* **Vercel environment variable:** Set `VITE_API_BASE_URL=https://<your-domain>` (Root Directory: `clipbridge-web`).
* **Desktop agent pairing against production:**
  ```bash
  java -Xmx64m -jar clipbridge-desktop-agent/target/clipbridge-desktop-agent-0.1.0-SNAPSHOT.jar \
    --server=https://<your-domain> --web-url=<vercel-url> --pair=<6-digit-code>
  ```

---

## API Reference

<details>
<summary><strong>View All REST & WebSocket Endpoints by Service</strong></summary>

### `device-sync-service` (`:8081`)

#### Auth & Health
| Method | Path | Access | Description |
|---|---|---|---|
| `POST` | `/api/v1/auth/register` | Public | Register user account (`email`, `password`, `fullName`) and return HS256 JWT |
| `POST` | `/api/v1/auth/login` | Public | Authenticate existing user and return HS256 JWT |
| `GET` | `/api/v1/auth/me` | `USER` / `DEVICE` | Retrieve authenticated user summary |
| `GET` | `/actuator/health` | Public | Service health status |

#### Device Pairing & Preferences
| Method | Path | Access | Description |
|---|---|---|---|
| `POST` | `/api/v1/devices/pairing-code` | Authenticated | Generate 6-digit pairing code in Redis (`TTL 300s`) |
| `POST` | `/api/v1/devices/pair` | Public (IP Rate-Limited) | Exchange 6-digit code for long-lived `DEVICE` JWT (`DESKTOP_AGENT` / `WEB_PWA`) |
| `POST` | `/api/v1/devices/register-current` | Authenticated | Register/refresh the active web browser session |
| `GET` | `/api/v1/devices` | Authenticated | List user's devices enriched with Redis online presence |
| `PATCH` | `/api/v1/devices/{deviceUuid}/preferences` | Authenticated | Toggle `autoCopyEnabled` and `autoOpenUrls` |
| `DELETE` | `/api/v1/devices/{deviceUuid}` | Authenticated | Delete device and write `revoked:device:{deviceUuid}` in Redis |

#### Real-Time Clip Ingestion & STOMP Gateway
| Method | Path | Access | Description |
|---|---|---|---|
| `POST` | `/api/v1/clips/push` | Authenticated | Push text/URL/code/command clip (`<= 100 KB`), Redis dedup, STOMP/offline dispatch, async Vault event POST |
| `POST` | `/api/v1/clips/upload` | Authenticated | Upload screenshot (`<= 2 MB` PNG/JPEG/WebP), forward to `:8082` `/internal/clips/media`, broadcast |
| `WS` | `/ws-clip` | Authenticated (`CONNECT` Bearer JWT) | Subscribe to `/user/queue/clips` & `/user/queue/updates`; send `/app/device.heartbeat` |

### `clip-vault-service` (`:8082`)

| Method | Path | Access | Description |
|---|---|---|---|
| `GET` | `/api/v1/clips` | Authenticated | Paginated hybrid search (`status`, `type`, `isOverdue`, `isPinned`, `q`, `page`, `size <= 50`) |
| `GET` | `/api/v1/clips/{clipUuid}/image` | Authenticated (Owner) | Stream user-owned screenshot attachment (`BYTEA`) |
| `PATCH` | `/api/v1/clips/{clipUuid}/status` | Authenticated (Owner) | Transition status (`UNOPENED`, `OPENED`, `APPLIED`, `ARCHIVED`) and broadcast `STATUS_UPDATED` |
| `PATCH` | `/api/v1/clips/{clipUuid}/pin` | Authenticated (Owner) | Pin/unpin clip and broadcast `PIN_UPDATED` |
| `DELETE` | `/api/v1/clips/{clipUuid}` | Authenticated (Owner) | Delete clip + cascaded attachment and broadcast `DELETED` |
| `POST` | `/internal/clips/media` | `X-Internal-Secret` | Internal service-to-service binary screenshot storage from `:8081` |
| `POST` | `/internal/clips/events` | `X-Internal-Secret` | Internal service-to-service idempotent text/URL/code/command event ingestion from `:8081` |

</details>

---

## Testing & Quality

The repository includes **43 test classes (107 `@Test` methods)**: **103 fast unit / MockMvc / H2 tests** across both microservices and the desktop agent, plus **4 Docker-backed Testcontainers tests** (`@Tag("testcontainers")`, `disabledWithoutDocker = true`) verifying real **PostgreSQL 16** (Flyway + generated `tsvector` + escaped `ILIKE` + `JSONB` + `BYTEA` cascade) and **Redis 7** (`OfflineQueueService` bounded FIFO + 7-day TTL + `DeviceRevocationStore`).

<details>
<summary><strong>Run Tests & Build Checks per Module (107 Automated Java Tests + Frontend Build)</strong></summary>

```bash
# Device Sync Service (43 unit/H2 tests + 2 Redis/Postgres Testcontainers tests across 17 classes)
mvn -f device-sync-service/pom.xml test

# Clip Vault Service (35 unit/H2 tests + 2 Postgres Testcontainers tests across 14 classes)
mvn -f clip-vault-service/pom.xml test

# Run only real-container integration tests (requires Docker Desktop running)
mvn -f clip-vault-service/pom.xml test -Dgroups=testcontainers
mvn -f device-sync-service/pom.xml test -Dgroups=testcontainers

# Desktop Java 21 Tray Agent (25 tests across 12 classes — Config Precedence, Pairing, Locking, Log Privacy, Filter, Watcher, STOMP Codec, HTTP Client)
mvn -f clipbridge-desktop-agent/pom.xml test

# Package Desktop Agent Executable Fat JAR
mvn -f clipbridge-desktop-agent/pom.xml clean package

# Web PWA Typecheck & Production Build
npm --prefix clipbridge-web run build
```

</details>

---

## Repository Structure

```text
ClipBridge/
├── .specs/                    # SDD specifications (requirements, design, tasks per feature)
├── docker-compose.yml         # Memory-capped PostgreSQL 16 and Redis 7
├── postgres-init/             # Initializes clipbridge_devices and clipbridge_vault databases
├── device-sync-service/       # Spring Boot :8081 (Auth, Pairing, STOMP WS, Redis Pub/Sub & Offline Q)
├── clip-vault-service/        # Spring Boot :8082 (Internal event API, Classifier, SSRF Jsoup, Search, Watchdog)
├── clipbridge-desktop-agent/  # Standalone Java 21 SystemTray daemon (350ms Watcher, Privacy Guard, STOMP)
└── clipbridge-web/            # React 19 + TypeScript + Tailwind v4 PWA (Web Share Target + Vault UI)
```
