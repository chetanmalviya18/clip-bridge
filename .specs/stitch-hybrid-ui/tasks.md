# Implementation Plan: Stitch Hybrid UI Refinements (`tasks.md`)

**Status:** Completed  
**Feature Directory:** `.specs/stitch-hybrid-ui/`  
**Module:** `clipbridge-web`

---

## Tasks

- [x] **1. Tighten Surface Radius & Refine Topbar + Auth Footer**
  - Update `.cb-panel` radius to `6px` in `clipbridge-web/src/index.css`.
  - Refine `clipbridge-web/src/App.tsx` header to align `CLIPBRIDGE / VAULT` (or `DEVICES`) inline with the active heading on desktop, and render the compact mobile topbar (`ClipBridge`, live pill, quick `Devices` button, theme toggle).
  - Polish `clipbridge-web/src/components/AuthScreen.tsx` with a dismissible error banner and subtle bottom footer (`Windows · macOS · Linux · Web PWA` + `Device-scoped JWT · IndexedDB session`).
  - Run `npx --prefix clipbridge-web tsc --noEmit`.

- [x] **2. Refine Quick Dispatch Bar & Vault Filter Strip**
  - Update `clipbridge-web/src/components/QuickSendBar.tsx` with the compact single-row `TARGET` + `Screenshot` + `Paste & send` toolbar, inset textarea (`bg-[var(--cb-surface-subtle)]`), drop hint, `Ctrl+↵` hint, and explicit **`Push clip`** primary submit button.
  - Update `clipbridge-web/src/components/VaultFilters.tsx` with the slim copper-dot overdue reminder row, horizontally scrollable mobile filter chips (`lg:hidden`), search field, and right-aligned `Showing X of Y` / `X clips` counter.
  - Run `npx --prefix clipbridge-web tsc --noEmit`.

- [x] **3. Refine Scannable Clip Feed Cards & Devices View + Final Build**
  - Update `clipbridge-web/src/components/LiveClipFeed.tsx` with the single-line header (`Pin` glyph + type + status + source + time + right-aligned tags/image info), unboxed URL preview row, unified `<pre>` block with `language` + `N lines` top header bar, readable `TEXT` prose paragraphs, `Inspect` lightbox modal header, and left/right-split baseline actions.
  - Update `clipbridge-web/src/components/DevicesView.tsx` to display `X online · Y total` in the Registered Devices header and align device metadata and toggle rows cleanly.
  - Run `npm --prefix clipbridge-web run build` (`tsc -b && vite build`) and confirm zero errors.
