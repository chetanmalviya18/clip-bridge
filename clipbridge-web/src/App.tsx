import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Laptop, LogOut, Moon, Sun, X } from 'lucide-react';
import { AuthScreen } from './components/AuthScreen';
import { DevicesModal } from './components/DevicesModal';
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

const CONNECTION_BADGE: Record<StompConnectionState, { label: string; dot: string }> = {
  connected: { label: 'Live Sync', dot: 'bg-emerald-500' },
  connecting: { label: 'Connecting...', dot: 'bg-amber-500' },
  disconnected: { label: 'Reconnecting', dot: 'bg-rose-500' },
};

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
  const [devicesOpen, setDevicesOpen] = useState(false);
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
    setDevicesOpen(false);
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
      <main className="min-h-screen flex items-center justify-center text-sm text-[var(--cb-text-muted)]">
        Loading ClipBridge workspace...
      </main>
    );
  }

  if (!session) {
    return <AuthScreen onAuthenticated={setSession} />;
  }

  const badge = CONNECTION_BADGE[wsState];

  return (
    <div className="min-h-screen">
      <header className="sticky top-0 z-30 border-b border-[var(--cb-border)] bg-[var(--cb-header-bg)] backdrop-blur-md">
        <div className="mx-auto flex max-w-4xl flex-wrap items-center justify-between gap-3 px-4 py-3 sm:px-6">
          <div className="flex items-center gap-3">
            <img src="/icon.svg" alt="ClipBridge" className="h-8 w-8 rounded-lg shadow-xs" />
            <div>
              <div className="flex items-center gap-2">
                <h1 className="text-base font-bold tracking-tight">ClipBridge</h1>
                <span className="inline-flex items-center gap-1.5 rounded-full border border-[var(--cb-border)] bg-[var(--cb-surface)] px-2.5 py-0.5 text-[11px] font-medium text-[var(--cb-text-muted)]">
                  <span className={`h-2 w-2 rounded-full ${badge.dot}`} />
                  {badge.label}
                </span>
              </div>
              <p className="hidden text-xs text-[var(--cb-text-faint)] sm:block">
                {session.user.fullName} &bull; {session.user.email}
              </p>
            </div>
          </div>

          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={() => setTheme((prev) => toggleTheme(prev))}
              aria-label={theme === 'dark' ? 'Switch to light mode' : 'Switch to dark mode'}
              title={theme === 'dark' ? 'Light mode' : 'Dark mode'}
              className="cb-btn-secondary inline-flex h-9 w-9 items-center justify-center rounded-xl cursor-pointer"
            >
              {theme === 'dark' ? <Sun className="h-4 w-4" /> : <Moon className="h-4 w-4" />}
            </button>

            <button
              type="button"
              onClick={() => setDevicesOpen(true)}
              className="cb-btn-secondary inline-flex items-center gap-2 rounded-xl px-3 py-2 text-xs font-semibold cursor-pointer"
            >
              <Laptop className="h-3.5 w-3.5 text-[var(--cb-accent-text)]" />
              <span>Devices</span>
              {devices.length > 0 && (
                <span className="rounded-full bg-[var(--cb-success-soft)] px-2 py-0.5 text-[10px] font-semibold text-[var(--cb-success-text)]">
                  {onlineDevicesCount} online
                </span>
              )}
            </button>

            <button
              type="button"
              onClick={() => void handleSignOut()}
              title="Sign Out"
              className="cb-btn-secondary inline-flex items-center gap-1.5 rounded-xl px-3 py-2 text-xs font-medium text-[var(--cb-text-muted)] hover:text-[var(--cb-text)] cursor-pointer"
            >
              <LogOut className="h-3.5 w-3.5" />
              <span className="hidden sm:inline">Sign Out</span>
            </button>
          </div>
        </div>
      </header>

      <main className="mx-auto max-w-4xl space-y-5 px-4 py-6 sm:px-6">
        {shareBanner && (
          <div className="flex items-center justify-between gap-3 rounded-xl border border-[var(--cb-accent-soft)] bg-[var(--cb-accent-soft)] px-4 py-2.5 text-xs font-medium text-[var(--cb-accent-text)]">
            <span>{shareBanner}</span>
            <button
              type="button"
              onClick={() => setShareBanner(null)}
              aria-label="Dismiss notification"
              className="rounded-md p-1 hover:bg-black/5 cursor-pointer"
            >
              <X className="h-3.5 w-3.5" />
            </button>
          </div>
        )}

        <QuickSendBar session={session} devices={devices} onSentClip={mergeClip} />

        <VaultFilters
          activeTab={activeTab}
          onTabChange={setActiveTab}
          searchQuery={searchQuery}
          onSearchChange={setSearchQuery}
          overdueCount={overdueCount}
        />

        {actionError && (
          <div
            role="alert"
            className="flex items-center justify-between gap-3 rounded-xl border border-[var(--cb-danger-border)] bg-[var(--cb-danger-soft)] px-4 py-2.5 text-xs font-medium text-[var(--cb-danger-text)]"
          >
            <span>{actionError}</span>
            <button
              type="button"
              onClick={() => setActionError(null)}
              aria-label="Dismiss error"
              className="rounded-md p-1 hover:bg-black/5 cursor-pointer"
            >
              <X className="h-3.5 w-3.5" />
            </button>
          </div>
        )}

        <div className="space-y-3">
          <div className="flex items-center justify-between">
            <h2 className="text-xs font-semibold uppercase tracking-wider text-[var(--cb-text-faint)]">
              Saved Vault
            </h2>
            <span className="text-xs font-medium text-[var(--cb-text-muted)]">
              {totalElements} {totalElements === 1 ? 'item' : 'items'}
            </span>
          </div>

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
            <div className="flex justify-center pt-2">
              <button
                type="button"
                disabled={loadingMore}
                onClick={() =>
                  void fetchVaultPage(session.deviceToken, activeTab, searchQuery, page + 1, true)
                }
                className="cb-btn-secondary rounded-xl px-5 py-2 text-xs font-semibold disabled:opacity-50 cursor-pointer"
              >
                {loadingMore ? 'Loading more...' : 'Load More'}
              </button>
            </div>
          )}
        </div>
      </main>

      {devicesOpen && (
        <DevicesModal
          session={session}
          onClose={() => {
            setDevicesOpen(false);
            deviceApi.listDevices(session.deviceToken).then(setDevices).catch(() => {});
          }}
          onCurrentDeviceRevoked={() => void handleSignOut()}
        />
      )}
    </div>
  );
}

export default App;
