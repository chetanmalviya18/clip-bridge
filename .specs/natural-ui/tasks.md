# Implementation Plan: Natural Workbench UI Redesign (`tasks.md`)

**Status:** Completed  
**Feature Directory:** `.specs/natural-ui/`  
**Module:** `clipbridge-web`

---

## Tasks

- [x] **1. Design Tokens, Native Typography & Brand Mark**
  - Update `clipbridge-web/index.html` to remove Google Font requests and set `theme-color` to `#F5F4EF`.
  - Update `clipbridge-web/src/lib/theme.ts` theme-color values to `#F5F4EF` (light) and `#111215` (dark).
  - Rewrite `clipbridge-web/src/index.css` with **Warm Studio Paper** (light) and **Graphite Bench** (dark) CSS variables, native sans + monospace font stacks, hairline surface/input/button utilities (`.cb-panel`, `.cb-input`, `.cb-btn-primary`, `.cb-btn-quiet`, `.cb-eyebrow`), and sidebar/shell layout classes.
  - Create `clipbridge-web/src/components/ClipBridgeMark.tsx` with minimalist inline SVG emblem + wordmark + optional subtitle (`dark` and `light` modes).
  - Verify TypeScript compilation (`npx --prefix clipbridge-web tsc --noEmit`).

- [x] **2. Split Editorial Auth & Pairing Screen**
  - Redesign `clipbridge-web/src/components/AuthScreen.tsx` into a 50/50 split layout: dark ink left story panel (`01 Capture → 02 Sync → 03 Vault` minimal hairline flow) + unboxed right form canvas with underline tabs (`Sign In`, `Register`, `Pair Code`), `Show/Hide` password toggle, numeric 6-digit pairing input, and clean error banner.
  - Preserve URL `?pair=` auto-detection, device registration, IndexedDB auth save, and Light/Dark toggle.
  - Verify TypeScript compilation (`npx --prefix clipbridge-web tsc --noEmit`).

- [x] **3. Anchored Workbench Shell & Integrated Devices View**
  - Create `clipbridge-web/src/components/DevicesView.tsx` (replacing `DevicesModal.tsx`) with hairline Pairing Code generator/copy controls and Registered Devices toggles/revoke rows cleanly matching the workbench design; remove unused `DevicesModal.tsx`.
  - Refactor `clipbridge-web/src/App.tsx` into the 2-column workbench layout (persistent dark left sidebar with vault filter nav + `Devices & Pairing` + bottom user block; mobile slide-over drawer; sticky topbar with mono STOMP status dot and theme switch).
  - Verify TypeScript compilation (`npx --prefix clipbridge-web tsc --noEmit`).

- [x] **4. Quick Dispatch, Vault Filters, Scannable Clip Feed & Final Build Check**
  - Restyle `clipbridge-web/src/components/QuickSendBar.tsx` as a flat hairline dispatch panel preserving paste/drop screenshot upload, target selector, `"Paste & Send"`, and `Ctrl+Enter` submit.
  - Restyle `clipbridge-web/src/components/VaultFilters.tsx` with a calm copper-bordered overdue callout strip, responsive mobile underline tabs, search input, and item counter.
  - Restyle `clipbridge-web/src/components/LiveClipFeed.tsx` with hairline panels, restrained monospace metadata (`LINK`/`COMMAND`/`CODE`/`IMAGE`/`NOTE` + inline status text), cobalt left edge for pinned items, crisp code/preview surfaces, screenshot zoom dialog, and quiet bottom action buttons.
  - Run `npm --prefix clipbridge-web run build` (`tsc -b && vite build`) and confirm zero errors.
