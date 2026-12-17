# Feature Spec: Modern Workspace UI Redesign (`design.md`)

**Status:** Draft — Pending User Approval (SDD Stage 2 of 3)  
**Based On:** [requirements.md](file:///d:/My-Projects/Java%20Full%20STack/ClipBridge/.specs/modern-ui/requirements.md)  
**Branch:** `feat/modern-ui`

---

## 1. Visual Language & Design System ("Paper & Ink" Workspace)

Instead of dark `slate-950` + neon `sky-500`, `clipbridge-web` uses a **daylight-first workspace palette** inspired by Linear Light, Notion, and Raycast, backed by CSS custom properties so users can toggle seamlessly between **Light Mode** (default) and a neutral **Charcoal Dark Mode** (`data-theme="dark"` persisted in `localStorage`).

### Color Tokens (`src/index.css`)

| Semantic Token | Light Mode (Default) | Charcoal Dark Mode (`data-theme="dark"`) | Purpose |
|---|---|---|---|
| `--cb-bg` | `#F6F7F9` | `#121316` | Main workspace canvas |
| `--cb-surface` | `#FFFFFF` | `#1A1C20` | Cards, composer, modals |
| `--cb-surface-subtle` | `#F1F3F6` | `#22252B` | Code wells, tab tracks, hover backgrounds |
| `--cb-border` | `#E4E7EC` | `#2B2F37` | Crisp `1px` structural borders |
| `--cb-text` | `#111827` | `#F3F4F6` | Primary headings & body text |
| `--cb-text-muted` | `#4B5563` | `#9CA3AF` | Metadata, device names, labels |
| `--cb-accent` | `#4F46E5` | `#6366F1` | Primary CTA buttons, active rings (Indigo) |
| `--cb-accent-hover` | `#4338CA` | `#818CF8` | Hover state for primary actions |
| `--cb-accent-soft` | `#EEF2FF` | `rgba(99, 102, 241, 0.16)` | Active tab/pill tints |

### Typography & Icons
* **UI Font:** `'Plus Jakarta Sans', -apple-system, BlinkMacSystemFont, 'Segoe UI', sans-serif`
* **Monospace Font:** `'JetBrains Mono', ui-monospace, SFMono-Regular, Menlo, monospace`
* **Icons:** `lucide-react` lightweight vector icons for crisp visual scanning (`Link2`, `Terminal`, `Code2`, `Image`, `FileText`, `Copy`, `Check`, `ExternalLink`, `Pin`, `Archive`, `Trash2`, `Search`, `Smartphone`, `Laptop`, `Sun`, `Moon`, `Send`, `ClipboardPaste`, `Clock`, `CheckCircle2`, `LogOut`, `X`).

---

## 2. Component Architecture (`clipbridge-web/src`)

### 2.1 Theme Engine & Root Styling (`index.html`, `src/index.css`, `src/lib/theme.ts`)
* `src/lib/theme.ts`: Manages `ThemeMode = 'light' | 'dark'`, reads `localStorage.getItem('clipbridge_theme')` (default `'light'`), sets `document.documentElement.dataset.theme`, and updates `<meta name="theme-color">` (`#F6F7F9` light / `#121316` dark).
* `index.html`: Loads `Plus Jakarta Sans` & `JetBrains Mono`, removes hardcoded `bg-slate-950 text-slate-100` so body inherits `--cb-bg` and `--cb-text`.

### 2.2 Workspace Auth Onboarding (`src/components/AuthScreen.tsx`)
* **Responsive Split Layout (`lg:grid-cols-2`):**
  * Left panel (desktop `lg+` only): Clean editorial value summary—ClipBridge mark, short headline (*"Move links, code, and screenshots across every screen—instantly."*), 3 concise capability rows (Desktop Tray + Privacy Guard, Phone Web Share Target, Offline Catch-Up Queue).
  * Right panel: Elevated white/charcoal card (`rounded-2xl border shadow-sm`) with segmented tab control (`Sign In`, `Register`, `Pair Code`), clean inputs with visible focus outlines, spaced 6-digit pairing input, and primary Indigo submit button.

### 2.3 Workspace Header & Orchestration (`src/App.tsx`)
* **Sticky Frosted Top Bar:** `backdrop-blur-md` header over `--cb-surface/85` with `1px` bottom border, `max-w-4xl` centered workspace container:
  * Left: ClipBridge logo + **Live Sync** status pill (soft Emerald dot when connected, Amber connecting, Rose reconnecting).
  * Right:
    * **Theme toggle** icon button (`Sun` / `Moon`)
    * **Devices** pill showing live online device count (e.g., `Devices • 2 online`)
    * User chip + **Sign Out** button (`LogOut` icon).
* Preserves all existing state (`session`, STOMP live merge/updates, `overdueCount`, `CODE_CMD` dual-fetch, `Load More` pagination) untouched.

### 2.4 Frictionless Quick Composer (`src/components/QuickSendBar.tsx`)
* Clean white card (`rounded-2xl border shadow-xs`) containing:
  * Top row: Composer label + optional target device selector (`All paired devices` / specific device), **"Paste Clipboard"** button (`ClipboardPaste`), and **"Image ≤ 2 MB"** button (`Image`).
  * Textarea supporting `Ctrl+Enter` / `Cmd+Enter` submit, `Ctrl+V` screenshot paste, and **drag-and-drop image upload** (highlights card border cleanly on `dragover`).
  * Bottom bar: inline status/limit hint + Indigo **Push Clip** button (`Send` icon + `Ctrl+Enter` hint).

### 2.5 Vault Filter Bar & Scannable Cards (`VaultFilters.tsx`, `LiveClipFeed.tsx`)
* **`VaultFilters.tsx`:**
  * Calm amber/rose reminder card when `overdueCount > 0` (`Clock` icon + *"X unopened links waiting >24h"* + **Review Overdue** button).
  * Horizontally scrollable clean segmented tabs (`All`, `Unopened`, `Overdue >24h`, `Code & Cmd`, `Applied`, `Archived`) + icon-prefixed search input (`Search`) with instant clear (`X`).
* **`LiveClipFeed.tsx`:**
  * Cards use crisp `--cb-surface` + subtle elevation and an Indigo left accent border when `isPinned` is true.
  * Clean metadata header: Type icon + chip (`Link`, `Command`, `Code`, `Screenshot`, `Text`), lifecycle status pill (`Unopened`, `Opened`, `Applied`, `Archived`), source device name, and timestamp.
  * Structured Link Preview card (`favicon`, title, 2-line description, clean domain + tag chips).
  * Crisp `JetBrains Mono` well (`--cb-surface-subtle`) for `CODE`/`COMMAND`/`TEXT`, and interactive screenshot thumbnail (`click` opens clean lightbox preview modal with `Esc` close).
  * Unified lightweight icon-plus-label action toolbar (**Copy**, **Open Link**, **Mark Applied**, **Archive / Restore**, **Pin / Unpin**, **Delete**).

### 2.6 Clean Devices & Pairing Modal (`src/components/DevicesModal.tsx`)
* Centered modal over subtle backdrop (`bg-black/35 backdrop-blur-xs`) with `Esc` / click-outside close.
* Top Pairing card with Indigo **Generate 6-Digit Code** action, spaced monospace digits (`482 915`), live `MM:SS` countdown pill, **Copy Code**, and **Copy Pair Link**.
* Registered Devices list displaying device-type icon (`Laptop` / `Smartphone`), live online green dot, accessible toggle switch buttons (`role="switch"`) for **Auto-copy incoming clips** and **Auto-open incoming URLs**, and subtle **Revoke** button.

---

## 3. Verification Strategy
* Install `lucide-react` in `clipbridge-web` (`npm --prefix clipbridge-web install lucide-react`).
* Run `npm --prefix clipbridge-web run build` (`tsc -b && vite build`) to guarantee zero TypeScript errors and clean CSS/bundle compilation.
* Verify visually in both **Light Mode** (default) and **Dark Mode** plus mobile responsive width (`375px` & desktop `1280px`).
