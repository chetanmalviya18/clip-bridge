# ClipBridge

Event-driven, real-time cross-device actionable clipboard and link-dispatch platform built with **Java 21 (Virtual Threads)**, **Spring Boot 3.5.x**, **PostgreSQL 16 (`JSONB` + `tsvector`)**, **Redis 7**, **Apache Kafka (KRaft)**, and **React 19 + TypeScript + Tailwind PWA**.

---

## Architecture Overview

* **`device-sync-service` (`:8081`)** — JWT auth, 6-digit Redis pairing, device management, STOMP WebSockets (`/ws-clip`), Redis Pub/Sub & offline queue, Kafka producer (`clip.events`).
* **`clip-vault-service` (`:8082`)** — Kafka consumer, deterministic clip classification, SSRF-safe Jsoup URL enrichment, PostgreSQL `JSONB` + `BYTEA` (`≤ 2 MB` screenshots), hybrid search, lifecycle tracking (`UNOPENED` → `OPENED` → `APPLIED` → `ARCHIVED`), and 24-hour forgotten-link watchdog.
* **`clipbridge-desktop-agent`** — Standalone Java 21 `SystemTray` daemon with `350ms` clipboard watcher, SHA-256 anti-loop, and `Desktop.browse()` auto-open support.
* **`clipbridge-web` (`:5173`)** — Installable React 19 PWA with `IndexedDB` auth and Android Web Share Target (`/share-target`).

---

## Windows 8 GB RAM Setup Guide

All Java/Maven and Node/Vite processes run natively on Windows while only the 3 stateful containers run in Docker Desktop (WSL2).

### 1. Cap Docker Desktop WSL2 Memory
Create or update `%UserProfile%\.wslconfig` before starting Docker Desktop:

```ini
[wsl2]
memory=2560MB
swap=2GB
processors=2
```

Then restart WSL from PowerShell:
```powershell
wsl --shutdown
```

### 2. Configure Environment & Start Infrastructure
```powershell
Copy-Item .env.example .env
docker compose up -d
docker compose ps
```

Total container memory caps stay around **~896 MB** (`Postgres 256M`, `Redis 128M`, `Kafka KRaft 512M`).

### 3. Running Services Locally (Native Windows, `-Xmx256m`)
Once services are scaffolded and implemented:
* `device-sync-service`: `mvn spring-boot:run -Dspring-boot.run.jvmArguments="-Xmx256m"`
* `clip-vault-service`: `mvn spring-boot:run -Dspring-boot.run.jvmArguments="-Xmx256m"`
* `clipbridge-web`: `npm run dev` (serves on `http://localhost:5173`)

### 4. Android PWA HTTPS Testing (Web Share Target)
Android Chrome requires `https://` for PWA installation and the Web Share Target API. Expose Vite (`:5173`) over HTTPS using Cloudflare Tunnel or ngrok:
```powershell
cloudflared tunnel --url http://localhost:5173
```
Vite proxies `/api/*` and `/ws-clip` directly to `:8081` and `:8082` on `localhost`.
