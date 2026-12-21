# Feature Spec: Stitch Hybrid UI Refinements (`requirements.md`)

**Status:** Draft — Pending User Approval (SDD Stage 1 of 3)  
**Feature Directory:** `.specs/stitch-hybrid-ui/`  
**Module:** `clipbridge-web`  
**Stitch Reference:** Project `3872083664308182012` (`ClipBridge Web Redesign`)

---

## 1. Goal & Scope

Refine `clipbridge-web` using **Option 2 (Hybrid)**: adopt the tighter structural density, toolbar ergonomics, card hierarchy, and mobile polish from the Stitch-generated `ClipBridge Web Redesign` (`projects/3872083664308182012`) while **keeping ClipBridge's own OS system typography and Warm Studio Paper / Charcoal Cobalt palette** so ClipBridge stays visually distinct from [kairo-api-gateway/frontend](https://github.com/chetanmalviya18/kairo-api-gateway/tree/main/frontend).

All backend endpoints, STOMP messaging, IndexedDB storage, and Web Share Target behavior remain unchanged.

---

## 2. Functional & Visual Requirements

### FR-1: Preserve Core Palette & Native Typography (`index.html`, `src/index.css`, `src/lib/theme.ts`)
* **FR-1.1:** Keep system sans-serif + `ui-monospace` font stacks (do not add external Google Fonts) and preserve the Light ("Warm Studio Paper", `#F5F4EF` / `#18191D` / `#1D4ED8`) and Dark ("Graphite Bench", `#111215` / `#18191D` / `#3B82F6`) themes.

### FR-2: Tighter Quick Dispatch Toolbar & Submit Clarity (`QuickSendBar.tsx`)
* **FR-2.1 (Compact Single-Row Controls):** Align the `TARGET` device selector pill on the left and `Screenshot` + `Paste & send` actions on the right on a single compact header strip inside Quick Dispatch.
* **FR-2.2 (Visible Text Submit + Drag/Drop Hint):** Keep the subtle drop/paste helper text (`Drop PNG, JPG, or WebP screenshot...`) alongside a clickable **`Push clip`** primary submit button and `Ctrl+Enter` shortcut hint so mouse, keyboard, and mobile users can all submit typed text cleanly.

### FR-3: Quieter Search Toolbar, Overdue Banner & Mobile Chips (`VaultFilters.tsx`, `App.tsx`)
* **FR-3.1 (Mobile Compact Bar & Scrollable Filter Chips):** On viewports `<lg`, show a compact `56px` mobile header (`Menu`, `ClipBridge`, `Live` badge, `Devices` quick jump, theme switch) and scrollable bordered filter chips (`All`, `Unopened`, `Overdue >24h` tinted copper, `Code & cmd`, `Applied`, `Archived`).
* **FR-3.2 (Calm Overdue Strip & Search Row):** Condense the overdue reminder into a slim copper-dot hairline strip (`N saved links are unopened past 24 hours` + inline `Review overdue` button) and align the search field with a crisp right-side `Showing X clips` monospace count.

### FR-4: Stitch-Caliber Card Hierarchy & Integrated Code Header (`LiveClipFeed.tsx`)
* **FR-4.1 (Header Line & Right-Aligned Tags):** Render card metadata on a single clean baseline (`Pin` glyph when pinned + uppercase type + status text + `from Device · time`) and move tag chips (`Job`, etc.) to the right end of the header row.
* **FR-4.2 (Inset Link Preview & Code Block Header):** Render URL previews cleanly inside the card without heavy box nesting, and place `language` + `N lines` inside a dedicated hairline top header bar of `<pre>` code/command blocks rather than floating pills above them. Display image mime/size metadata cleanly on the `IMAGE` card header and keep a crisp `Inspect` overlay on screenshot thumbnails.
* **FR-4.3 (Left/Right Split Action Baseline):** Render clean inline text+icon actions separated into primary/lifecycle actions on the left (`Copy`, `Open link`, `Mark applied`) and organization/destructive actions on the right (`Archive`/`Restore`, `Pin`/`Unpin`, `Delete`).

### FR-5: Devices & Auth Polish (`DevicesView.tsx`, `AuthScreen.tsx`)
* **FR-5.1 (`DevicesView.tsx`):** Show `X online · Y total` in the Registered Devices header, place the `DEVICE_TYPE` + `This device` + `ONLINE/OFFLINE` status inline cleanly, and align preference toggles + `Revoke` neatly per device row.
* **FR-5.2 (`AuthScreen.tsx`):** Add a clean bottom platform bar (`Windows · macOS · Linux · Web PWA` + honest `Device-scoped JWT · IndexedDB session` text, never claiming client-side E2EE) and allow dismissing inline auth error alerts.

---

## 3. Honesty & Verification Constraints
* Only bind real API fields (`overdueCount`, `online/total` devices, `totalElements`); never display hardcoded counts, fake agent version numbers, or unsupported `Copy image` buttons.
* Verify with `npm --prefix clipbridge-web run build` (`tsc -b && vite build`).
