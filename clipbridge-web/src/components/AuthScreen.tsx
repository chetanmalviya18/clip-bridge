import { useEffect, useState, type FormEvent } from 'react';
import {
  CheckCircle2,
  KeyRound,
  Laptop,
  Moon,
  ShieldCheck,
  Smartphone,
  Sun,
} from 'lucide-react';
import { ApiError, authApi, detectBrowserDeviceName, deviceApi } from '../lib/apiClient';
import { getOrCreateDeviceUuid, saveAuthSession } from '../lib/idbAuth';
import { getInitialTheme, toggleTheme, type ThemeMode } from '../lib/theme';
import type { AuthSession } from '../types/auth';

type AuthMode = 'login' | 'register' | 'pair';

interface AuthScreenProps {
  onAuthenticated: (session: AuthSession) => void;
}

export function AuthScreen({ onAuthenticated }: AuthScreenProps) {
  const [mode, setMode] = useState<AuthMode>('login');
  const [theme, setTheme] = useState<ThemeMode>(() => getInitialTheme());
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
    <main className="min-h-screen flex flex-col justify-center px-4 py-10 sm:px-6">
      <div className="fixed right-4 top-4">
        <button
          type="button"
          onClick={() => setTheme((prev) => toggleTheme(prev))}
          aria-label={theme === 'dark' ? 'Switch to light mode' : 'Switch to dark mode'}
          className="cb-btn-secondary inline-flex h-9 w-9 items-center justify-center rounded-xl cursor-pointer"
        >
          {theme === 'dark' ? <Sun className="h-4 w-4" /> : <Moon className="h-4 w-4" />}
        </button>
      </div>

      <div className="mx-auto grid w-full max-w-5xl items-center gap-10 lg:grid-cols-12">
        <section className="hidden space-y-6 lg:col-span-6 lg:block">
          <div className="inline-flex items-center gap-3">
            <img src="/icon.svg" alt="ClipBridge" className="h-10 w-10 rounded-xl shadow-xs" />
            <div>
              <span className="text-lg font-bold tracking-tight">ClipBridge</span>
              <span className="ml-2 rounded-full bg-[var(--cb-accent-soft)] px-2.5 py-0.5 text-[11px] font-semibold text-[var(--cb-accent-text)]">
                Workspace
              </span>
            </div>
          </div>

          <h1 className="text-3xl font-bold leading-tight tracking-tight">
            Move links, commands, and screenshots across every screen—instantly.
          </h1>

          <p className="max-w-md text-sm leading-relaxed text-[var(--cb-text-muted)]">
            Skip messaging yourself in chat apps. Sync desktop copies automatically, share from
            mobile with one tap, and track job links until you apply.
          </p>

          <ul className="space-y-3.5 pt-2 text-sm text-[var(--cb-text-muted)]">
            <li className="flex items-start gap-3">
              <span className="mt-0.5 inline-flex h-7 w-7 shrink-0 items-center justify-center rounded-lg bg-[var(--cb-accent-soft)] text-[var(--cb-accent-text)]">
                <Laptop className="h-4 w-4" />
              </span>
              <div>
                <p className="font-semibold text-[var(--cb-text)]">Desktop Tray + Privacy Guard</p>
                <p className="text-xs">
                  Auto-syncs code, URLs, and screenshots while blocking OTPs, cards, and passwords locally.
                </p>
              </div>
            </li>
            <li className="flex items-start gap-3">
              <span className="mt-0.5 inline-flex h-7 w-7 shrink-0 items-center justify-center rounded-lg bg-[var(--cb-accent-soft)] text-[var(--cb-accent-text)]">
                <Smartphone className="h-4 w-4" />
              </span>
              <div>
                <p className="font-semibold text-[var(--cb-text)]">One-Tap Mobile Share Target</p>
                <p className="text-xs">
                  Share links straight from LinkedIn or Chrome on Android—with 7-day offline queue catch-up.
                </p>
              </div>
            </li>
            <li className="flex items-start gap-3">
              <span className="mt-0.5 inline-flex h-7 w-7 shrink-0 items-center justify-center rounded-lg bg-[var(--cb-accent-soft)] text-[var(--cb-accent-text)]">
                <CheckCircle2 className="h-4 w-4" />
              </span>
              <div>
                <p className="font-semibold text-[var(--cb-text)]">Actionable 24-Hour Vault</p>
                <p className="text-xs">
                  Automatic link previews, full-text search, status lifecycle, and overdue link alerts.
                </p>
              </div>
            </li>
          </ul>
        </section>

        <section className="mx-auto w-full max-w-md lg:col-span-6">
          <div className="cb-card-elevated rounded-2xl p-6 sm:p-8">
            <div className="flex items-center gap-3 lg:hidden">
              <img src="/icon.svg" alt="ClipBridge" className="h-9 w-9 rounded-xl" />
              <div>
                <h1 className="text-lg font-bold tracking-tight">ClipBridge</h1>
                <p className="text-xs text-[var(--cb-text-muted)]">
                  Cross-device actionable clipboard
                </p>
              </div>
            </div>

            <div className="hidden lg:block">
              <h2 className="text-xl font-bold tracking-tight">
                {mode === 'register'
                  ? 'Create your workspace'
                  : mode === 'pair'
                    ? 'Pair this browser'
                    : 'Welcome back'}
              </h2>
              <p className="mt-1 text-xs text-[var(--cb-text-muted)]">
                {mode === 'pair'
                  ? 'Enter the 6-digit code shown on your already signed-in device.'
                  : 'Sign in to access your synced clips and paired devices.'}
              </p>
            </div>

            <div
              role="tablist"
              aria-label="Authentication mode"
              className="mt-5 grid grid-cols-3 gap-1 rounded-xl bg-[var(--cb-surface-subtle)] p-1 text-xs font-medium"
            >
              {(
                [
                  ['login', 'Sign In'],
                  ['register', 'Register'],
                  ['pair', 'Pair Code'],
                ] as const
              ).map(([key, label]) => {
                const selected = mode === key;
                return (
                  <button
                    key={key}
                    role="tab"
                    aria-selected={selected}
                    type="button"
                    onClick={() => switchMode(key)}
                    className={`rounded-lg py-2 transition cursor-pointer ${
                      selected
                        ? 'bg-[var(--cb-surface)] text-[var(--cb-text)] font-semibold shadow-xs'
                        : 'text-[var(--cb-text-muted)] hover:text-[var(--cb-text)]'
                    }`}
                  >
                    {label}
                  </button>
                );
              })}
            </div>

            {error && (
              <div
                role="alert"
                className="mt-4 rounded-xl border border-[var(--cb-danger-border)] bg-[var(--cb-danger-soft)] px-3.5 py-2.5 text-xs font-medium text-[var(--cb-danger-text)]"
              >
                {error}
              </div>
            )}

            <form onSubmit={handleSubmit} className="mt-5 space-y-4">
              {mode === 'register' && (
                <div>
                  <label className="block text-xs font-semibold text-[var(--cb-text)]" htmlFor="fullName">
                    Full Name
                  </label>
                  <input
                    id="fullName"
                    type="text"
                    required
                    value={fullName}
                    onChange={(e) => setFullName(e.target.value)}
                    placeholder="Chetan Malviya"
                    className="cb-input mt-1.5 w-full rounded-xl px-3.5 py-2.5 text-sm"
                  />
                  {fieldErrors.fullName && (
                    <p className="mt-1 text-xs text-[var(--cb-danger-text)]">{fieldErrors.fullName}</p>
                  )}
                </div>
              )}

              {mode !== 'pair' ? (
                <>
                  <div>
                    <label className="block text-xs font-semibold text-[var(--cb-text)]" htmlFor="email">
                      Email address
                    </label>
                    <input
                      id="email"
                      type="email"
                      required
                      value={email}
                      onChange={(e) => setEmail(e.target.value)}
                      placeholder="you@example.com"
                      className="cb-input mt-1.5 w-full rounded-xl px-3.5 py-2.5 text-sm"
                    />
                    {fieldErrors.email && (
                      <p className="mt-1 text-xs text-[var(--cb-danger-text)]">{fieldErrors.email}</p>
                    )}
                  </div>

                  <div>
                    <label className="block text-xs font-semibold text-[var(--cb-text)]" htmlFor="password">
                      Password
                    </label>
                    <input
                      id="password"
                      type="password"
                      required
                      minLength={mode === 'register' ? 8 : 1}
                      value={password}
                      onChange={(e) => setPassword(e.target.value)}
                      placeholder={mode === 'register' ? 'Minimum 8 characters' : 'Enter your password'}
                      className="cb-input mt-1.5 w-full rounded-xl px-3.5 py-2.5 text-sm"
                    />
                    {fieldErrors.password && (
                      <p className="mt-1 text-xs text-[var(--cb-danger-text)]">{fieldErrors.password}</p>
                    )}
                  </div>
                </>
              ) : (
                <div>
                  <label className="block text-xs font-semibold text-[var(--cb-text)]" htmlFor="pairingCode">
                    6-Digit Pairing Code
                  </label>
                  <div className="relative mt-1.5">
                    <KeyRound className="pointer-events-none absolute left-3.5 top-1/2 h-4 w-4 -translate-y-1/2 text-[var(--cb-text-faint)]" />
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
                      className="cb-input w-full rounded-xl py-3 pl-10 pr-4 text-center font-mono text-2xl font-semibold tracking-[0.35em] text-[var(--cb-accent-text)]"
                    />
                  </div>
                  {fieldErrors.pairingCode && (
                    <p className="mt-1 text-xs text-[var(--cb-danger-text)]">{fieldErrors.pairingCode}</p>
                  )}
                </div>
              )}

              <div>
                <label className="block text-xs font-semibold text-[var(--cb-text)]" htmlFor="deviceName">
                  Device Name
                </label>
                <input
                  id="deviceName"
                  type="text"
                  required
                  maxLength={100}
                  value={deviceName}
                  onChange={(e) => setDeviceName(e.target.value)}
                  className="cb-input mt-1.5 w-full rounded-xl px-3.5 py-2.5 text-sm"
                />
              </div>

              <button
                type="submit"
                disabled={submitting}
                className="cb-btn-primary w-full rounded-xl py-2.5 text-sm font-semibold disabled:opacity-50 cursor-pointer"
              >
                {submitting
                  ? 'Please wait...'
                  : mode === 'register'
                    ? 'Create Account & Pair Device'
                    : mode === 'pair'
                      ? 'Pair This Device'
                      : 'Sign In & Sync Device'}
              </button>

              <p className="flex items-center justify-center gap-1.5 pt-1 text-[11px] text-[var(--cb-text-faint)]">
                <ShieldCheck className="h-3.5 w-3.5" />
                Stored privately inside your account &amp; IndexedDB session
              </p>
            </form>
          </div>
        </section>
      </div>
    </main>
  );
}
