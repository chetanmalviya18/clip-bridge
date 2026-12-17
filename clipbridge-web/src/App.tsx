import { useCallback, useEffect, useState } from 'react';
import { AuthScreen } from './components/AuthScreen';
import { DevicesModal } from './components/DevicesModal';
import { LiveClipFeed } from './components/LiveClipFeed';
import { QuickSendBar } from './components/QuickSendBar';
import { deviceApi, setUnauthorizedHandler } from './lib/apiClient';
import { clearAuthSession, loadAuthSession } from './lib/idbAuth';
import { connectClipStomp, type StompConnectionState } from './lib/stompClient';
import type { AuthSession, DeviceResponse } from './types/auth';
import type { ClipUpdateEvent, LiveClipItem } from './types/clip';

const CONNECTION_BADGE: Record<StompConnectionState, { label: string; dot: string }> = {
  connected: { label: 'Live Sync', dot: 'bg-emerald-400' },
  connecting: { label: 'Connecting...', dot: 'bg-amber-400' },
  disconnected: { label: 'Reconnecting', dot: 'bg-rose-400' },
};

export function App() {
  const [session, setSession] = useState<AuthSession | null>(null);
  const [hydrating, setHydrating] = useState(true);
  const [devicesOpen, setDevicesOpen] = useState(false);
  const [devices, setDevices] = useState<DeviceResponse[]>([]);
  const [clips, setClips] = useState<LiveClipItem[]>([]);
  const [wsState, setWsState] = useState<StompConnectionState>('disconnected');
  const [shareBanner, setShareBanner] = useState<string | null>(null);

  const handleSignOut = useCallback(async () => {
    setDevicesOpen(false);
    setClips([]);
    setDevices([]);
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
      if (shared === 'ok') setShareBanner('Shared item synced to your paired devices!');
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
      .then((stored) => {
        if (active) setSession(stored);
      })
      .finally(() => {
        if (active) setHydrating(false);
      });
    return () => {
      active = false;
    };
  }, []);

  const mergeClip = useCallback((incoming: LiveClipItem) => {
    setClips((prev) => {
      if (prev.some((c) => c.clipUuid === incoming.clipUuid)) {
        return prev;
      }
      return [incoming, ...prev];
    });
  }, []);

  const applyClipUpdate = useCallback((update: ClipUpdateEvent) => {
    if (update.eventType === 'DELETED') {
      setClips((prev) => prev.filter((c) => c.clipUuid !== update.clipUuid));
      return;
    }
    setClips((prev) =>
      prev.map((c) =>
        c.clipUuid === update.clipUuid
          ? {
              ...c,
              status: update.status ?? c.status,
              isPinned: update.isPinned ?? c.isPinned,
              isOverdue: update.isOverdue ?? c.isOverdue,
              metadata: update.metadata ? { ...c.metadata, ...update.metadata } : c.metadata,
            }
          : c,
      ),
    );
  }, []);

  useEffect(() => {
    if (!session) return;

    deviceApi
      .listDevices(session.deviceToken)
      .then(setDevices)
      .catch(() => {
        // Ignored; unauthorized handler signs out on 401
      });

    const disconnect = connectClipStomp({
      token: session.deviceToken,
      onClip: mergeClip,
      onUpdate: applyClipUpdate,
      onStateChange: setWsState,
    });

    return () => {
      disconnect();
    };
  }, [session, mergeClip, applyClipUpdate]);

  if (hydrating) {
    return (
      <main className="min-h-screen flex items-center justify-center bg-slate-950 text-sm text-slate-400">
        Loading ClipBridge session...
      </main>
    );
  }

  if (!session) {
    return <AuthScreen onAuthenticated={setSession} />;
  }

  const badge = CONNECTION_BADGE[wsState];

  return (
    <div className="min-h-screen bg-slate-950 text-slate-100">
      <header className="border-b border-slate-800 bg-slate-900/70 backdrop-blur">
        <div className="mx-auto flex max-w-5xl flex-wrap items-center justify-between gap-4 px-4 py-3.5">
          <div className="flex items-center gap-3">
            <img src="/icon.svg" alt="ClipBridge" className="h-8 w-8 rounded-lg" />
            <div>
              <div className="flex items-center gap-2">
                <h1 className="text-base font-semibold text-white">ClipBridge</h1>
                <span className="inline-flex items-center gap-1.5 rounded-full border border-slate-700 bg-slate-950 px-2 py-0.5 text-[11px] text-slate-300">
                  <span className={`h-2 w-2 rounded-full ${badge.dot}`} />
                  {badge.label}
                </span>
              </div>
              <p className="text-xs text-slate-400">
                {session.user.fullName} &bull; {session.user.email}
              </p>
            </div>
          </div>

          <div className="flex items-center gap-2.5">
            <button
              type="button"
              onClick={() => setDevicesOpen(true)}
              className="rounded-xl border border-sky-500/40 bg-sky-500/10 px-3.5 py-2 text-xs font-semibold text-sky-300 hover:bg-sky-500/20 cursor-pointer"
            >
              Devices &amp; Pairing
            </button>
            <button
              type="button"
              onClick={() => void handleSignOut()}
              className="rounded-xl border border-slate-700 px-3.5 py-2 text-xs font-medium text-slate-300 hover:bg-slate-800 cursor-pointer"
            >
              Sign Out
            </button>
          </div>
        </div>
      </header>

      <main className="mx-auto max-w-5xl space-y-5 p-4 sm:p-6">
        {shareBanner && (
          <div className="flex items-center justify-between rounded-xl border border-sky-500/40 bg-sky-500/10 px-4 py-2.5 text-xs text-sky-200">
            <span>{shareBanner}</span>
            <button
              type="button"
              onClick={() => setShareBanner(null)}
              className="font-semibold text-sky-300 hover:underline cursor-pointer"
            >
              Dismiss
            </button>
          </div>
        )}

        <QuickSendBar session={session} devices={devices} onSentClip={mergeClip} />

        <div className="space-y-2">
          <h2 className="text-sm font-semibold text-slate-300">
            Live Session Feed ({clips.length})
          </h2>
          <LiveClipFeed token={session.deviceToken} clips={clips} />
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
