# Feature Spec: Desktop Java 21 SystemTray Agent (`tasks.md`)

**Status:** Completed — All Tasks Done (Ready for Live Testing)  
**Based On:** [requirements.md](file:///d:/My-Projects/Java%20Full%20STack/ClipBridge/.specs/desktop-agent/requirements.md) & [design.md](file:///d:/My-Projects/Java%20Full%20STack/ClipBridge/.specs/desktop-agent/design.md)  
**Execution Rule:** Execute **one** `[TASK-X.Y]` per step unless `auto` / `run all` / `/goal` is requested. Remember to commit after completing each task.

---

## Tasks

- [x] [TASK-1.1] Implement configuration, local credentials store, SHA-256 hashing & REST client in `clipbridge-desktop-agent`: CLI argument parsing in `AgentConfig`, `AgentCredentials`, `CredentialsStore` (`~/.clipbridge/credentials.json` + persistent `deviceUuid`), `HashUtil`, and `SyncApiClient` (`pairDevice`, `listDevices`, `updatePreferences`, `pushTextClip`, `uploadPngClip` multipart) + DTOs, with unit tests (`mvn test`).
- [x] [TASK-1.2] Implement 350ms clipboard watcher & minimal STOMP 1.2 WebSocket client in `clipbridge-desktop-agent`: `ClipboardGateway` / `SystemClipboardGateway`, `ClipboardSnapshot`, `ClipboardWatcher` (`100 KB` text / `2 MB` PNG limits, `lastLocalHash`/`lastRemoteHash` echo prevention, pause flag), `StompFrameCodec`, and `StompWebSocketClient` (JDK 21 `WebSocket`, `/ws-clip`, `20s` heartbeat, reconnect backoff, auth-revocation callback), with unit tests (`mvn test`).
- [x] [TASK-1.3] Implement OS SystemTray UI, URL opener & daemon orchestrator in `clipbridge-desktop-agent`: `BrowserOpener` (`http`/`https` guard), `TrayController` (generated monogram icon, `Pause Sync` / `Auto-Copy` / `Auto-Open` checkboxes, `Pair Device...` dialog, headless fallback), `AgentController`, and `Main`, verified with unit tests and `mvn package` shaded JAR build.
- [x] [TASK-1.4] Implement `SensitiveContentFilter` (OTPs/PINs, Luhn-checked payment cards, password-like tokens, JWTs/private keys/`.env` secrets) and timed 5-minute privacy pause (`ClipboardWatcher` `Clock`/`pauseUntil`, `TrayController` `"Pause Sync for 5 min"` menu item & `Paused (5m)` status, `AgentController` wiring) in `clipbridge-desktop-agent`, with unit tests (`mvn test` + `mvn package`).
