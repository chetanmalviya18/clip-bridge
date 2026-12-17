import { useEffect, useState, type FormEvent } from 'react';
import { ApiError, authApi, detectBrowserDeviceName, deviceApi } from '../lib/apiClient';
import { getOrCreateDeviceUuid, saveAuthSession } from '../lib/idbAuth';
import type { AuthSession } from '../types/auth';

type AuthMode = 'login' | 'register' | 'pair';

interface AuthScreenProps {
  onAuthenticated: (session: AuthSession) => void;
}

export function AuthScreen({ onAuthenticated }: AuthScreenProps) {
  const [mode, setMode] = useState<AuthMode>('login');
  const [fullName, setFullName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [pairingCode, setPairingCode] = useState('');
  const [deviceName, setDeviceName] = useState(() => detectBrowserDeviceName());
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});

  useEffect(() => {
    const params = new URLSearchParams(window.location.search);
    const codeParam = params.get('pair');
    if (codeParam && /^\d{6}$/.test(codeParam.trim())) {
      setMode('pair');
      setPairingCode(codeParam.trim());
      params.delete('pair');
      const cleaned = params.toString();
      const nextUrl = `${window.location.pathname}${cleaned ? `?${cleaned}` : ''}`;
      window.history.replaceState({}, '', nextUrl);
    }
  }, []);

  function switchMode(nextMode: AuthMode) {
    setMode(nextMode);
    setError(null);
    setFieldErrors({});
  }

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setSubmitting(true);
    setError(null);
    setFieldErrors({});

    try {
      const deviceUuid = await getOrCreateDeviceUuid();
      const normalizedDeviceName = deviceName.trim() || detectBrowserDeviceName();

      if (mode === 'pair') {
        const pairRes = await deviceApi.pairWithCode({
          pairingCode: pairingCode.trim(),
          deviceName: normalizedDeviceName,
          deviceType: 'WEB_PWA',
          deviceUuid,
        });
        const user = await authApi.me(pairRes.deviceToken);
        const session: AuthSession = {
          accessToken: null,
          deviceToken: pairRes.deviceToken,
          deviceUuid: pairRes.deviceUuid,
          user,
        };
        await saveAuthSession(session);
        onAuthenticated(session);
        return;
      }

      const authRes =
        mode === 'register'
          ? await authApi.register({ email: email.trim(), password, fullName: fullName.trim() })
          : await authApi.login({ email: email.trim(), password });

      const deviceRes = await deviceApi.registerCurrent(authRes.accessToken, {
        deviceName: normalizedDeviceName,
        deviceType: 'WEB_PWA',
        deviceUuid,
      });

      const session: AuthSession = {
        accessToken: authRes.accessToken,
        deviceToken: deviceRes.deviceToken,
        deviceUuid: deviceRes.deviceUuid,
        user: authRes.user,
      };
      await saveAuthSession(session);
      onAuthenticated(session);
    } catch (err) {
      if (err instanceof ApiError) {
        setError(err.message);
        setFieldErrors(err.validationErrors ?? {});
      } else {
        setError('Unable to reach ClipBridge server. Ensure device-sync-service is running.');
      }
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <main className="min-h-screen flex items-center justify-center bg-slate-950 p-4">
      <div className="w-full max-w-md rounded-2xl border border-slate-800 bg-slate-900/90 p-6 sm:p-8 shadow-2xl">
        <div className="flex items-center gap-3">
          <img src="/icon.svg" alt="ClipBridge" className="h-10 w-10 rounded-xl" />
          <div>
            <h1 className="text-xl font-semibold tracking-tight text-white">ClipBridge</h1>
            <p className="text-xs text-slate-400">Cross-device actionable clipboard</p>
          </div>
        </div>

        <div className="mt-6 grid grid-cols-3 rounded-xl bg-slate-950 p-1 text-xs font-medium">
          {(
            [
              ['login', 'Sign In'],
              ['register', 'Register'],
              ['pair', 'Pair Code'],
            ] as const
          ).map(([key, label]) => (
            <button
              key={key}
              type="button"
              onClick={() => switchMode(key)}
              className={`rounded-lg py-2 transition cursor-pointer ${
                mode === key
                  ? 'bg-sky-500 text-slate-950 font-semibold shadow'
                  : 'text-slate-400 hover:text-slate-200'
              }`}
            >
              {label}
            </button>
          ))}
        </div>

        {error && (
          <div className="mt-4 rounded-xl border border-rose-500/40 bg-rose-500/10 px-3.5 py-2.5 text-sm text-rose-200">
            {error}
          </div>
        )}

        <form onSubmit={handleSubmit} className="mt-5 space-y-4">
          {mode === 'register' && (
            <div>
              <label className="block text-xs font-medium text-slate-300" htmlFor="fullName">
                Full Name
              </label>
              <input
                id="fullName"
                type="text"
                required
                value={fullName}
                onChange={(e) => setFullName(e.target.value)}
                placeholder="Chetan Malviya"
                className="mt-1.5 w-full rounded-xl border border-slate-700 bg-slate-950 px-3.5 py-2.5 text-sm text-white placeholder-slate-500 focus:border-sky-400 focus:outline-none"
              />
              {fieldErrors.fullName && (
                <p className="mt-1 text-xs text-rose-400">{fieldErrors.fullName}</p>
              )}
            </div>
          )}

          {mode !== 'pair' ? (
            <>
              <div>
                <label className="block text-xs font-medium text-slate-300" htmlFor="email">
                  Email
                </label>
                <input
                  id="email"
                  type="email"
                  required
                  value={email}
                  onChange={(e) => setEmail(e.target.value)}
                  placeholder="you@example.com"
                  className="mt-1.5 w-full rounded-xl border border-slate-700 bg-slate-950 px-3.5 py-2.5 text-sm text-white placeholder-slate-500 focus:border-sky-400 focus:outline-none"
                />
                {fieldErrors.email && (
                  <p className="mt-1 text-xs text-rose-400">{fieldErrors.email}</p>
                )}
              </div>

              <div>
                <label className="block text-xs font-medium text-slate-300" htmlFor="password">
                  Password
                </label>
                <input
                  id="password"
                  type="password"
                  required
                  minLength={mode === 'register' ? 8 : 1}
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  placeholder={mode === 'register' ? 'At least 8 characters' : 'Enter your password'}
                  className="mt-1.5 w-full rounded-xl border border-slate-700 bg-slate-950 px-3.5 py-2.5 text-sm text-white placeholder-slate-500 focus:border-sky-400 focus:outline-none"
                />
                {fieldErrors.password && (
                  <p className="mt-1 text-xs text-rose-400">{fieldErrors.password}</p>
                )}
              </div>
            </>
          ) : (
            <div>
              <label className="block text-xs font-medium text-slate-300" htmlFor="pairingCode">
                6-Digit Pairing Code
              </label>
              <input
                id="pairingCode"
                type="text"
                inputMode="numeric"
                pattern="\d{6}"
                maxLength={6}
                required
                value={pairingCode}
                onChange={(e) => setPairingCode(e.target.value.replace(/\D/g, '').slice(0, 6))}
                placeholder="482915"
                className="mt-1.5 w-full rounded-xl border border-slate-700 bg-slate-950 px-3.5 py-3 text-center font-mono text-2xl tracking-[0.4em] text-sky-300 placeholder-slate-600 focus:border-sky-400 focus:outline-none"
              />
              {fieldErrors.pairingCode && (
                <p className="mt-1 text-xs text-rose-400">{fieldErrors.pairingCode}</p>
              )}
            </div>
          )}

          <div>
            <label className="block text-xs font-medium text-slate-300" htmlFor="deviceName">
              This Device Name
            </label>
            <input
              id="deviceName"
              type="text"
              required
              maxLength={100}
              value={deviceName}
              onChange={(e) => setDeviceName(e.target.value)}
              className="mt-1.5 w-full rounded-xl border border-slate-700 bg-slate-950 px-3.5 py-2.5 text-sm text-white placeholder-slate-500 focus:border-sky-400 focus:outline-none"
            />
          </div>

          <button
            type="submit"
            disabled={submitting}
            className="w-full rounded-xl bg-sky-500 py-2.5 text-sm font-semibold text-slate-950 transition hover:bg-sky-400 disabled:opacity-50 cursor-pointer"
          >
            {submitting
              ? 'Please wait...'
              : mode === 'register'
                ? 'Create Account & Pair Device'
                : mode === 'pair'
                  ? 'Pair This Device'
                  : 'Sign In & Sync Device'}
          </button>
        </form>
      </div>
    </main>
  );
}
