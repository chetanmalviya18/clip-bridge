# Feature Spec: Auth & 6-Digit Device Pairing (`tasks.md`)

**Status:** Draft — Pending User Approval (SDD Stage 3 of 3)  
**Based On:** [requirements.md](file:///d:/My-Projects/Java%20Full%20STack/ClipBridge/.specs/auth-and-pairing/requirements.md) & [design.md](file:///d:/My-Projects/Java%20Full%20STack/ClipBridge/.specs/auth-and-pairing/design.md)  
**Execution Rule:** Execute **one** `[TASK-X.Y]` per step unless `auto` / `run all` / `/goal` is requested.

---

## Tasks

- [x] [TASK-1.1] Implement JWT security (`JwtProperties`, `ClipBridgePrincipal`, `JwtService`, `DeviceRevocationStore`, `JwtAuthenticationFilter`), custom HTTP error exceptions (`401`/`403`/`404`/`409`/`429`), and CORS/SecurityConfig in `device-sync-service` (`:8081`) with unit tests (`mvn test`).
- [x] [TASK-1.2] Implement user authentication (`User`, `UserRepository`, `AuthService`, `AuthController`, `POST /api/v1/auth/register`, `/login`, `GET /me`) in `device-sync-service` (`:8081`) with unit & MockMvc tests (`mvn test`).
- [x] [TASK-1.3] Implement 6-digit device pairing & management (`RegisteredDevice`, `RegisteredDeviceRepository`, `DevicePairingService`, `DeviceController`: `pairing-code`, rate-limited `pair`, `register-current`, `GET /devices`, `PATCH /preferences`, `DELETE` revocation) in `device-sync-service` (`:8081`) with unit & MockMvc tests (`mvn test`).
- [ ] [TASK-1.4] Implement cross-service stateless JWT + Redis `revoked:device` filter and CORS config in `clip-vault-service` (`:8082`) with MockMvc tests verifying `401` on revoked devices (`mvn test`).
- [ ] [TASK-1.5] Implement `clipbridge-web` IndexedDB auth store (`idbAuth.ts`), typed `apiClient.ts`, `AuthScreen` (Login, Register + auto device registration, Pair with 6-digit code + `?pair=` auto-fill), and `DevicesModal` (code countdown, copy link, preference toggles, revoke) and verify with `npm run build`.
