# Feature Spec: Desktop Java 21 SystemTray Agent (`design.md`)

**Status:** Draft Update (`FR-5`) — Pending User Approval (SDD Stage 2 of 3)  
**Based On:** [requirements.md](file:///d:/My-Projects/Java%20Full%20STack/ClipBridge/.specs/desktop-agent/requirements.md)  
**Branch:** `feat/desktop-agent`

---

## 1. Module & Runtime Architecture (`clipbridge-desktop-agent`)

```text
                       ┌─────────────────────────────┐
                       │      Main (CLI / Flags)     │
                       │  --server / --pair / --headless
                       └──────────────┬──────────────┘
                                      │
                                      ▼
                       ┌─────────────────────────────┐
                       │      AgentController        │
                       │  (Lifecycle & Orchestrator) │
                       └──┬──────────┬──────────┬────┘
                          │          │          │
        ┌─────────────────▼┐   ┌─────▼───────┐ ┌▼──────────────────────┐
        │ ClipboardWatcher │   │ StompClient │ │   TrayController      │
        │  350ms Scheduled │   │ JDK 21 WS   │ │ java.awt.SystemTray   │
        │  SHA-256 AntiLoop│   │ /ws-clip    │ │ (or Headless No-Op)   │
        └────────┬─────────┘   └─────┬───────┘ └───────────────────────┘
                 │                   │
                 ▼                   ▼
        ┌────────────────────────────────────┐
        │        SyncApiClient               │
        │  JDK 21 HttpClient (:8081 REST)    │
        │  pair, push, upload PNG, prefs     │
        └────────────────────────────────────┘
```

---

## 2. Package & Component Design (`com.clipbridge.agent`)

### 2.1 Configuration, Credentials & Hashing (`config/` & `clipboard/HashUtil.java`)
* `AgentConfig` (existing record + `webUrl`, e.g., `http://localhost:5173`):
  * Parses optional CLI flags `--server=<url>`, `--web-url=<url>`, `--pair=<6digits>`, `--headless`, `--device-name=<name>`.
* `AgentCredentials` (`config/AgentCredentials.java`):
  * Record: `(String deviceUuid, String deviceToken, String deviceName, Long userId, String serverUrl, boolean autoCopyEnabled, boolean autoOpenUrls)`.
* `CredentialsStore` (`config/CredentialsStore.java`):
  * Reads/writes JSON at `AgentConfig.credentialsPath()` (`~/.clipbridge/credentials.json`) using Jackson (`ObjectMapper` + `JavaTimeModule`).
  * Sets POSIX `0600` (`rw-------`) owner-only file permissions when supported by the OS filesystem.
  * Generates and preserves a persistent `deviceUuid` if none is stored yet (`ensureDeviceUuid()`).
* `HashUtil` (`clipboard/HashUtil.java`):
  * Computes lowercase hex `SHA-256` (`MessageDigest.getInstance("SHA-256")`) for UTF-8 strings or raw PNG byte arrays.

### 2.2 REST Client (`client/SyncApiClient.java` & DTOs)
* Uses `java.net.http.HttpClient` (`connectTimeout(5s)`).
* Exception `ApiClientException(int statusCode, String message)` distinguishes `401 Unauthorized` (revoked/invalid device token) from transient I/O errors.
* Endpoints targeting `:8081`:
  * `pairDevice(serverUrl, pairingCode, deviceName, deviceUuid)` → `POST /api/v1/devices/pair` (`deviceType: "DESKTOP_AGENT"`).
  * `listDevices(credentials)` → `GET /api/v1/devices` (reads current device's `autoCopyEnabled` & `autoOpenUrls`).
  * `updatePreferences(credentials, autoCopyEnabled, autoOpenUrls)` → `PATCH /api/v1/devices/{deviceUuid}/preferences`.
  * `pushTextClip(credentials, content, contentType)` → `POST /api/v1/clips/push`.
  * `uploadPngClip(credentials, pngBytes)` → `POST /api/v1/clips/upload` (manual `multipart/form-data` boundary with `file` part named `screenshot.png`, `image/png`).

### 2.3 Clipboard Abstraction, 350ms Watcher & Anti-Loop (`clipboard/`)
* `ClipboardGateway` interface (abstracts `Toolkit.getDefaultToolkit().getSystemClipboard()` so tests run cleanly with an in-memory fake without touching the host OS clipboard!):
  * `Optional<ClipboardSnapshot> readCurrent()` (checks `isDataFlavorSupported(DataFlavor.stringFlavor)` then `DataFlavor.imageFlavor`; converts `Image` to PNG bytes via `BufferedImage` + `ImageIO.write(..., "png", baos)`). Catches `IllegalStateException` / `UnsupportedFlavorException` / `IOException` safely and returns `Optional.empty()`.
  * `boolean writeText(String text)` (writes `StringSelection` safely; returns `false` on temporary clipboard lock).
* `ClipboardSnapshot` sealed interface / record: `TextSnapshot(String text, byte[] utf8Bytes)` | `ImageSnapshot(byte[] pngBytes)`.
* `ClipboardWatcher` (`Runnable` on `ScheduledExecutorService` every `350ms`):
  * Atomic state flags: `paused` (`AtomicBoolean`), `lastLocalHash` (`volatile String`), `lastRemoteHash` (`volatile String`).
  * `markRemoteCopied(String text)`: records `lastRemoteHash = HashUtil.sha256Utf8(text)` **before** writing to `ClipboardGateway.writeText(text)` so the next 350ms poll recognizes the hash and skips uploading!
  * On `pollOnce()` (extracted package-private/public for deterministic unit testing):
    1. If `paused`, return.
    2. Read snapshot from `ClipboardGateway`; compute `currentHash`.
    3. If `currentHash.equals(lastLocalHash)` → return (unchanged).
    4. If `currentHash.equals(lastRemoteHash)` → set `lastLocalHash = currentHash; lastRemoteHash = null; return;` (echo suppressed).
    5. Validate byte length against `maxTextBytes` (`100 KB`) or `maxImageBytes` (`2 MB`); if exceeded, update `lastLocalHash = currentHash` (so the oversized item isn't warned repeatedly every 350ms) and emit warning callback.
    6. Push text/URL (`contentType` hinted as `"URL"` if `http://` or `https://` single-token, else `"TEXT"`) or upload PNG via `SyncApiClient`, updating `lastLocalHash = currentHash`. (If upload fails with transient error, leave `lastLocalHash` unchanged or skip cleanly without crashing scheduler).

### 2.4 Minimal STOMP 1.2 Codec & WebSocket Client (`ws/`)
* `StompFrameCodec` (`ws/StompFrameCodec.java`):
  * Pure utility encoding/decoding STOMP 1.2 text frames (`COMMAND\nheader:value\n\nbody\0`, escaping `\r`, `\n`, `\c`, `\\` in headers and trimming trailing `\0`).
  * Builds `CONNECT` (`accept-version:1.2`, `heart-beat:20000,0`, `Authorization:Bearer <token>`), `SUBSCRIBE` (`/user/queue/clips`, `/user/queue/updates`), `SEND` (`/app/device.heartbeat`), and `DISCONNECT`.
  * Parses incoming `CONNECTED`, `MESSAGE`, `ERROR`, and heartbeat `\n` pings cleanly, handling partial frames buffered in a `StringBuilder` until `\0`.
* `StompWebSocketClient` (`ws/StompWebSocketClient.java`):
  * Uses `HttpClient.newHttpClient().newWebSocketBuilder().buildAsync(...)` targeting `{ws|wss}://{host[:port]}/ws-clip`.
  * Sends STOMP `CONNECT`; upon `CONNECTED`, subscribes to `/user/queue/clips` & `/user/queue/updates` and starts a `20s` heartbeat sender.
  * Deserializes `MESSAGE` JSON payloads (`ClipPushMessage`) and invokes listener callbacks.
  * On close or non-auth error while active, schedules reconnect with bounded exponential backoff (`2s`, `4s`, `8s`, `16s`, max `30s`). On STOMP `ERROR` / HTTP `401` indicating invalid/revoked token, stops reconnecting and notifies `AgentController` (`onAuthRevoked`).

### 2.5 URL Opener, Tray UI & Orchestrator (`AgentController`, `TrayController`, `BrowserOpener`)
* `BrowserOpener` (`desktop/BrowserOpener.java`):
  * Validates `URI` has `http` or `https` scheme + non-blank host before invoking `Desktop.getDesktop().browse(uri)` (skipped cleanly in headless mode).
* `TrayController` (`desktop/TrayController.java`):
  * Safely wraps `java.awt.SystemTray`: generates a clean 16×16 / 32×32 PNG-style `BufferedImage` badge icon with `"CB"` monogram (no external binary icon file needed).
  * Builds `PopupMenu` with status label, `Pause Sync` (`CheckboxMenuItem`), `Auto-Copy Incoming` (`CheckboxMenuItem`), `Auto-Open URLs` (`CheckboxMenuItem`), `Open Web Vault`, `Pair Device...` (`JOptionPane`), `Unpair`, and `Exit`.
  * Falls back cleanly to a no-op controller when `GraphicsEnvironment.isHeadless() || !SystemTray.isSupported() || config.headless()`.
* `AgentController`:
  * Coordinates startup (loads credentials, optionally runs `--pair` / stdin pairing), refreshes preferences via `GET /api/v1/devices`, starts `StompWebSocketClient` + 350ms `ClipboardWatcher`, handles incoming clips (`autoCopyEnabled` → `clipboardWatcher.markRemoteCopied(...)` + `TrayController.notifyInfo(...)`; `autoOpenUrls` & `URL` → `browserOpener.openUrl(...)`), handles `401` token revocation cleanly, and registers a JVM shutdown hook.

### 2.6 Sensitive Content Guard & 5-Minute Privacy Pause (`clipboard/SensitiveContentFilter.java`)
* `SensitiveContentFilter` (`@NoArgsConstructor` / pure utility `detectSensitiveReason(String text)` → `Optional<String>`):
  * Evaluates trimmed clipboard text **before** `SyncApiClient.pushTextClip(...)` (returns human-readable reason category without including any raw secret text!):
    1. **`OTP / PIN`:** Single-line `^\d{4,8}$` (e.g. `482910`).
    2. **`Payment Card`:** Single-line `13`–`19` digits (allowing spaces/hyphens) that passes the **Luhn checksum** (`passesLuhn(digits)`).
    3. **`Private Key / Dev Secret`:** Matches `-----BEGIN [A-Z ]*PRIVATE KEY-----`, JWT (`eyJ[A-Za-z0-9_-]{8,}\.eyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}`), `Authorization: Bearer ...`, known tokens (`AKIA[0-9A-Z]{16}`, `ghp_[A-Za-z0-9]{20,}`, `github_pat_[A-Za-z0-9_]{20,}`, `sk-[A-Za-z0-9_-]{16,}`, `AIza[0-9A-Za-z_-]{20,}`, `xox[baprs]-[A-Za-z0-9-]{10,}`), inline credential URIs (`https?://[^/\s:]+:[^/\s@]+@`, `postgres(?:ql)?://[^/\s:]+:[^/\s@]+@`, `mongodb(?:\+srv)?://[^/\s:]+:[^/\s@]+@`), or `.env`/config secret assignments (`(?i)^(?:export\s+)?[A-Z0-9_]*(?:PASSWORD|PASSWD|SECRET|API_KEY|TOKEN|PIN)[A-Z0-9_]*\s*[:=]\s*\S+`).
    4. **`Password-like Token`:** Single-line, length `8..48`, contains **no whitespace**, does **not** start with `http://`/`https://`/`/`/`C:\`/`~\`, is **not** a camelCase/snake_case Java identifier (`^[a-zA-Z_][a-zA-Z0-9_]*$` or `com.pkg.Class` dotted identifier), and contains at least one special symbol (`!@#$%^&*_-+=?~`) AND either a digit or mixed case (e.g., `Bank@2026#`, `Hdfc$9912`, `Chetan#1998`).
* **`ClipboardWatcher` Integration & Timed Pause:**
  * Add `Clock` / `volatile Instant pauseUntil` and `pauseFor(Duration duration)` + `resumeSync()` helpers.
  * When `paused.get()` is `true` or `pauseUntil != null`: if `clock.instant().isBefore(pauseUntil)`, skip polling; once `clock.instant()` passes `pauseUntil`, clear `pauseUntil = null`, invoke `onAutoResumed` callback (refreshing Tray state + balloon), and resume seamlessly.
  * Before `apiClient.pushTextClip(...)`, call `SensitiveContentFilter.detectSensitiveReason(text)`: if present, set `lastLocalHash = currentHash` (never retry every 350ms), emit `"Skipped sensitive clipboard item (" + reason + ")"` via `warningNotifier`, and return without calling HTTP.
* **`TrayController` & `AgentController`:**
  * Add `"Pause Sync for 5 min"` `MenuItem` calling `actions.onPauseForMinutes(5)` and displaying `"ClipBridge — Paused (5m)"` while timed pause is active.

---

## 3. Verification Strategy
* **Unit Tests (`mvn -f clipbridge-desktop-agent/pom.xml test`):**
  * `HashUtilTest`: deterministic SHA-256 hex digest verification.
  * `CredentialsStoreTest`: JSON roundtrip & persistent `deviceUuid` on temp `Path`.
  * `StompFrameCodecTest`: encoding `CONNECT`/`SUBSCRIBE`/`SEND`/`DISCONNECT` and decoding `CONNECTED`, split/chunked `MESSAGE`, `ERROR`, and heartbeat frames.
  * `SensitiveContentFilterTest`: verifies OTPs (`482910`), Luhn-valid cards (`4111 1111 1111 1111`), everyday passwords (`Bank@2026#`), JWTs, `.env` `PASSWORD=`, and private keys are blocked, while URLs (`https://linkedin.com/jobs/view/123`), CLI commands (`mvn spring-boot:run`), normal prose, and Java class names (`ClipVaultService`) are allowed.
  * `ClipboardWatcherTest`: fake `ClipboardGateway` + fake `SyncApiClient` verifying 350ms deduplication (`lastLocalHash`), incoming remote echo prevention (`lastRemoteHash`), `100 KB` text limit, `2 MB` image limit, `Pause 5 min` auto-resume via injectable `Clock`, and `SensitiveContentFilter` zero-upload enforcement.
  * `BrowserOpenerTest`: validates `http`/`https` allowed and `file://`/`javascript:` rejected.
* **Fat JAR Packaging (`mvn -f clipbridge-desktop-agent/pom.xml package`):**
  * Verifies `maven-shade-plugin` produces executable `target/clipbridge-desktop-agent-0.1.0-SNAPSHOT.jar`.
