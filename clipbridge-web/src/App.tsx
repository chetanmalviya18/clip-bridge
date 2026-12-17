import { useCallback, useEffect, useState } from 'react';
import { AuthScreen } from './components/AuthScreen';
import { DevicesModal } from './components/DevicesModal';
import { setUnauthorizedHandler } from './lib/apiClient';
import { clearAuthSession, loadAuthSession } from './lib/idbAuth';
import type { AuthSession } from './types/auth';

export function App() {
  const [session, setSession] = useState<AuthSession | null>(null);
  const [hydrating, setHydrating] = useState(true);
  const [devicesOpen, setDevicesOpen] = useState(false);

  const handleSignOut = useCallback(async () => {
    setDevicesOpen(false);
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

  return (
    <div className="min-h-screen bg-slate-950 text-slate-100">
      <header className="border-b border-slate-800 bg-slate-900/70 backdrop-blur">
        <div className="mx-auto flex max-w-5xl flex-wrap items-center justify-between gap-4 px-4 py-3.5">
          <div className="flex items-center gap-3">
            <img src="/icon.svg" alt="ClipBridge" className="h-8 w-8 rounded-lg" />
            <div>
              <h1 className="text-base font-semibold text-white">ClipBridge</h1>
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

      <main className="mx-auto max-w-5xl p-4 sm:p-6">
        <div className="rounded-2xl border border-slate-800 bg-slate-900/60 p-6 sm:p-8">
          <span className="inline-block rounded-full bg-emerald-500/10 px-3 py-1 text-xs font-medium text-emerald-300">
            Authenticated &amp; Device Paired
          </span>
          <h2 className="mt-3 text-xl font-semibold text-white">
            Your browser device is connected
          </h2>
          <p className="mt-2 max-w-2xl text-sm text-slate-400">
            Device ID <code className="text-slate-200">{session.deviceUuid}</code> is registered and
            persisted in IndexedDB. Click <strong className="text-slate-200">Devices &amp; Pairing</strong>{' '}
            to generate a 6-digit code for your Android PWA or Windows Desktop Agent.
          </p>
          <div className="mt-5">
            <button
              type="button"
              onClick={() => setDevicesOpen(true)}
              className="rounded-xl bg-sky-500 px-4 py-2.5 text-sm font-semibold text-slate-950 hover:bg-sky-400 cursor-pointer"
            >
              Pair Another Device
            </button>
          </div>
        </div>
      </main>

      {devicesOpen && (
        <DevicesModal
          session={session}
          onClose={() => setDevicesOpen(false)}
          onCurrentDeviceRevoked={() => void handleSignOut()}
        />
      )}
    </div>
  );
}

export default App;
