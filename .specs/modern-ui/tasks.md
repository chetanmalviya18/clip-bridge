# Feature Spec: Modern Workspace UI Redesign (`tasks.md`)

**Status:** Completed — All Tasks Done (Ready for Visual Review & Merge)  
**Based On:** [requirements.md](file:///d:/My-Projects/Java%20Full%20STack/ClipBridge/.specs/modern-ui/requirements.md) & [design.md](file:///d:/My-Projects/Java%20Full%20STack/ClipBridge/.specs/modern-ui/design.md)  
**Execution Rule:** Execute **one** `[TASK-X.Y]` per step unless `auto` / `run all` / `/goal` is requested. Remember to commit after completing each task.

---

## Tasks

- [x] [TASK-1.1] Set up Paper & Ink design system in `clipbridge-web`: install `lucide-react`, update `index.html` (`Plus Jakarta Sans` & `JetBrains Mono` fonts, neutral canvas body), define Light & Charcoal Dark CSS variables in `src/index.css`, and add `src/lib/theme.ts` (`getInitialTheme`, `applyTheme`, `toggleTheme`), verified with `npm run build`.
- [x] [TASK-1.2] Redesign `src/components/AuthScreen.tsx`, `src/App.tsx`, and `src/components/QuickSendBar.tsx` using semantic design tokens and `lucide-react` icons (split workspace onboarding, sticky frosted header with live online badge & Light/Dark switch, and `Ctrl+Enter` + drag-and-drop image composer), verified with `npm run build`.
- [x] [TASK-1.3] Redesign `src/components/VaultFilters.tsx`, `src/components/LiveClipFeed.tsx`, and `src/components/DevicesModal.tsx` (calm overdue banner, icon search & pill filter tabs, scannable clip cards with click-to-zoom screenshot lightbox, and accessible `role="switch"` preferences in `DevicesModal`), verified with `npm run build`.
