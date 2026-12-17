# Feature Spec: Desktop Java 21 SystemTray Agent (`requirements.md`)

**Status:** Draft Update (`FR-5`) — Pending User Approval (SDD Stage 1 of 3)  
**Feature Directory:** `.specs/desktop-agent/`  
**Parent Spec:** [requirements.md](file:///d:/My-Projects/Java%20Full%20STack/ClipBridge/.specs/clipbridge/requirements.md)  
**Branch:** `feat/desktop-agent`

---

## 1. Goal & Scope

Implement **`clipbridge-desktop-agent`**, a lightweight standalone Java 21 background daemon (`mvn package` fat JAR via `maven-shade-plugin`) that runs in the OS system tray on Windows/macOS/Linux (and gracefully runs headless/CLI-only if `SystemTray` is unavailable):
* Pairs with an existing ClipBridge account using a **6-digit pairing code** and stores device credentials locally in `~/.clipbridge/credentials.json`.
* Polls the OS system clipboard (`Toolkit.getDefaultToolkit().getSystemClipboard()`) every **350ms** for text/URLs and screenshots (`BufferedImage` / `DataFlavor.imageFlavor`) with **SHA-256 loop prevention** and size guards (`<= 100 KB` text, `<= 2 MB` PNG).
* Connects over **STOMP 1.2 / WebSocket** (`ws://.../ws-clip`) to `device-sync-service` (`:8081`) with heartbeats and auto-reconnect, receiving live pushed clips and **auto-copying** to the OS clipboard or **auto-opening** pushed URLs (`Desktop.getDesktop().browse(...)`) according to device preferences.

---

## 2. Functional Requirements

### FR-1: Local Credentials Store & 6-Digit Pairing Flow
* **FR-1.1 (Persistent Credentials):** Load/save `AgentCredentials` (`deviceUuid`, `deviceToken`, `deviceName`, `userId`, `serverUrl`) in `~/.clipbridge/credentials.json` (using `AgentConfig.credentialsPath()`). If no `deviceUuid` exists, generate a persistent UUID once so re-runs reuse the same registered device identity.
* **FR-1.2 (Interactive & CLI Pairing):**
  * Support pairing via CLI flag/stdin prompt (`--pair 123456` or interactive prompt if unpaired) and via a SystemTray menu action **"Pair Device..."** (`JOptionPane` dialog on EDT).
  * Submit `POST /api/v1/devices/pair` to `device-sync-service` (`:8081`) with `{ pairingCode, deviceName, deviceType: "DESKTOP_AGENT", deviceUuid }`, persist the returned `deviceToken`, and immediately start clipboard sync + STOMP WebSocket.
  * Support resetting/unpairing credentials via Tray menu **"Unpair / Sign Out"** (deletes local credentials file and disconnects STOMP).

**Acceptance Criteria:**
1. Launching the agent with a valid 6-digit pairing code pairs the desktop device in `device-sync-service`, saves `~/.clipbridge/credentials.json`, and keeps the same `deviceUuid` across restarts.
2. Launching when already paired connects automatically without prompting for a new code.

---

### FR-2: 350ms System Clipboard Watcher, Size Guards & SHA-256 Anti-Loop
* **FR-2.1 (Safe Flavor Checking & Lock Tolerance):**
  * Poll `Clipboard` every `350ms` (using `AgentConfig.pollIntervalMs()`).
  * Check `Transferable.isDataFlavorSupported(DataFlavor.stringFlavor)` and `DataFlavor.imageFlavor` before reading so unsupported OS formats (e.g., proprietary Office/binary objects) are silently ignored.
  * Catch `IllegalStateException` / `UnsupportedFlavorException` / `IOException` cleanly whenever another app temporarily locks the clipboard and retry on the next tick.
* **FR-2.2 (Size Guards & PNG Encoding):**
  * Text/URLs (`UTF-8`): reject/skip payloads exceeding `maxTextBytes` (`100 KB` default) with a tray warning/log instead of hitting server rejection.
  * Screenshots (`Image` -> `BufferedImage` -> PNG `byte[]`): compress to PNG and reject/skip payloads exceeding `maxImageBytes` (`2 MB` default) with a tray warning/log.
* **FR-2.3 (SHA-256 Deduplication & Echo-Loop Prevention):**
  * Track `lastLocalHash` (most recent local clipboard SHA-256) and `lastRemoteHash` (SHA-256 of content written to the clipboard from an incoming STOMP clip).
  * If `currentHash.equals(lastLocalHash)` -> unchanged clipboard, skip.
  * If `currentHash.equals(lastRemoteHash)` -> echo of an incoming remote clip just auto-copied by the agent, update `lastLocalHash` and skip uploading.
  * Otherwise push text/URL via `POST /api/v1/clips/push` or upload PNG via `POST /api/v1/clips/upload` (`multipart/form-data`).
  * Pause local capture cleanly when toggled **"Pause Sync"** in the SystemTray menu.

**Acceptance Criteria:**
1. Copying `"https://spring.io"` on desktop computes its SHA-256 and dispatches one `POST /api/v1/clips/push` call; leaving the clipboard unchanged sends zero additional requests.
2. Writing a remote clip to the OS clipboard sets `lastRemoteHash` so the next 350ms poll does not echo it back to the server.
3. Oversized text (`> 100 KB`) or screenshots (`> 2 MB`) and unsupported clipboard flavors never crash the poller.

---

### FR-3: Lightweight Java 21 STOMP 1.2 WebSocket Client & Auto-Actions
* **FR-3.1 (STOMP over `java.net.http.WebSocket`):**
  * Connect to `/ws-clip` (`ws://` or `wss://` derived from `serverUrl`) using a minimal STOMP 1.2 frame codec (`CONNECT` with `Authorization: Bearer <deviceToken>`, `SUBSCRIBE` `/user/queue/clips` & `/user/queue/updates`, `SEND /app/device.heartbeat` every `20s`, `DISCONNECT`).
  * Reconnect automatically with bounded exponential backoff (`2s`, `4s`, `8s`, max `30s`) if the connection drops; stop cleanly if revoked (`401`/`ERROR` unauthorized) and prompt for re-pairing.
* **FR-3.2 (Device Preferences Refresh & Remote Auto-Copy / Auto-Open):**
  * Fetch current device preferences (`autoCopyEnabled`, `autoOpenUrls`) from `GET /api/v1/devices` on connect (with tray toggles persisted via `PATCH /api/v1/devices/{deviceUuid}/preferences` so tray UI and Web UI stay in sync).
  * When an incoming clip arrives on `/user/queue/clips` (where `!sourceDeviceUuid.equals(credentials.deviceUuid)`):
    * For non-`IMAGE` clips when `autoCopyEnabled` is `true`: record `lastRemoteHash = sha256(rawContent)` and write to the OS system clipboard via `StringSelection`.
    * For `URL` clips (with `http://` or `https://` scheme) when `autoOpenUrls` is `true`: open in the default browser via `Desktop.getDesktop().browse(URI)` (only when `!GraphicsEnvironment.isHeadless()` and `Desktop.isDesktopSupported()`).
    * Show a brief non-blocking Tray balloon notification (`TrayIcon.displayMessage`) summarizing the received clip.

**Acceptance Criteria:**
1. Pushing a clip from `clipbridge-web` to the desktop agent writes its text into the desktop OS clipboard immediately without causing an echo-loop upload.
2. When `autoOpenUrls` is enabled, receiving an `http`/`https` clip invokes the browser opener; non-http schemes (`file://`, `javascript:`) are never passed to `Desktop.browse(...)`.

---

### FR-4: OS SystemTray UI & Graceful Headless Fallback
* **FR-4.1 (SystemTray Menu):** Display a crisp generated 16x16 / 32x32 icon in the OS tray with status & controls:
  * Status line (e.g., `ClipBridge — Connected` / `Paused` / `Not Paired`)
  * Checkbox items: `Pause Sync`, `Auto-Copy Incoming`, `Auto-Open URLs`
  * Action items: `Open Web Vault` (opens frontend URL in browser), `Pair Device...`, `Unpair`, `Exit`
* **FR-4.2 (Safe Shutdown & Headless Fallback):**
  * If `SystemTray.isSupported()` is `false` (or `--headless` flag is passed), log clearly and run headless via background executor/shutdown hook without throwing `HeadlessException` or `AWTError`.
  * Register a JVM shutdown hook so `Exit` or `Ctrl+C` closes STOMP, stops the clipboard scheduler, and exits cleanly.

### FR-5: Local Sensitive Content Guard & 5-Minute Privacy Pause
* **FR-5.1 (Pre-Upload Local Secret & Financial Filtering):**
  * Inspect copied clipboard text in memory on the desktop agent **before** making any HTTP call to `:8081`.
  * Block upload locally (updating `lastLocalHash` so the item is not re-warned every `350ms` and showing a non-intrusive Tray notice without echoing the secret text) whenever the text matches any of:
    1. **OTPs & PINs:** Single-line `4` to `8` digit numeric codes (e.g. `482910`, `1234`).
    2. **Payment Cards:** `13` to `19` digit credit/debit card numbers (with optional spaces or hyphens) that pass the **Luhn checksum** (or CVV-style patterns paired with card labels).
    3. **Everyday Password-Shaped Tokens:** Single-line strings (`8` to `48` chars, containing **no whitespace** and **not** an `http`/`https` URL or filesystem path) that mix multiple character classes with digits/special characters (e.g. `Bank@2026#`, `Hdfc$9912`), preventing accidental syncing of banking/email passwords while allowing normal sentences, URLs, and CLI commands (`git status`, `mvn test`).
    4. **Developer & API Secrets:** Private keys (`-----BEGIN ... PRIVATE KEY-----`), JWTs (`eyJ...`), Bearer headers (`Authorization: Bearer ...`), common provider keys (`AKIA...`, `ghp_...`, `github_pat_...`, `sk-...`, `AIza...`, `xoxb-...`), connection strings with embedded credentials (`://user:pass@`), and `.env`/config secret assignments (`PASSWORD=`, `SECRET=`, `API_KEY=`, `TOKEN=`, `PIN=`).
* **FR-5.2 (5-Minute Privacy Pause in SystemTray):**
  * Add a **"Pause Sync for 5 min"** Tray menu item that sets timed pause (`pauseUntil = Instant.now().plusMinutes(5)`), updates Tray status (`ClipBridge — Paused (5m)`), and **automatically resumes** syncing when the timer expires (or immediately if user unchecks `Pause Sync`).
  * Ensure all logs and tray notifications for blocked secrets redact the raw clipboard value completely.

**Acceptance Criteria:**
1. Copying an OTP (`482910`), a Luhn-valid Visa card (`4111 1111 1111 1111`), a banking password (`Bank@2026#`), or a JWT/`.env` secret causes **zero** network calls to `:8081` and records no plain secret text in logs.
2. Normal developer/student clips (`https://linkedin.com/jobs/view/123`, `docker compose up -d`, `mvn spring-boot:run`, normal prose) continue syncing automatically.
3. Clicking **"Pause Sync for 5 min"** suspends capture immediately and auto-resumes after 5 minutes.

---

## 3. Non-Functional Requirements
* **Memory & Dependencies:** Keep the shaded executable JAR lean using JDK 21 built-in `HttpClient`, `WebSocket`, `java.awt.*`, `javax.imageio.ImageIO`, `MessageDigest`, Jackson, and SLF4J (no heavy Spring runtime in the agent).
* **Security:** Reject non-`http`/`https` URLs before calling `Desktop.browse(...)`; store `~/.clipbridge/credentials.json` with restrictive file permissions where supported; handle `401` revocation without infinite reconnect loops.
* **Verification:** JUnit 5 unit tests covering SHA-256 anti-loop & size guards, STOMP 1.2 frame encoding/decoding, credentials store roundtrip, and fake HTTP/clipboard behavior (`mvn test` + `mvn package` shaded JAR verification).
