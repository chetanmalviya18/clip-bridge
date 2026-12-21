# Design Spec: Natural Workbench UI Redesign (`design.md`)

**Status:** Draft — Pending User Approval (SDD Stage 2 of 3)  
**Feature Directory:** `.specs/natural-ui/`  
**Implements:** [requirements.md](requirements.md)

---

## 1. Visual System & Tokens

### 1.1 Typography (`index.html`, `src/index.css`)
* Remove external Google Fonts (`Plus Jakarta Sans`, `JetBrains Mono`) links from `clipbridge-web/index.html`.
* UI Sans Stack: `-apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, "Helvetica Neue", Arial, sans-serif`
* Technical Mono Stack: `ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace`
* Monospace is used intentionally for section eyebrows (`11px`, uppercase, `0.1em` tracking), STOMP status badges, 6-digit pairing codes, code/command blocks, domains, and timestamps.

### 1.2 Original ClipBridge Color Palette (`src/index.css`, `src/lib/theme.ts`)
No Kairo colors are reused. ClipBridge uses **Warm Studio Paper** (light default) paired with an anchored **Ink Charcoal** sidebar and **Cobalt Steel** accents:

| Token | Light ("Warm Studio Paper") | Dark ("Graphite Bench") | Usage |
|---|---|---|---|
| `--cb-bg` | `#F5F4EF` | `#111215` | Main workspace & form canvas |
| `--cb-surface` | `#FFFFFF` | `#18191D` | Cards, panels, inputs |
| `--cb-surface-subtle` | `#ECEAE2` | `#202228` | Code blocks, link previews, toolbar insets |
| `--cb-sidebar-bg` | `#18191D` | `#0D0E11` | Persistent left navigation rail & auth story panel |
| `--cb-sidebar-border` | `#272930` | `#22242B` | Sidebar dividers |
| `--cb-border` | `#DFDDD4` | `#292B33` | Hairline component borders |
| `--cb-border-strong` | `#C7C4B8` | `#393C47` | Input & interactive button borders |
| `--cb-text` | `#18191D` | `#F2F1EC` | Primary headings & body copy |
| `--cb-text-muted` | `#52555E` | `#A1A4AE` | Descriptions & secondary labels |
| `--cb-text-faint` | `#747782` | `#767985` | Timestamps & field hints |
| `--cb-accent` | `#1D4ED8` | `#3B82F6` | Primary action fill |
| `--cb-accent-hover` | `#1E40AF` | `#60A5FA` | Primary action hover |
| `--cb-accent-text` | `#1E40AF` | `#93C5FD` | Text links, domains, active accents |
| `--cb-accent-soft` | `rgba(29, 78, 216, 0.08)` | `rgba(59, 130, 246, 0.14)` | Subtle selection tint & focus rings |
| `--cb-warning` / `-soft` | `#B45309` / `rgba(180, 83, 9, 0.08)` | `#F59E0B` / `rgba(245, 158, 11, 0.12)` | Overdue >24h alerts only |
| `--cb-success` / `-soft` | `#15803D` / `rgba(21, 128, 61, 0.08)` | `#4ADE80` / `rgba(74, 222, 128, 0.12)` | Live Sync dot, Online device, Applied |
| `--cb-danger` / `-soft` | `#B91C1C` / `rgba(185, 28, 28, 0.07)` | `#F87171` / `rgba(248, 113, 113, 0.12)` | Error banners & Revoke/Delete hover |

* Update `<meta name="theme-color">` in `index.html` and `src/lib/theme.ts` to `#F5F4EF` (light) / `#111215` (dark).

### 1.3 Geometry & Surface Discipline
* Radii tightened across the app: `6px` for inputs/buttons/tags, `8px` for cards/panels, `999px` reserved strictly for status dots & the compact live indicator pill.
* Flat hairline borders (`1px solid var(--cb-border)`) replace blurred `shadow-md` / `rounded-2xl` floating containers.

---

## 2. Layout & Component Design

### 2.1 Shared Brand Mark (`src/components/ClipBridgeMark.tsx`)
* Clean inline geometric SVG clipboard-link mark paired with **`ClipBridge`** wordmark and optional subtle mono subtitle (`WORKSPACE`, `SYNC`, `DEVICES`) supporting `light` (dark ink) and `dark` (off-white ink on sidebar/auth story).

### 2.2 Split Editorial Onboarding (`src/components/AuthScreen.tsx`)
* **Two-column desktop layout (`lg:grid-cols-[1.08fr_0.92fr]`, full `min-h-screen`):**
  * **Left Story Panel (`bg-[var(--cb-sidebar-bg)] text-[#F2F1EC]`):**
    * `<ClipBridgeMark theme="dark" subtitle="SYNC WORKSPACE" />`
    * Mono eyebrow (`CROSS-DEVICE CLIPBOARD`), crisp tight-tracked headline (`Keep links, snippets, and screenshots within reach.`), concise 1-sentence subtitle.
    * Kairo-inspired minimal 3-step hairline horizontal strip (`01 Capture` · Desktop & Mobile / `02 Sync` · Live STOMP & Queue / `03 Vault` · Search & Follow-up) using plain monospace step numbers and subtle hairline dividers—no floating icon-box marketing checklist.
    * Subtle bottom footer (`ClipBridge · Personal & Developer Clipboard`).
  * **Right Form Canvas (`bg-[var(--cb-bg)]`, unboxed directly on canvas):**
    * Top-right theme switcher (`Sun` / `Moon`).
    * Mono eyebrow (`DEVICE ACCESS`), crisp `h2` (`Sign In` / `Create Account` / `Pair This Browser`), concise subtitle.
    * Clean bottom-bordered underline tabs (`Sign In` | `Register` | `Pair Code`) replacing rounded pill segments.
    * Crisp `6px`-radius bordered inputs (`cb-input`), inline **`Show` / `Hide`** toggle inside the Password field (`type="button"`), numeric spaced monospace input for 6-digit pairing codes, full-width primary submit button (`justify-between` label + `ArrowRight`), and clean validation error banner.

### 2.3 Persistent Workbench Shell (`src/App.tsx`)
* **Left Sidebar (`236px` fixed on `lg+`, slide-over drawer with backdrop on `<lg`):**
  * Top: `<ClipBridgeMark theme="dark" />`
  * Primary navigation (`VAULT` eyebrow): `All Clips`, `Unopened`, `Overdue >24h` (shows right-aligned numeric count when `overdueCount > 0`), `Code & Cmd`, `Applied`, `Archived`.
  * Secondary navigation (`MANAGEMENT` eyebrow): `Devices & Pairing` (switches active workspace view `activeView: 'vault' | 'devices'` and displays online/total count).
  * Active indicator: clean `5px` dot (`#60A5FA`) + subtle `rgba(255,255,255,0.08)` background.
  * Bottom pinned user card: `32px` initials square, truncated full name & email, quiet `Sign Out` button (`LogOut` icon).
* **Sticky Topbar (`min-h-[64px]`, hairline bottom border):**
  * Left: mobile hamburger button (`lg:hidden`), mono context eyebrow (`CLIPBRIDGE / VAULT` or `CLIPBRIDGE / DEVICES`), active section title (`h2`).
  * Right: crisp mono live status indicator (`<dot /> Live Sync` / `Connecting...` / `Reconnecting`), quick `Devices` button on `<lg`, and theme toggle (`Sun` / `Moon`).

### 2.4 Vault View (`QuickSendBar.tsx`, `VaultFilters.tsx`, `LiveClipFeed.tsx`)
* **Quick Dispatch Strip (`QuickSendBar.tsx`):**
  * Flat `cb-panel` (`8px` radius, hairline border). Top bar pairs `"Quick Dispatch"` title with device-target `<select>`, `"Paste & Send"` button (`handleReadClipboard`), and `"Screenshot"` file picker button.
  * Clean monospace-capable textarea (`Ctrl+Enter` / `Cmd+Enter`, image paste `Ctrl+V`, file drag-and-drop).
  * Bottom strip shows size limits / validation feedback and crisp `Push Clip` button with `Ctrl+↵` hint.
* **Filter & Search Bar (`VaultFilters.tsx`):**
  * Calm left-bordered overdue alert strip (`border-l-[3px] border-[var(--cb-warning)]`) when `overdueCount > 0` and not already viewing `OVERDUE`.
  * On `<lg` screens, horizontal scrollable underline filter tabs mirror sidebar views so small viewports keep full filter parity.
  * Clean search input + item count indicator (`N items`) on desktop above the stream.
* **Scannable Vault Feed (`LiveClipFeed.tsx`):**
  * Flat `cb-panel` cards (`8px` radius). Pinned items display a `3px` cobalt left accent edge (`border-l-[3px] border-l-[var(--cb-accent)]`) and a small mono `PINNED` label.
  * Top metadata line uses quiet monospace taxonomy (`LINK`, `COMMAND`, `CODE`, `SCREENSHOT`, `NOTE`) separated by middots (`·`) from lifecycle status (`Unopened` / `Opened` / `Applied` / `Archived`), source device (`from <Device>`), optional `Overdue >24h` copper tag, and right-aligned mono timestamp.
  * URL previews render inside a flat inset `--cb-surface-subtle` block with favicon, title, clamped description, domain link, and crisp hairline tags.
  * Code / Command / Note content uses a clean hairline `<pre>` block (with mono `language · N lines` strip when present); screenshots render via `AuthenticatedImage` with click-to-zoom modal.
  * Bottom hairline toolbar provides quiet icon+text actions (`Copy`, `Open Link`, `Mark Applied`, `Archive` / `Restore`, `Pin` / `Unpin`, right-aligned `Delete`).

### 2.5 Integrated Devices & Pairing View (`src/components/DevicesView.tsx`)
* Replaces the popup `DevicesModal` with a dedicated workspace view inside `App.tsx` (navigable via Sidebar **`Devices & Pairing`** or header button), preserving 100% of existing `deviceApi` calls and behavior cleanly:
  * **Section 1 — Pair a New Device:** Hairline card with `"Generate 6-Digit Code"` button; displays large tabular `482 915` code, countdown timer (`MM:SS`), `"Copy Code"`, and `"Copy Pair Link"`.
  * **Section 2 — Registered Devices:** Clean structured rows showing device icon, name, `"This device"` mono tag, Online/Offline status dot + `deviceType`, accessible `role="switch"` toggles (`Auto-copy incoming clips`, `Auto-open incoming URLs`), and quiet `Revoke` action.

---

## 3. Compatibility & Verification Plan
* Preserve all signatures/exports in `src/lib/*`, `src/types/*`, `public/sw.js`, and `vite.config.ts`.
* Verify full compilation and bundling via `npm --prefix clipbridge-web run build` (`tsc -b && vite build`).
