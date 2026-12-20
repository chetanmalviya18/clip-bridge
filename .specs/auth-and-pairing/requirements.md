# Feature Spec: Auth & 6-Digit Device Pairing (`requirements.md`)

**Status:** Draft — Pending User Approval (SDD Stage 1 of 3)  
**Feature Directory:** `.specs/auth-and-pairing/`  
**Parent Spec:** [requirements.md](file:///d:/My-Projects/Java%20Full%20STack/ClipBridge/.specs/clipbridge/requirements.md)  

---

## 1. Goal & Scope

Implement end-to-end **User Authentication (Email + Password JWT)**, **Ephemeral 6-Digit Device Pairing**, **Device Preferences & Revocation** across `device-sync-service` (`:8081`) and `clip-vault-service` (`:8082`), and the **Auth & Device Management UI** in `clipbridge-web` (`:5173`, backed by `IndexedDB` token persistence).

Out of scope for this feature (covered in subsequent specs):
* STOMP WebSocket clip delivery & offline queues
* Clip ingestion, internal `/internal/clips/events` vault persistence, Jsoup enrichment, and 24h watchdog
* Desktop Java Agent UI/clipboard polling

---

## 2. Functional Requirements

### FR-1: User Registration & Login (`device-sync-service :8081`)
* **FR-1.1 (Registration):** `POST /api/v1/auth/register` accepts `{ email, password, fullName }`.
  * Validates non-blank `fullName` (`≤ 120` chars), valid email format (`≤ 255` chars), and password length (`≥ 8` chars).
  * Normalizes email via `trim().toLowerCase(Locale.ROOT)`.
  * Rejects duplicate emails (case-insensitive) with `409 Conflict`.
  * Hashes password with `BCryptPasswordEncoder` and persists user in `clipbridge_devices.users`.
  * Returns `201 Created` with `{ accessToken, user: { id, email, fullName, createdAt } }`.
* **FR-1.2 (Login):** `POST /api/v1/auth/login` accepts `{ email, password }`.
  * Normalizes email, verifies password against `password_hash`, and returns `200 OK` with `{ accessToken, user }`.
  * Invalid email or password returns `401 Unauthorized` with a generic message (`"Invalid email or password"`).
* **FR-1.3 (Current User):** `GET /api/v1/auth/me` (authenticated) returns the authenticated user's profile `{ id, email, fullName, createdAt }`.

**Acceptance Criteria:**
1. Registering `User@Example.com` and then attempting to register `user@example.com` returns `409 Conflict`.
2. Logging in with wrong password returns `401 Unauthorized` without leaking whether the email exists.

---

### FR-2: Ephemeral 6-Digit Device Pairing & Registration (`device-sync-service :8081`)
* **FR-2.1 (Generate 6-Digit Pairing Code):** `POST /api/v1/devices/pairing-code` (authenticated) generates a cryptographically random 6-digit numeric string (`000000`–`999999`, zero-padded via `SecureRandom`) and stores `pair:{code} -> {userId}` in Redis with a `300s` TTL. Returns `200 OK` with `{ pairingCode, expiresInSeconds: 300 }`.
* **FR-2.2 (Pair Device via Code):** `POST /api/v1/devices/pair` (public, IP rate-limited) accepts `{ pairingCode, deviceName, deviceType, deviceUuid }`.
  * Validates `pairingCode` matches `^\d{6}$`, `deviceType` is `DESKTOP_AGENT` or `WEB_PWA`, `deviceName` is non-blank (`≤ 100` chars), and `deviceUuid` is non-blank (`≤ 64` chars).
  * Atomically consumes `pair:{code}` via Redis `GETDEL` (single-use). If missing/expired, increments `pair:fail:{clientIp}` (`TTL 60s`) and returns `400 Bad Request` / `404 Not Found`.
  * If `pair:fail:{clientIp}` reaches `5` failed attempts within 60 seconds, subsequent `/pair` requests from that IP return `429 Too Many Requests`.
  * Upserts/inserts the device in `registered_devices` (preventing cross-user hijacking: if `deviceUuid` already belongs to a *different* `userId`, rejects with `409 Conflict`).
  * Issues a long-lived device-scoped JWT (`tokenType = DEVICE`, `userId`, `email`, `deviceUuid`, `deviceType`, 30-day expiry) and returns `200 OK` with `{ deviceToken, deviceUuid, userId, deviceName, deviceType }`.
* **FR-2.3 (Self-Register Current Logged-In Device):** `POST /api/v1/devices/register-current` (authenticated with `USER` or `DEVICE` JWT) registers/updates `{ deviceName, deviceType, deviceUuid }` for `jwt.userId` directly (without needing a 6-digit code) and returns `{ deviceToken, deviceUuid, userId, deviceName, deviceType }`.

**Acceptance Criteria:**
1. A generated 6-digit code pairs a device once and fails on a second attempt.
2. Six consecutive invalid pairing attempts from the same IP return `429 Too Many Requests`.
3. A `deviceUuid` already owned by User A cannot be claimed by User B via pairing (`409 Conflict`).

---

### FR-3: Device Listing, Preferences, Revocation & Cross-Service JWT Security (`:8081` & `:8082`)
* **FR-3.1 (List User Devices):** `GET /api/v1/devices` (authenticated) returns all `registered_devices` belonging strictly to `jwt.userId`, enriched with `online: boolean` by checking Redis `online:device:{deviceUuid}`.
* **FR-3.2 (Update Preferences):** `PATCH /api/v1/devices/{deviceUuid}/preferences` (authenticated) accepts `{ autoCopyEnabled, autoOpenUrls }`, verifies the device belongs to `jwt.userId` (`404`/`403` otherwise), updates PostgreSQL, and returns the updated `DeviceResponse`.
* **FR-3.3 (Revoke Device):** `DELETE /api/v1/devices/{deviceUuid}` (authenticated) verifies ownership (`device.userId == jwt.userId`), deletes the row from `registered_devices`, and writes `revoked:device:{deviceUuid} -> "1"` to Redis (`TTL 30 days`) + deletes `online:device:{deviceUuid}`. Returns `204 No Content`.
* **FR-3.4 (Shared Stateless JWT + Redis Revocation Filter):** Both `device-sync-service` (`:8081`) and `clip-vault-service` (`:8082`) shall validate Bearer JWTs signed with `CLIPBRIDGE_JWT_SECRET` and immediately reject (`401 Unauthorized`) any token whose `deviceUuid` claim is present in Redis `revoked:device:{deviceUuid}`.

**Acceptance Criteria:**
1. After User A revokes Device X via `DELETE /api/v1/devices/{deviceUuid}`, subsequent requests using Device X's `deviceToken` to **either** `:8081` or `:8082` return `401 Unauthorized`.
2. User B cannot view, update preferences for, or revoke User A's devices.

---

### FR-4: CORS Support (`:8081` & `:8082`)
* Both services shall configure CORS using `clipbridge.cors.allowed-origins` (default `http://localhost:5173`) allowing standard methods (`GET`, `POST`, `PATCH`, `DELETE`, `OPTIONS`) and `Authorization`, `Content-Type` headers.

---

### FR-5: Web PWA Auth & Device Pairing UI (`clipbridge-web`)
* **FR-5.1 (`IndexedDB` Auth Storage):** Persist `{ accessToken, deviceToken, deviceUuid, user }` in IndexedDB (`clipbridge-db`, store `auth`) so tokens survive page reloads and remain readable by the Service Worker in future features.
* **FR-5.2 (Auth Views):** Clean Login & Register screens with validation feedback and automatic `WEB_PWA` device registration (`POST /api/v1/devices/register-current`) upon login/register (using a persisted browser `deviceUuid`).
* **FR-5.3 (Pair via Code Entry):** Allow pairing a browser session using a 6-digit code (`POST /api/v1/devices/pair`) without email/password login, for quick device onboarding.
* **FR-5.4 (Devices & Pairing Modal/Panel):**
  * Button **"Pair New Device"** generating a 6-digit code with live 5-minute countdown timer and one-click copy.
  * Device list displaying `deviceName`, `deviceType`, live `Online`/`Offline` badge, `autoCopyEnabled` & `autoOpenUrls` toggle switches, and **Revoke** button (if current device is revoked, clears local IndexedDB session).

---

## 3. Non-Functional Requirements
* **Security:** Passwords hashed via BCrypt; JWT signing secret minimum 256-bit HMAC-SHA256; never trust client-supplied `userId`.
* **Verification:** Unit/MockMvc tests covering auth validation, BCrypt verification, pairing code generation/consumption, IP rate limiting, device revocation across `:8081` & `:8082`, and `npm run build` (`tsc -b && vite build`) for `clipbridge-web`.
