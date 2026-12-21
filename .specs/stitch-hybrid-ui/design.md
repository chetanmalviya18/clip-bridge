# Design Spec: Stitch Hybrid UI Refinements (`design.md`)

**Status:** Draft — Pending User Approval (SDD Stage 2 of 3)  
**Feature Directory:** `.specs/stitch-hybrid-ui/`  
**Implements:** [requirements.md](requirements.md)

---

## 1. Visual Token & Layout Alignment

* **Keep existing `index.html`, `src/index.css`, and `src/lib/theme.ts` tokens & native font stacks:**
  * Light: **Warm Studio Paper** (`#F5F4EF` canvas, `#FFFFFF` panels, `#ECEAE2` subtle inset, `#18191D` charcoal ink & sidebar, `#1D4ED8` cobalt accent, `#B45309` overdue copper, `#15803D` live/applied, `#B91C1C` destructive).
  * Dark: **Graphite Bench** (`#111215` canvas, `#18191D` panels, `#202228` subtle inset, `#F2F1EC` text, `#3B82F6` / `#60A5FA` steel blue accent).
  * Radii tightened to `6px` across cards/panels/buttons/inputs for crisp Stitch geometry (`cb-panel` adjusted to `6px`).

---

## 2. Component Refinements

### 2.1 Topbar & Responsive Shell (`App.tsx`)
* **Desktop Topbar:** Align mono breadcrumb (`CLIPBRIDGE / VAULT` or `CLIPBRIDGE / DEVICES`) inline with the active view title (`h1`) on a single compact header bar (`py-3.5`) alongside the `● Live sync` mono status badge and theme switcher.
* **Mobile Topbar (`<lg`):** Compact single-row header (`h-14`) with Drawer toggle, `ClipBridge`, compact `● Live` pill, `Devices` toggle, and theme switcher.
* **Sidebar (`236px`):** Keep clean Vault navigation + Devices & Pairing (`online/total` ratio) + bottom pinned user initials & Sign Out (no fabricated per-tab counts).

### 2.2 Quick Dispatch (`QuickSendBar.tsx`)
* **Top row:** `TARGET` mono uppercase label + device `<select>` on left; `Screenshot` and `Paste & send` quiet secondary buttons on right.
* **Input:** Multi-line textarea on subtle inset background (`bg-[var(--cb-surface-subtle)]`) preserving `Ctrl+Enter` / `Cmd+Enter` submit, paste-to-upload image (`Ctrl+V`), and drag-and-drop highlight.
* **Bottom row:** Drop-file/size hint or live feedback on left; keyboard hint (`Ctrl+↵`) + clickable **`Push clip`** primary button (`cb-btn-primary`) on right.

### 2.3 Filters, Overdue Callout & Mobile Chips (`VaultFilters.tsx`)
* **Overdue callout:** Slim `1px` copper-tinted hairline row with `8px` status dot, `N saved links are unopened past 24 hours.`, and inline `Review overdue` action button.
* **Mobile Filter Chips (`lg:hidden`):** Horizontally scrollable compact rounded-[6px] chips (`All`, `Unopened`, `Overdue >24h` tinted copper, `Code & cmd`, `Applied`, `Archived`) matching Stitch's mobile layout.
* **Search Toolbar:** Single horizontal row with search input (`flex-1`) and right-aligned monospace count (`Showing X clips` when `clips.length < totalCount` or `X clips` total).

### 2.4 Scannable Clip Feed (`LiveClipFeed.tsx`)
* **Header line:** Single mono line (`Pin` glyph if pinned + `URL · Status · from Device · relative/short time`) with right-aligned tag chips (`Job`, etc.) or image metadata (`PNG · size KB`).
* **Type-specific body layouts:**
  * **URL:** Clean 32×32 favicon tile on left + clickable title / clamped description / monospace domain link (`rawContent`) on right without heavy inner box nesting.
  * **COMMAND / CODE:** Unified bordered inset block (`rounded-[6px] border border-[var(--cb-border)] bg-[var(--cb-surface-subtle)]`) with top hairline bar (`language` left, `N lines` right) and scrollable `<pre><code>`. (When `language` and `lineCount` are absent on plain `COMMAND`/`CODE`, show fallback label `command` / `snippet` + computed line count cleanly!)
  * **TEXT:** Clean readable `max-w-prose` paragraph (`whitespace-pre-wrap break-words`) rather than trapping prose in a dark code box.
  * **IMAGE:** Clean bordered thumbnail with bottom-right `Inspect` overlay + full lightbox preview (`max-h-[75vh]`, header metadata + `Esc`/button close).
* **Left/Right Baseline Action Footer:** Borderless quiet inline buttons (`Copy`, `Open link`, `Mark applied` on left; `Archive`/`Restore`, `Pin`/`Unpin`, `Delete` on right).

### 2.5 Devices & Auth Refinements (`DevicesView.tsx`, `AuthScreen.tsx`)
* **`DevicesView.tsx`:** Display `X online · Y total` in Registered Devices header; inline `DEVICE_TYPE` chip + `This device` badge + `ONLINE / OFFLINE` dot; clean switch alignment + `Revoke`.
* **`AuthScreen.tsx`:** Keep honest `Device-scoped JWT · IndexedDB session` copy alongside `Windows · macOS · Linux · Web PWA` subtle platform footer and dismissible inline error alert.

---

## 3. Compatibility & Verification
* Keep all API calls (`apiClient.ts`), STOMP subscriptions (`stompClient.ts`), IndexedDB auth (`idbAuth.ts`), and `public/sw.js` intact.
* Run `npm --prefix clipbridge-web run build` (`tsc -b && vite build`).
