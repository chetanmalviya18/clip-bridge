# Feature Spec: Modern Workspace UI Redesign (`requirements.md`)

**Status:** Draft — Pending User Approval (SDD Stage 1 of 3)  
**Feature Directory:** `.specs/modern-ui/`  
**Branch:** `feat/modern-ui`

---

## 1. Goal & Scope

Replace the generic dark-slate (`slate-950` / `sky-500`) styling in **`clipbridge-web`** (`:5173`) with a **modern, clean, human-friendly productivity workspace UI** (daylight-first neutral canvas inspired by modern desktop/web workspaces like Linear, Notion, and Raycast, plus an optional Light/Dark theme switch) without altering any backend APIs, STOMP protocols, IndexedDB auth persistence, or Android Web Share Target behavior.

---

## 2. Functional & Visual Requirements

### FR-1: Centralized Design System & Typography (`index.html`, `src/index.css`)
* **FR-1.1 (Daylight-First Design Tokens):** Define semantic CSS custom properties in `src/index.css` (`--cb-bg`, `--cb-surface`, `--cb-surface-subtle`, `--cb-border`, `--cb-text`, `--cb-text-muted`, `--cb-accent`, semantic status colors) with crisp high-contrast light mode as the default (`#F8FAFC` / `#FAFAFA` workspace canvas, `#FFFFFF` elevated cards, `#0F172A` ink text, `#4F46E5` Indigo primary accent, soft `1px` borders, subtle shadows) and clean dark mode support (`data-theme="dark"` persisted in `localStorage`).
* **FR-1.2 (Modern Typography):** Load crisp UI + monospace web fonts (`Plus Jakarta Sans` + `JetBrains Mono` in `index.html` with reliable system fallbacks) and update `<meta name="theme-color">` and body styling so mobile PWA and desktop look cohesive.

### FR-2: Clean App Shell, Navigation & Device Status Bar (`App.tsx`)
* **FR-2.1 (Uncluttered Workspace Header):** Replace the heavy dark bar with a sticky, clean frosted header featuring the ClipBridge brand mark, live WebSocket status pill (`Live Sync` / `Connecting` / `Reconnecting`), quick online device count indicator on the **Devices** button, a Light/Dark theme toggle button, and compact user account menu / **Sign Out**.
* **FR-2.2 (Focused Layout & Toast Notifications):** Keep a comfortable reading width (`max-w-4xl`), clean visual hierarchy between **Compose**, **Filter & Search**, and **Saved Vault** items, and gentle dismissible banners for Share Target sync confirmations and errors.

### FR-3: Welcoming Split-Layout Auth & Pairing Screen (`AuthScreen.tsx`)
* **FR-3.1 (Human-Friendly Onboarding):** Replace the generic centered box with a clean, balanced workspace login card (with clear segmented tabs for **Sign In**, **Create Account**, and **Pair with 6-Digit Code**, friendly field hints, crisp focus rings, accessible labels, and optional brief value-prop highlights on desktop viewports without clutter).

### FR-4: Intuitive Composer & Vault Controls (`QuickSendBar.tsx`, `VaultFilters.tsx`)
* **FR-4.1 (Frictionless Quick Composer):** Clean white composer card supporting `Ctrl+Enter` / `Cmd+Enter` submit, paste-to-upload screenshots (`Ctrl+V`), clear target device selector pill, drag-and-drop or file-picker screenshot upload button, and a 1-click **"Read Clipboard"** button (reads clipboard via `navigator.clipboard.readText()` on user gesture cleanly for mobile/desktop!).
* **FR-4.2 (Pill Tabs, Search & Overdue Callout):** Sleek pill filter bar (`All`, `Unopened`, `Overdue >24h` with subtle amber/rose count badge, `Code & Cmd`, `Applied`, `Archived`), clean search input with icon + keyboard clear, and an actionable overdue link banner that feels calm rather than alarming.

### FR-5: Scannable Action Cards & Devices Modal (`LiveClipFeed.tsx`, `DevicesModal.tsx`)
* **FR-5.1 (Readable Rich Cards):** Design each clip card with clear visual rhythm:
  * Subtle top metadata row: type icon + pill (`Link`, `Command`, `Code`, `Screenshot`, `Note`), lifecycle status pill (`Unopened`, `Opened`, `Applied`, `Archived`), source device name, relative/formatted timestamp, and discreet pin badge.
  * Rich link preview box (favicon, page title, short description, clean domain hostname, and tag chips like `Job`).
  * Crisp syntax-friendly monospace block for code/commands and clean thumbnail frame with click-to-expand / zoom for screenshots.
  * Uncluttered action toolbar (**Copy**, **Open Link**, **Mark Applied**, **Archive/Restore**, **Pin**, **Delete** with clear icon+label buttons and hover states).
* **FR-5.2 (Clean Devices & Pairing Modal):** Crisp modal card with step-by-step **6-digit pairing code** display (large spaced digits + 1-click Copy Code + countdown timer), online green dot indicators per device, clear switch controls for **Auto-Copy** and **Auto-Open URLs**, and a safe **Revoke** confirmation/action.

---

## 3. Non-Functional & Compatibility Requirements
* **Zero API / Protocol Breakage:** Preserve all existing TypeScript contracts (`src/types/*`), `src/lib/apiClient.ts`, `src/lib/idbAuth.ts`, `src/lib/stompClient.ts`, and `public/sw.js` behavior.
* **Accessibility:** Maintain semantic `<header>`, `<main>`, `<nav>`/`role="tablist"`, keyboard-focusable buttons/inputs (`focus-visible`), and WCAG AA contrast ratios across both Light and Dark themes.
* **Verification:** `npm --prefix clipbridge-web run build` (`tsc -b && vite build`) passes cleanly with zero errors.
