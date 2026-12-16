# Feature Spec: Auth & 6-Digit Device Pairing (`design.md`)

**Status:** Draft — Pending User Approval (SDD Stage 2 of 3)  
**Based On:** [requirements.md](file:///d:/My-Projects/Java%20Full%20STack/ClipBridge/.specs/auth-and-pairing/requirements.md)  
**Branch:** `feat/auth-and-pairing`  

---

## 1. Architecture Overview

`device-sync-service` (`:8081`) owns user accounts (`users`), paired devices (`registered_devices`), JWT issuance, and Redis pairing/presence/revocation state.  
`clip-vault-service` (`:8082`) shares stateless JWT verification (`CLIPBRIDGE_JWT_SECRET`) and O(1) Redis revocation checks (`revoked:device:{deviceUuid}`) so revoked device tokens fail immediately across both microservices.  
`clipbridge-web` (`:5173`) stores auth/device credentials in **IndexedDB** (`clipbridge-db`) and provides Login, Register, 6-Digit Code Pairing (including `?pair=XXXXXX` auto-fill), and Device Management UI.

```text
[clipbridge-web :5173]
  ├── Register/Login ──────────► POST :8081/api/v1/auth/{register,login} ──► Postgres (users)
  ├── Auto-register browser ───► POST :8081/api/v1/devices/register-current ► Postgres (registered_devices)
  ├── Generate 6-digit code ───► POST :8081/api/v1/devices/pairing-code ────► Redis SETNX pair:{code} (300s)
  ├── Pair new device ─────────► POST :8081/api/v1/devices/pair ────────────► Redis GETDEL + pair:fail:{ip}
  └── Revoke device ───────────► DELETE :8081/api/v1/devices/{uuid} ────────► Redis SET revoked:device:{uuid}
                                                                                    │
[clip-vault-service :8082] ◄── JwtAuthenticationFilter checks revoked:device:{uuid} ┘
```

---

## 2. Backend Module Design (`device-sync-service :8081`)

### 2.1 Package Layout (`com.clipbridge.sync`)
* `common/`:
  * `ConflictException` (`409`), `UnauthorizedException` (`401`), `ForbiddenException` (`403`), `ResourceNotFoundException` (`404`), `TooManyRequestsException` (`429`)
  * Extend `GlobalExceptionHandler` to map each exception to `ApiErrorResponse`
* `security/`:
  * `JwtProperties` (`@ConfigurationProperties("clipbridge.jwt")`: `secret`, `userTokenExpirationMs = 604800000`, `deviceTokenExpirationMs = 2592000000`)
  * `ClipBridgePrincipal(Long userId, String email, String deviceUuid, String deviceType, String tokenType)`
  * `JwtService` — HMAC-SHA256 (`Keys.hmacShaKeyFor`), generates & validates `USER` and `DEVICE` tokens
  * `DeviceRevocationStore` — Redis helper for `revoked:device:{deviceUuid}` and `online:device:{deviceUuid}`
  * `JwtAuthenticationFilter` (`OncePerRequestFilter`) — parses `Authorization: Bearer <token>`, rejects revoked `deviceUuid`s (`401`), populates `SecurityContextHolder` with `ClipBridgePrincipal`
  * `SecurityConfig` — updates filter chain, configures CORS (`clipbridge.cors.allowed-origins`), adds JSON `401` `AuthenticationEntryPoint`, permits `/api/v1/auth/register`, `/api/v1/auth/login`, `/api/v1/devices/pair`, `/actuator/health`, `/swagger-ui/**`, `/v3/api-docs/**`
* `auth/`:
  * `User` entity (`id`, `email`, `passwordHash`, `fullName`, `createdAt`)
  * `UserRepository` (`findByEmailIgnoreCase`, `existsByEmailIgnoreCase`)
  * `AuthService` (`register`, `login`, `getCurrentUser`)
  * `AuthController` (`POST /api/v1/auth/register`, `POST /api/v1/auth/login`, `GET /api/v1/auth/me`)
  * DTOs: `RegisterRequest`, `LoginRequest`, `AuthResponse`, `UserSummary`
* `device/`:
  * `DeviceType` enum (`DESKTOP_AGENT`, `WEB_PWA`)
  * `RegisteredDevice` entity (`id`, `deviceUuid`, `userId`, `deviceName`, `deviceType`, `autoCopyEnabled`, `autoOpenUrls`, `lastSeenAt`, `createdAt`)
  * `RegisteredDeviceRepository` (`findByDeviceUuid`, `findAllByUserIdOrderByCreatedAtDesc`)
  * `DevicePairingService` — pairing code generation, IP-rate-limited pairing, self-registration, listing with Redis presence, preference updates, revocation
  * `DeviceController` (`/api/v1/devices/*`)
  * DTOs: `PairingCodeResponse`, `PairDeviceRequest`, `RegisterCurrentDeviceRequest`, `DeviceTokenResponse`, `DeviceResponse`, `DevicePreferencesRequest`

### 2.2 Pairing & Security Edge Cases
1. **Collision-Safe 6-Digit Generation:** Uses `SecureRandom.nextInt(1_000_000)` formatted `%06d` with Redis `setIfAbsent("pair:" + code, String.valueOf(userId), Duration.ofSeconds(300))`, retrying up to 5 times if a collision occurs.
2. **Atomic Single-Use Consumption & Brute-Force Guard:**
   * Check `pair:fail:{clientIp}` count before evaluating code; if `>= 5`, throw `TooManyRequestsException` (`429`).
   * Consume `pair:{code}` atomically via `opsForValue().getAndDelete(key)`.
   * On missing/expired code: increment `pair:fail:{clientIp}` (setting `60s` TTL when count == 1) and return `400 Bad Request`.
3. **Cross-User `deviceUuid` Hijack Guard:**
   * If `registered_devices` already has `deviceUuid` belonging to `existing.userId != targetUserId`, throw `ConflictException` (`409`).
   * If `existing.userId == targetUserId`, update `deviceName`, `deviceType`, and `lastSeenAt` cleanly (idempotent re-pair).
4. **Device Revocation:**
   * `DELETE /api/v1/devices/{deviceUuid}` checks `device.userId.equals(principal.userId())` (`403`/`404` otherwise), deletes the DB row, sets `revoked:device:{deviceUuid} -> "1"` (`TTL 30 days`), and deletes `online:device:{deviceUuid}`.

---

## 3. Cross-Service JWT & Revocation Design (`clip-vault-service :8082`)

* Add `com.clipbridge.vault.security`:
  * `JwtProperties`, `ClipBridgePrincipal`, `JwtService`, `DeviceRevocationStore`, `JwtAuthenticationFilter` (sharing exact token claim format and `revoked:device:{deviceUuid}` Redis key lookup).
* Update `SecurityConfig` in `:8082` to register `JwtAuthenticationFilter`, CORS (`clipbridge.cors.allowed-origins`), and JSON `401` entry point.
* Verify with MockMvc tests that a valid `DEVICE` JWT accesses protected routes while a token whose `deviceUuid` is marked in `DeviceRevocationStore` is rejected with `401 Unauthorized`.

---

## 4. Client Design (`clipbridge-web`)

### 4.1 IndexedDB Store (`src/lib/idbAuth.ts`)
* Database `clipbridge-db` (version 1), object store `auth` (key `"session"`).
* Stored shape:
  ```ts
  export interface AuthSession {
    accessToken: string;
    deviceToken: string | null;
    deviceUuid: string;
    user: { id: number; email: string; fullName: string; createdAt: string };
  }
  ```
* Persists a stable browser `deviceUuid` (`"device-uuid"` key in `auth` store, generated via `crypto.randomUUID()`).

### 4.2 API Client (`src/lib/apiClient.ts`)
* Typed wrappers for `/api/v1/auth/{register,login,me}` and `/api/v1/devices/{register-current,pairing-code,pair,preferences}` + `GET /api/v1/devices` + `DELETE /api/v1/devices/{deviceUuid}`.
* Automatically attaches `Authorization: Bearer ${session.deviceToken ?? session.accessToken}`.
* On `401` for an authenticated session, clears IndexedDB session and returns user to the Auth screen.

### 4.3 UI Components
* `src/components/AuthScreen.tsx`:
  * Tabs: **Sign In**, **Create Account**, and **Pair with 6-Digit Code**.
  * Reads `?pair=XXXXXX` from `window.location.search` on mount; if valid 6 digits, switches to the **Pair with 6-Digit Code** tab and pre-fills the code.
  * On Login/Register success, automatically invokes `register-current` (`deviceType: 'WEB_PWA'`, inferred browser name) so Device #1 is immediately paired.
* `src/components/DevicesModal.tsx`:
  * **Generate 6-Digit Code** panel with large readable digits, live `MM:SS` countdown timer, Copy Code button, and Copy Pairing Link (`${origin}/?pair=${code}`) button.
  * **Paired Devices List**: shows `deviceName`, `deviceType`, live `Online`/`Offline` dot, `autoCopyEnabled` & `autoOpenUrls` toggle switches (`PATCH`), and **Revoke** action (`DELETE`).
* `src/App.tsx`:
  * Hydrates IndexedDB session on startup, displays `AuthScreen` when signed out, and shows the authenticated workspace shell (header with user badge, current device name, **Devices & Pairing** button, **Sign Out**, and placeholder card ready for the upcoming Clipboard Feed feature).

---

## 5. Verification Strategy
* **`device-sync-service` (`:8081`):**
  * JUnit 5 + Mockito unit tests for `JwtService`, `AuthService` (BCrypt, lowercase normalization, duplicate email `409`), and `DevicePairingService` (6-digit code generation, single-use consume, 5-attempt IP rate limit `429`, cross-user hijack `409`, revocation).
  * `@SpringBootTest` MockMvc tests (with mocked `DeviceRevocationStore` / `StringRedisTemplate` as needed) verifying full auth/pairing HTTP contracts and `401` rejection for revoked tokens.
* **`clip-vault-service` (`:8082`):**
  * JUnit 5 + MockMvc tests verifying `JwtAuthenticationFilter` accepts valid tokens and rejects revoked `deviceUuid`s with `401 Unauthorized`.
* **`clipbridge-web` (`:5173`):**
  * `npm run build` (`tsc -b && vite build`) succeeds with zero TypeScript or Vite errors.
