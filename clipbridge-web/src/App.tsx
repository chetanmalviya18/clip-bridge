import { useCallback, useEffect, useMemo, useRef, useState, type ComponentType } from 'react';
import {
  Archive,
  CheckCircle2,
  Clock,
  Inbox,
  Laptop,
  Layers,
  LogOut,
  Menu,
  Moon,
  Sun,
  Terminal,
  X,
} from 'lucide-react';
import { AuthScreen } from './components/AuthScreen';
import { ClipBridgeMark } from './components/ClipBridgeMark';
import { DevicesView } from './components/DevicesView';
import { LiveClipFeed } from './components/LiveClipFeed';
import { QuickSendBar } from './components/QuickSendBar';
import { VaultFilters } from './components/VaultFilters';
import { clipApi, deviceApi, setUnauthorizedHandler } from './lib/apiClient';
import { clearAuthSession, loadAuthSession, saveApiBaseUrl } from './lib/idbAuth';
import { connectClipStomp, type StompConnectionState } from './lib/stompClient';
import { getInitialTheme, toggleTheme, type ThemeMode } from './lib/theme';
import type { AuthSession, DeviceResponse } from './types/auth';
import type {
  ClipQueryFilters,
  ClipStatus,
  ClipUpdateEvent,
  LiveClipItem,
  VaultTabKey,
} from './types/clip';

const PAGE_SIZE = 20;

type WorkspaceView = 'vault' | 'devices';

const CONNECTION_BADGE: Record<StompConnectionState, { label: string; dot: string }> = {
  connected: { label: 'Live sync', dot: 'bg-[var(--cb-success)]' },
  connecting: { label: 'Connecting', dot: 'bg-[var(--cb-warning)]' },
  disconnected: { label: 'Reconnecting', dot: 'bg-[var(--cb-danger)]' },
};

const VAULT_NAV_ITEMS: {
  key: VaultTabKey;
  label: string;
  heading: string;
  Icon: ComponentType<{ className?: string }>;
}[] = [
  { key: 'ALL', label: 'All clips', heading: 'All saved clips', Icon: Layers },
  { key: 'UNOPENED', label: 'Unopened', heading: 'Unopened queue', Icon: Inbox },
  { key: 'OVERDUE', label: 'Overdue >24h', heading: 'Overdue links (>24h)', Icon: Clock },
  { key: 'CODE_CMD', label: 'Code & cmd', heading: 'Code & commands', Icon: Terminal },
  { key: 'APPLIED', label: 'Applied', heading: 'Applied links', Icon: CheckCircle2 },
  { key: 'ARCHIVED', label: 'Archived', heading: 'Archived clips', Icon: Archive },
];

function sortVaultClips(items: LiveClipItem[]): LiveClipItem[] {
  return [...items].sort((a, b) => {
    const pinDiff = Number(Boolean(b.isPinned)) - Number(Boolean(a.isPinned));
    if (pinDiff !== 0) return pinDiff;
    return new Date(b.createdAt).getTime() - new Date(a.createdAt).getTime();
  });
}

function clipMatchesView(clip: LiveClipItem, tab: VaultTabKey, query: string): boolean {
  if (tab === 'UNOPENED' && clip.status !== 'UNOPENED') return false;
  if (tab === 'OVERDUE' && !clip.isOverdue) return false;
  if (tab === 'CODE_CMD' && clip.contentType !== 'CODE' && clip.contentType !== 'COMMAND') {
    return false;
  }
  if (tab === 'APPLIED' && clip.status !== 'APPLIED') return false;
  if (tab === 'ARCHIVED' && clip.status !== 'ARCHIVED') return false;

  const trimmed = query.trim().toLowerCase();
  if (!trimmed) return true;
  return (
    clip.rawContent.toLowerCase().includes(trimmed) ||
    (clip.metadata?.title ?? '').toLowerCase().includes(trimmed) ||
    (clip.metadata?.domain ?? '').toLowerCase().includes(trimmed)
  );
}

function buildFilterParams(tab: VaultTabKey, query: string, page: number): ClipQueryFilters {
  const base: ClipQueryFilters = {
    q: query.trim() || undefined,
    page,
    size: PAGE_SIZE,
  };
  switch (tab) {
    case 'UNOPENED':
      return { ...base, status: 'UNOPENED' };
    case 'OVERDUE':
      return { ...base, isOverdue: true };
    case 'APPLIED':
      return { ...base, status: 'APPLIED' };
    case 'ARCHIVED':
      return { ...base, status: 'ARCHIVED' };
    default:
      return base;
  }
}

export function App() {
  const [theme, setTheme] = useState<ThemeMode>(() => getInitialTheme());
  const [session, setSession] = useState<AuthSession | null>(null);
  const [hydrating, setHydrating] = useState(true);
  const [activeView, setActiveView] = useState<WorkspaceView>('vault');
  const [mobileMenuOpen, setMobileMenuOpen] = useState(false);
  const [devices, setDevices] = useState<DeviceResponse[]>([]);
  const [clips, setClips] = useState<LiveClipItem[]>([]);
  const [totalElements, setTotalElements] = useState(0);
  const [page, setPage] = useState(0);
  const [hasNext, setHasNext] = useState(false);
  const [loadingClips, setLoadingClips] = useState(false);
  const [loadingMore, setLoadingMore] = useState(false);
  const [busyClipUuid, setBusyClipUuid] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [activeTab, setActiveTab] = useState<VaultTabKey>('ALL');
  const [searchQuery, setSearchQuery] = useState('');
  const [overdueCount, setOverdueCount] = useState(0);
  const [wsState, setWsState] = useState<StompConnectionState>('disconnected');
  const [shareBanner, setShareBanner] = useState<string | null>(null);

  const activeTabRef = useRef(activeTab);
  const searchQueryRef = useRef(searchQuery);
  activeTabRef.current = activeTab;
  searchQueryRef.current = searchQuery;

  const deviceNamesByUuid = useMemo(() => {
    const map: Record<string, string> = {};
    for (const d of devices) {
      map[d.deviceUuid] = d.deviceName;
    }
    return map;
  }, [devices]);

  const onlineDevicesCount = useMemo(
    () => devices.filter((d) => d.online).length,
    [devices],
  );

  const handleSignOut = useCallback(async () => {
    setMobileMenuOpen(false);
    setActiveView('vault');
    setClips([]);
    setDevices([]);
    setTotalElements(0);
    setOverdueCount(0);
    setSession(null);
    await clearAuthSession();
  }, []);

  useEffect(() => {
    setUnauthorizedHandler(() => {
      void handleSignOut();
    });
    return () => setUnauthorizedHandler(null);
  }, [handleSignOut]);

  useEffect(() => {
    const params = new URLSearchParams(window.location.search);
    const shared = params.get('shared');
    if (shared) {
      if (shared === 'ok') setShareBanner('Shared item synced to your paired devices.');
      else if (shared === 'auth') setShareBanner('Please sign in or pair this device before sharing.');
      else setShareBanner('Could not sync shared item. Please try again.');
      params.delete('shared');
      const cleaned = params.toString();
      window.history.replaceState({}, '', `${window.location.pathname}${cleaned ? `?${cleaned}` : ''}`);
    }
  }, []);

  useEffect(() => {
    let active = true;
    loadAuthSession()
      .then(async (stored) => {
        if (stored) {
          await saveApiBaseUrl();
        }
        if (active) setSession(stored);
      })
      .finally(() => {
        if (active) setHydrating(false);
      });
    return () => {
      active = false;
    };
  }, []);

  const refreshOverdueCount = useCallback((token: string) => {
    clipApi
      .listClips(token, { isOverdue: true, page: 0, size: 1 })
      .then((res) => setOverdueCount(res.totalElements))
      .catch(() => {
        // Ignored
      });
  }, []);

  const fetchVaultPage = useCallback(
    async (token: string, tab: VaultTabKey, query: string, pageNum: number, append: boolean) => {
      if (append) setLoadingMore(true);
      else setLoadingClips(true);
      setActionError(null);

      try {
        if (tab === 'CODE_CMD') {
          const base = buildFilterParams(tab, query, pageNum);
          const [codeRes, cmdRes] = await Promise.all([
            clipApi.listClips(token, { ...base, type: 'CODE' }),
            clipApi.listClips(token, { ...base, type: 'COMMAND' }),
          ]);
          const merged = sortVaultClips([...codeRes.content, ...cmdRes.content]);
          setClips((prev) => {
            if (!append) return merged;
            const byId = new Map(prev.map((c) => [c.clipUuid, c]));
            merged.forEach((c) => byId.set(c.clipUuid, c));
            return sortVaultClips(Array.from(byId.values()));
          });
          setTotalElements(codeRes.totalElements + cmdRes.totalElements);
          setHasNext(codeRes.hasNext || cmdRes.hasNext);
          setPage(pageNum);
        } else {
          const res = await clipApi.listClips(token, buildFilterParams(tab, query, pageNum));
          setClips((prev) => {
            if (!append) return sortVaultClips(res.content);
            const byId = new Map(prev.map((c) => [c.clipUuid, c]));
            res.content.forEach((c) => byId.set(c.clipUuid, c));
            return sortVaultClips(Array.from(byId.values()));
          });
          setTotalElements(res.totalElements);
          setHasNext(res.hasNext);
          setPage(res.page);
        }
      } catch (err) {
        setActionError(err instanceof Error ? err.message : 'Failed to load clip vault');
      } finally {
        setLoadingClips(false);
        setLoadingMore(false);
      }
    },
    [],
  );

  const mergeClip = useCallback((incoming: LiveClipItem) => {
    const matches = clipMatchesView(incoming, activeTabRef.current, searchQueryRef.current);
    if (!matches) return;
    setClips((prev) => {
      if (prev.some((c) => c.clipUuid === incoming.clipUuid)) {
        return prev;
      }
      setTotalElements((count) => count + 1);
      return sortVaultClips([incoming, ...prev]);
    });
  }, []);

  const applyClipUpdate = useCallback(
    (update: ClipUpdateEvent) => {
      if (update.eventType === 'DELETED') {
        setClips((prev) => {
          const next = prev.filter((c) => c.clipUuid !== update.clipUuid);
          if (next.length !== prev.length) {
            setTotalElements((count) => Math.max(0, count - 1));
          }
          return next;
        });
        if (session) refreshOverdueCount(session.deviceToken);
        return;
      }

      setClips((prev) => {
        const updated = prev
          .map((c) =>
            c.clipUuid === update.clipUuid
              ? {
                  ...c,
                  status: update.status ?? c.status,
                  isPinned: update.isPinned ?? c.isPinned,
                  isOverdue: update.isOverdue ?? c.isOverdue,
                  openedAt: update.openedAt !== undefined ? update.openedAt : c.openedAt,
                  metadata: update.metadata ? { ...c.metadata, ...update.metadata } : c.metadata,
                }
              : c,
          )
          .filter((c) => clipMatchesView(c, activeTabRef.current, searchQueryRef.current));
        return sortVaultClips(updated);
      });

      if (session && (update.eventType === 'OVERDUE' || update.eventType === 'STATUS_UPDATED')) {
        refreshOverdueCount(session.deviceToken);
      }
    },
    [session, refreshOverdueCount],
  );

  useEffect(() => {
    if (!session) return;

    deviceApi
      .listDevices(session.deviceToken)
      .then(setDevices)
      .catch(() => {
        // Ignored; unauthorized handler signs out on 401
      });

    refreshOverdueCount(session.deviceToken);

    const disconnect = connectClipStomp({
      token: session.deviceToken,
      onClip: mergeClip,
      onUpdate: applyClipUpdate,
      onStateChange: setWsState,
    });

    return () => {
      disconnect();
    };
  }, [session, mergeClip, applyClipUpdate, refreshOverdueCount]);

  useEffect(() => {
    if (!session) return;
    void fetchVaultPage(session.deviceToken, activeTab, searchQuery, 0, false);
  }, [session, activeTab, searchQuery, fetchVaultPage]);

  async function handleChangeStatus(clipUuid: string, status: ClipStatus) {
    if (!session) return;
    setBusyClipUuid(clipUuid);
    setActionError(null);
    try {
      const updated = await clipApi.updateStatus(session.deviceToken, clipUuid, status);
      setClips((prev) =>
        sortVaultClips(
          prev
            .map((c) => (c.clipUuid === clipUuid ? { ...c, ...updated } : c))
            .filter((c) => clipMatchesView(c, activeTab, searchQuery)),
        ),
      );
      refreshOverdueCount(session.deviceToken);
    } catch (err) {
      setActionError(err instanceof Error ? err.message : 'Failed to update clip status');
    } finally {
      setBusyClipUuid(null);
    }
  }

  async function handleTogglePin(clipUuid: string, pinned: boolean) {
    if (!session) return;
    setBusyClipUuid(clipUuid);
    setActionError(null);
    try {
      const updated = await clipApi.updatePin(session.deviceToken, clipUuid, pinned);
      setClips((prev) =>
        sortVaultClips(prev.map((c) => (c.clipUuid === clipUuid ? { ...c, ...updated } : c))),
      );
    } catch (err) {
      setActionError(err instanceof Error ? err.message : 'Failed to update pin');
    } finally {
      setBusyClipUuid(null);
    }
  }

  async function handleDeleteClip(clipUuid: string) {
    if (!session) return;
    setBusyClipUuid(clipUuid);
    setActionError(null);
    try {
      await clipApi.deleteClip(session.deviceToken, clipUuid);
      setClips((prev) => prev.filter((c) => c.clipUuid !== clipUuid));
      setTotalElements((count) => Math.max(0, count - 1));
      refreshOverdueCount(session.deviceToken);
    } catch (err) {
      setActionError(err instanceof Error ? err.message : 'Failed to delete clip');
    } finally {
      setBusyClipUuid(null);
    }
  }

  if (hydrating) {
    return (
      <main className="flex min-h-screen items-center justify-center font-mono text-xs text-[var(--cb-text-muted)]">
        Loading ClipBridge workspace...
      </main>
    );
  }

  if (!session) {
    return <AuthScreen onAuthenticated={setSession} />;
  }

  const badge = CONNECTION_BADGE[wsState];
  const activeNavMeta = VAULT_NAV_ITEMS.find((item) => item.key === activeTab) ?? VAULT_NAV_ITEMS[0];
  const userInitials = (session.user.fullName || session.user.email || 'CB')
    .split(/\s+/)
    .slice(0, 2)
    .map((p) => p[0]?.toUpperCase() ?? '')
    .join('');

  function selectVaultTab(tab: VaultTabKey) {
    setActiveTab(tab);
    setActiveView('vault');
    setMobileMenuOpen(false);
  }

  const sidebarContent = (
    <div className="flex h-full flex-col px-4 py-5 text-[var(--cb-sidebar-text)]">
      <div className="flex items-center justify-between px-2 pb-6">
        <ClipBridgeMark theme="dark" subtitle="WORKSPACE" />
        <button
          type="button"
          onClick={() => setMobileMenuOpen(false)}
          aria-label="Close navigation menu"
          className="rounded p-1 text-[var(--cb-sidebar-muted)] hover:text-white lg:hidden cursor-pointer"
        >
          <X className="h-4 w-4" />
        </button>
      </div>

      <div className="space-y-6 overflow-y-auto">
        <div>
          <p className="px-2.5 font-mono text-[10px] font-semibold uppercase tracking-[0.12em] text-[var(--cb-sidebar-muted)]">
            Vault
          </p>
          <nav aria-label="Vault sections" className="mt-2 space-y-0.5">
            {VAULT_NAV_ITEMS.map(({ key, label, Icon }) => {
              const selected = activeView === 'vault' && activeTab === key;
              return (
                <button
                  key={key}
                  type="button"
                  onClick={() => selectVaultTab(key)}
                  className={`flex w-full items-center justify-between rounded-[6px] px-2.5 py-2 text-left text-[13px] font-medium transition cursor-pointer ${
                    selected
                      ? 'bg-white/10 text-white'
                      : 'text-[var(--cb-sidebar-muted)] hover:bg-white/[0.06] hover:text-white'
                  }`}
                >
                  <span className="inline-flex items-center gap-2.5">
                    <span
                      className={`h-1.5 w-1.5 rounded-full ${
                        selected ? 'bg-[#60A5FA]' : 'bg-transparent'
                      }`}
                    />
                    <Icon className="h-3.5 w-3.5" />
                    <span>{label}</span>
                  </span>
                  {key === 'OVERDUE' && overdueCount > 0 && (
                    <span className="rounded-[4px] bg-amber-500/20 px-1.5 py-0.5 font-mono text-[10px] font-semibold text-amber-300">
                      {overdueCount}
                    </span>
                  )}
                </button>
              );
            })}
          </nav>
        </div>

        <div>
          <p className="px-2.5 font-mono text-[10px] font-semibold uppercase tracking-[0.12em] text-[var(--cb-sidebar-muted)]">
            Devices
          </p>
          <nav aria-label="Device management" className="mt-2 space-y-0.5">
            <button
              type="button"
              onClick={() => {
                setActiveView('devices');
                setMobileMenuOpen(false);
              }}
              className={`flex w-full items-center justify-between rounded-[6px] px-2.5 py-2 text-left text-[13px] font-medium transition cursor-pointer ${
                activeView === 'devices'
                  ? 'bg-white/10 text-white'
                  : 'text-[var(--cb-sidebar-muted)] hover:bg-white/[0.06] hover:text-white'
              }`}
            >
              <span className="inline-flex items-center gap-2.5">
                <span
                  className={`h-1.5 w-1.5 rounded-full ${
                    activeView === 'devices' ? 'bg-[#60A5FA]' : 'bg-transparent'
                  }`}
                />
                <Laptop className="h-3.5 w-3.5" />
                <span>Devices &amp; pairing</span>
              </span>
              {devices.length > 0 && (
                <span className="font-mono text-[10px] text-[var(--cb-sidebar-muted)]">
                  {onlineDevicesCount}/{devices.length}
                </span>
              )}
            </button>
          </nav>
        </div>
      </div>

      <div className="mt-auto border-t border-[var(--cb-sidebar-border)] pt-4">
        <div className="flex items-center gap-2.5 px-1.5">
          <div className="flex h-8 w-8 shrink-0 items-center justify-center rounded-[6px] bg-[#272933] font-mono text-[11px] font-semibold text-[#93C5FD]">
            {userInitials || 'CB'}
          </div>
          <div className="min-w-0 flex-1">
            <p className="truncate text-xs font-semibold text-white">{session.user.fullName}</p>
            <p className="truncate font-mono text-[10px] text-[var(--cb-sidebar-muted)]">
              {session.user.email}
            </p>
          </div>
          <button
            type="button"
            onClick={() => void handleSignOut()}
            title="Sign out"
            aria-label="Sign out"
            className="rounded-[6px] p-1.5 text-[var(--cb-sidebar-muted)] transition hover:bg-white/10 hover:text-white cursor-pointer"
          >
            <LogOut className="h-3.5 w-3.5" />
          </button>
        </div>
      </div>
    </div>
  );

  return (
    <div className="min-h-screen lg:grid lg:grid-cols-[236px_minmax(0,1fr)]">
      {/* Desktop Fixed Sidebar */}
      <aside className="hidden border-r border-[var(--cb-sidebar-border)] bg-[var(--cb-sidebar-bg)] lg:sticky lg:top-0 lg:block lg:h-screen">
        {sidebarContent}
      </aside>

      {/* Mobile Drawer Sidebar */}
      {mobileMenuOpen && (
        <div className="fixed inset-0 z-50 flex lg:hidden">
          <div
            className="fixed inset-0 bg-black/50"
            onClick={() => setMobileMenuOpen(false)}
            aria-hidden="true"
          />
          <aside className="relative z-10 h-full w-64 border-r border-[var(--cb-sidebar-border)] bg-[var(--cb-sidebar-bg)]">
            {sidebarContent}
          </aside>
        </div>
      )}

      {/* Main Workspace */}
      <div className="flex min-w-0 flex-col bg-[var(--cb-bg)]">
        <header className="sticky top-0 z-30 flex min-h-[56px] items-center justify-between gap-3 border-b border-[var(--cb-border)] bg-[var(--cb-header-bg)] px-4 py-2.5 backdrop-blur-sm sm:px-8">
          <div className="flex min-w-0 items-center gap-3">
            <button
              type="button"
              onClick={() => setMobileMenuOpen(true)}
              aria-label="Open navigation menu"
              className="cb-btn-secondary inline-flex h-8 w-8 shrink-0 items-center justify-center lg:hidden cursor-pointer"
            >
              <Menu className="h-4 w-4" />
            </button>

            <span className="text-sm font-semibold tracking-[-0.02em] text-[var(--cb-text)] lg:hidden">
              ClipBridge
            </span>

            <div className="hidden min-w-0 items-baseline gap-3 lg:flex">
              <span className="cb-eyebrow">
                {activeView === 'devices' ? 'ClipBridge / Devices' : 'ClipBridge / Vault'}
              </span>
              <h1 className="truncate text-[17px] font-semibold tracking-[-0.025em] text-[var(--cb-text)]">
                {activeView === 'devices' ? 'Devices & Pairing' : activeNavMeta.heading}
              </h1>
            </div>
          </div>

          <div className="flex shrink-0 items-center gap-2">
            <span className="inline-flex items-center gap-1.5 rounded-full border border-[var(--cb-border)] bg-[var(--cb-surface)] px-2.5 py-1 font-mono text-[11px] text-[var(--cb-text-muted)]">
              <span className={`h-1.5 w-1.5 rounded-full ${badge.dot}`} />
              <span className="sm:hidden">
                {wsState === 'connected' ? 'Live' : badge.label}
              </span>
              <span className="hidden sm:inline">{badge.label}</span>
            </span>

            <button
              type="button"
              onClick={() => setActiveView((prev) => (prev === 'devices' ? 'vault' : 'devices'))}
              className="cb-btn-secondary inline-flex items-center gap-1.5 px-2.5 py-1.5 text-xs font-medium lg:hidden cursor-pointer"
            >
              <Laptop className="h-3.5 w-3.5" />
              <span>{activeView === 'devices' ? 'Vault' : 'Devices'}</span>
            </button>

            <button
              type="button"
              onClick={() => setTheme((prev) => toggleTheme(prev))}
              aria-label={theme === 'dark' ? 'Switch to light mode' : 'Switch to dark mode'}
              title={theme === 'dark' ? 'Light mode' : 'Dark mode'}
              className="cb-btn-secondary inline-flex h-8 w-8 items-center justify-center cursor-pointer"
            >
              {theme === 'dark' ? <Sun className="h-3.5 w-3.5" /> : <Moon className="h-3.5 w-3.5" />}
            </button>
          </div>
        </header>

        <main className="mx-auto w-full max-w-4xl flex-1 space-y-5 px-4 py-6 sm:px-8 sm:py-7">
          {shareBanner && (
            <div className="flex items-center justify-between gap-3 rounded-[6px] border border-[var(--cb-border-strong)] bg-[var(--cb-surface)] px-3.5 py-2.5 text-xs font-medium text-[var(--cb-text)]">
              <span>{shareBanner}</span>
              <button
                type="button"
                onClick={() => setShareBanner(null)}
                aria-label="Dismiss notification"
                className="rounded p-1 text-[var(--cb-text-muted)] hover:text-[var(--cb-text)] cursor-pointer"
              >
                <X className="h-3.5 w-3.5" />
              </button>
            </div>
          )}

          {activeView === 'devices' ? (
            <DevicesView
              session={session}
              onDevicesLoaded={setDevices}
              onCurrentDeviceRevoked={() => void handleSignOut()}
            />
          ) : (
            <div className="cb-view-enter space-y-5">
              <QuickSendBar session={session} devices={devices} onSentClip={mergeClip} />

              <VaultFilters
                activeTab={activeTab}
                onTabChange={selectVaultTab}
                searchQuery={searchQuery}
                onSearchChange={setSearchQuery}
                overdueCount={overdueCount}
                showingCount={clips.length}
                totalCount={totalElements}
              />

              {actionError && (
                <div
                  role="alert"
                  className="flex items-center justify-between gap-3 rounded-[6px] border border-[var(--cb-danger-border)] bg-[var(--cb-danger-soft)] px-3.5 py-2.5 text-xs font-medium text-[var(--cb-danger-text)]"
                >
                  <span>{actionError}</span>
                  <button
                    type="button"
                    onClick={() => setActionError(null)}
                    aria-label="Dismiss error"
                    className="rounded p-1 hover:bg-black/5 cursor-pointer"
                  >
                    <X className="h-3.5 w-3.5" />
                  </button>
                </div>
              )}

              <LiveClipFeed
                token={session.deviceToken}
                clips={clips}
                deviceNamesByUuid={deviceNamesByUuid}
                loading={loadingClips}
                busyClipUuid={busyClipUuid}
                onChangeStatus={handleChangeStatus}
                onTogglePin={handleTogglePin}
                onDeleteClip={handleDeleteClip}
              />

              {hasNext && (
                <div className="flex justify-center pt-1">
                  <button
                    type="button"
                    disabled={loadingMore}
                    onClick={() =>
                      void fetchVaultPage(session.deviceToken, activeTab, searchQuery, page + 1, true)
                    }
                    className="cb-btn-secondary px-5 py-2 text-xs font-semibold disabled:opacity-50 cursor-pointer"
                  >
                    {loadingMore ? 'Loading more...' : 'Load more clips'}
                  </button>
                </div>
              )}
            </div>
          )}
        </main>
      </div>
    </div>
  );
}

export default App;
