# Feature Spec: Natural Workbench UI Redesign (`requirements.md`)

**Status:** Draft — Pending User Approval (SDD Stage 1 of 3)  
**Feature Directory:** `.specs/natural-ui/`  
**Module:** `clipbridge-web`

---

## 1. Goal & Scope

Redesign **`clipbridge-web`** so it feels like a **handcrafted, natural developer & productivity workbench**—drawing structural and craft lessons from [`kairo-api-gateway/frontend`](https://github.com/chetanmalviya18/kairo-api-gateway/tree/main/frontend) (quiet editorial layout, clear hierarchy, hairline borders, tight radii, honest typography, intentional sidebar/workspace shell) while **creating an original palette, typography, and layout tailored specifically for ClipBridge** (not copying Kairo's forest/cream palette or routes UI).

Zero backend APIs, STOMP protocols, IndexedDB persistence, or Web Share Target contracts will be altered.

---

## 2. Diagnosis: What Makes Current `clipbridge-web` Look "AI-Generated"

| AI-Template Pattern in Current `clipbridge-web` | Natural Workbench Replacement |
|---|---|
| Generic `#4F46E5` Indigo accent + `Plus Jakarta Sans` Google Font | Original **Warm Studio Stone & Graphite Ink / Cobalt Steel** palette with crisp **OS native UI + system monospace** typography (`index.html`, `index.css`) |
| Floating `max-w-4xl` single-column stack under a translucent blurred top header | True **2-column Desktop App Shell** (compact grounded left sidebar + sticky quiet workspace topbar + responsive mobile drawer/nav) |
| Login page with generic `"Workspace"` pill + 3 marketing bullet cards (`Laptop`, `Smartphone`, `CheckCircle2`) + glowing `cb-card-elevated` box | **50/50 split editorial Auth screen**: dark architectural side showing ClipBridge's real `01 Capture → 02 Sync → 03 Vault` flow + unboxed, sharp form directly on the paper canvas with password `Show/Hide` toggle |
| Soft drop-shadows and large `16px` (`rounded-2xl`) pill/bubble corners on every element | Crisp `1px` hairline borders, `6px–8px` radii, flat tonal depth (canvas vs card vs inset), and micro-motion only where meaningful |
| Multi-colored pastel badge soup (`sky`, `amber`, `indigo`, `emerald`, `rose`) competing on every clip card | Monospace metadata & single crisp status cue per item, clear content-first spacing, and quiet inline action controls |

---

## 3. Functional Requirements

### FR-1: Original Design System & Typography (`index.html`, `src/index.css`, `src/lib/theme.ts`)
* **FR-1.1 (Native Typography):** Remove generic external `Plus Jakarta Sans` / `JetBrains Mono` Google Fonts dependency and use crisp native system UI fonts paired with `ui-monospace, SFMono-Regular, Menlo, Consolas, monospace` for eyebrows, pairing codes, domains, code blocks, and timestamps.
* **FR-1.2 (Original Dual-Mode Palette):** Define custom CSS tokens for **Light ("Warm Stone Paper" `#F5F4EF` canvas, `#FFFFFF` surface, `#18191D` charcoal ink, `#1D4ED8` cobalt blue accent, `#B45309` muted copper warning)** and **Dark ("Graphite Bench" `#121316` canvas, `#1A1B20` surface, `#F2F1EC` text, `#60A5FA` steel accent)** with WCAG AA contrast and `data-theme` persistence.

### FR-2: Editorial 50/50 Auth & Pairing Screen (`AuthScreen.tsx`)
* **FR-2.1 (Architectural Left Story Panel):** On desktop viewports, present ClipBridge's identity cleanly on a grounded dark panel (`#18191D`), showing a concise 3-step `Capture → Sync → Vault` horizontal strip and calm value copy without generic icon-list cards.
* **FR-2.2 (Unboxed Crisp Form Panel):** Render **Sign In**, **Register**, and **Pair Code** tabs cleanly directly on the canvas with hairline underlines/segments, numeric 6-digit formatting for pairing codes, an inline `Show/Hide` toggle on password fields, full-width primary submit button, and crisp validation banners.

### FR-3: Anchored Workbench Shell & Navigation (`App.tsx`)
* **FR-3.1 (Persistent Sidebar + Mobile Navigation):** Provide a compact dark sidebar (`236px` on `md+`, collapsible drawer/header navigation on mobile) containing:
  * ClipBridge brand mark
  * Primary views & filter navigation (`All Clips`, `Unopened`, `Overdue >24h` with subtle numeric badge, `Code & Cmd`, `Applied`, `Archived`, plus **`Devices & Pairing`** as a dedicated workspace section)
  * Compact bottom user footer (initials badge, name, email, and Sign Out button)
* **FR-3.2 (Quiet Workspace Topbar):** Sticky topbar displaying context eyebrow (`CLIPBRIDGE / VAULT` or `CLIPBRIDGE / DEVICES`), active view heading, compact monospace STOMP status (`Live Sync` / `Connecting` / `Reconnecting`), and Light/Dark theme switch.

### FR-4: Focused Composer, Scannable Vault Feed & Devices View (`QuickSendBar.tsx`, `VaultFilters.tsx`, `LiveClipFeed.tsx`, `DevicesModal.tsx`)
* **FR-4.1 (Quiet Quick Dispatch Bar):** Preserve `Ctrl/Cmd+Enter` submit, `"Read Clipboard"`, target-device selector, screenshot upload button, drag-and-drop image upload, and paste-to-upload in a flat hairline workbench strip.
* **FR-4.2 (Structured Vault Stream):** Keep search input + overdue alert banner and render clips with restrained typography, link preview box, language/line metadata, monospace code/command surface, click-to-zoom screenshot viewer, and quiet action controls (`Copy`, `Open Link`, `Mark Applied`, `Archive/Restore`, `Pin`, `Delete`).
* **FR-4.3 (Devices & Pairing Workspace View):** Integrate device listing, online presence, 1-click **Generate 6-Digit Code** + copy code / copy pair link, **Auto-Copy** / **Auto-Open URLs** toggles, and **Revoke** cleanly inside the same workbench visual language (accessible directly from the sidebar or header).

---

## 4. Non-Functional Requirements
* **API & PWA Compatibility:** Zero breaking changes to `apiClient.ts`, `stompClient.ts`, `idbAuth.ts`, `public/sw.js`, or `config.ts`.
* **Verification:** `npm --prefix clipbridge-web run build` (`tsc -b && vite build`) passes cleanly with zero errors.
