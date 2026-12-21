import { useEffect, useState, type FormEvent } from 'react';
import { ArrowRight, KeyRound, Moon, Sun, X } from 'lucide-react';
import { ApiError, authApi, detectBrowserDeviceName, deviceApi } from '../lib/apiClient';
import { getOrCreateDeviceUuid, saveAuthSession } from '../lib/idbAuth';
import { getInitialTheme, toggleTheme, type ThemeMode } from '../lib/theme';
import type { AuthSession } from '../types/auth';
import { ClipBridgeMark } from './ClipBridgeMark';

type AuthMode = 'login' | 'register' | 'pair';

interface AuthScreenProps {
  onAuthenticated: (session: AuthSession) => void;
}

const MODE_COPY: Record<AuthMode, { title: string; subtitle: string; cta: string }> = {
  login: {
    title: 'Sign in',
    subtitle: 'Access your synced vault and manage paired devices.',
    cta: 'Sign in to workspace',
  },
  register: {
    title: 'Create account',
    subtitle: 'Set up your personal clipboard vault and register this browser.',
    cta: 'Create account & pair device',
  },
  pair: {
    title: 'Pair this browser',
    subtitle: 'Enter the 6-digit code shown in your already signed-in ClipBridge session.',
    cta: 'Pair this browser',
  },
};

export function AuthScreen({ onAuthenticated }: AuthScreenProps) {
  const [mode, setMode] = useState<AuthMode>('login');
  const [theme, setTheme] = useState<ThemeMode>(() => getInitialTheme());
  const [fullName, setFullName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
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
        setError('Unable to reach ClipBridge server. Ensure the backend service is running.');
      }
    } finally {
      setSubmitting(false);
    }
  }

  const copy = MODE_COPY[mode];

  return (
    <div className="grid min-h-screen grid-cols-1 lg:grid-cols-[1.06fr_0.94fr]">
      {/* Left architectural overview panel */}
      <aside className="flex flex-col justify-between border-b border-[var(--cb-sidebar-border)] bg-[var(--cb-sidebar-bg)] px-7 py-8 text-[var(--cb-sidebar-text)] lg:border-b-0 lg:border-r lg:px-14 lg:py-12">
        <div>
          <ClipBridgeMark theme="dark" subtitle="DEVICE WORKSPACE" />
        </div>

        <div className="my-10 max-w-lg space-y-6 lg:my-0">
          <p className="font-mono text-[11px] font-semibold uppercase tracking-[0.14em] text-[#93C5FD]">
            Cross-Device Clipboard &amp; Dispatch
          </p>

          <h1 className="text-3xl font-semibold leading-[1.12] tracking-[-0.035em] text-[#F2F1EC] sm:text-4xl">
            Every link, command, and screenshot—right where you work next.
          </h1>

          <p className="text-sm leading-relaxed text-[rgba(242,241,236,0.68)]">
            Sync desktop copies automatically while filtering credentials locally, share URLs straight
            from Android, and keep track of open links until they are handled.
          </p>

          <div
            aria-label="ClipBridge sync pipeline"
            className="hidden grid-cols-[1fr_auto_1fr_auto_1fr] items-center gap-4 border-t border-[rgba(242,241,236,0.12)] pt-6 sm:grid"
          >
            <div>
              <span className="block font-mono text-[10px] font-semibold tracking-[0.12em] text-[#93C5FD]">
                01
              </span>
              <strong className="mt-1 block text-xs font-semibold text-[#F2F1EC]">Capture</strong>
              <span className="block text-[11px] text-[rgba(242,241,236,0.58)]">
                Desktop &amp; Web share
              </span>
            </div>
            <div className="h-6 w-px bg-[rgba(242,241,236,0.14)]" aria-hidden="true" />
            <div>
              <span className="block font-mono text-[10px] font-semibold tracking-[0.12em] text-[#93C5FD]">
                02
              </span>
              <strong className="mt-1 block text-xs font-semibold text-[#F2F1EC]">Sync</strong>
              <span className="block text-[11px] text-[rgba(242,241,236,0.58)]">
                STOMP &amp; 7d queue
              </span>
            </div>
            <div className="h-6 w-px bg-[rgba(242,241,236,0.14)]" aria-hidden="true" />
            <div>
              <span className="block font-mono text-[10px] font-semibold tracking-[0.12em] text-[#93C5FD]">
                03
              </span>
              <strong className="mt-1 block text-xs font-semibold text-[#F2F1EC]">Vault</strong>
              <span className="block text-[11px] text-[rgba(242,241,236,0.58)]">
                Search &amp; status flow
              </span>
            </div>
          </div>
        </div>

        <div className="hidden items-center justify-between gap-4 font-mono text-[11px] text-[rgba(242,241,236,0.45)] lg:flex">
          <span>Windows &middot; macOS &middot; Linux &middot; Web PWA</span>
          <span>Device-scoped JWT</span>
        </div>
      </aside>

      {/* Right clean form partition directly on paper canvas */}
      <main className="relative flex items-center justify-center bg-[var(--cb-bg)] px-6 py-12 sm:px-12">
        <div className="absolute right-5 top-5">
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

        <div className="cb-view-enter w-full max-w-[400px]">
          <header>
            <p className="cb-eyebrow">Workspace Access</p>
            <h2 className="mt-2 text-[28px] font-semibold leading-tight tracking-[-0.03em] text-[var(--cb-text)]">
              {copy.title}
            </h2>
            <p className="mt-1.5 text-[13px] text-[var(--cb-text-muted)]">{copy.subtitle}</p>
          </header>

          <div
            role="tablist"
            aria-label="Authentication mode"
            className="mt-6 flex border-b border-[var(--cb-border)] text-[13px]"
          >
            {(
              [
                ['login', 'Sign in'],
                ['register', 'Register'],
                ['pair', 'Pair code'],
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
                  className={`-mb-px border-b-2 px-3.5 py-2.5 font-medium transition cursor-pointer ${
                    selected
                      ? 'border-[var(--cb-accent)] text-[var(--cb-text)] font-semibold'
                      : 'border-transparent text-[var(--cb-text-muted)] hover:text-[var(--cb-text)]'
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
              className="mt-5 flex items-start justify-between gap-3 rounded-[6px] border border-[var(--cb-danger-border)] bg-[var(--cb-danger-soft)] px-3.5 py-2.5 text-xs font-medium text-[var(--cb-danger-text)]"
            >
              <span>{error}</span>
              <button
                type="button"
                onClick={() => setError(null)}
                aria-label="Dismiss error"
                className="shrink-0 rounded p-0.5 hover:bg-black/5 cursor-pointer"
              >
                <X className="h-3.5 w-3.5" />
              </button>
            </div>
          )}

          <form onSubmit={handleSubmit} className="mt-5 space-y-4">
            {mode === 'register' && (
              <div>
                <label className="block text-xs font-semibold text-[var(--cb-text)]" htmlFor="fullName">
                  Full name
                </label>
                <input
                  id="fullName"
                  type="text"
                  required
                  value={fullName}
                  onChange={(e) => setFullName(e.target.value)}
                  placeholder="Alex Rivera"
                  className="cb-input mt-1.5 w-full px-3.5 py-2.5 text-sm"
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
                    autoComplete="email"
                    value={email}
                    onChange={(e) => setEmail(e.target.value)}
                    placeholder="you@example.com"
                    className="cb-input mt-1.5 w-full px-3.5 py-2.5 text-sm"
                  />
                  {fieldErrors.email && (
                    <p className="mt-1 text-xs text-[var(--cb-danger-text)]">{fieldErrors.email}</p>
                  )}
                </div>

                <div>
                  <label className="block text-xs font-semibold text-[var(--cb-text)]" htmlFor="password">
                    Password
                  </label>
                  <div className="relative mt-1.5">
                    <input
                      id="password"
                      type={showPassword ? 'text' : 'password'}
                      required
                      autoComplete={mode === 'register' ? 'new-password' : 'current-password'}
                      minLength={mode === 'register' ? 8 : 1}
                      value={password}
                      onChange={(e) => setPassword(e.target.value)}
                      placeholder={mode === 'register' ? 'Minimum 8 characters' : 'Enter password'}
                      className="cb-input w-full py-2.5 pl-3.5 pr-14 text-sm"
                    />
                    <button
                      type="button"
                      onClick={() => setShowPassword((prev) => !prev)}
                      aria-label={showPassword ? 'Hide password' : 'Show password'}
                      className="absolute right-2.5 top-1/2 -translate-y-1/2 px-1.5 py-1 text-[11px] font-semibold text-[var(--cb-accent-text)] hover:underline cursor-pointer"
                    >
                      {showPassword ? 'Hide' : 'Show'}
                    </button>
                  </div>
                  {fieldErrors.password && (
                    <p className="mt-1 text-xs text-[var(--cb-danger-text)]">{fieldErrors.password}</p>
                  )}
                </div>
              </>
            ) : (
              <div>
                <label className="block text-xs font-semibold text-[var(--cb-text)]" htmlFor="pairingCode">
                  6-digit pairing code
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
                    className="cb-input w-full py-3 pl-10 pr-4 text-center font-mono text-2xl font-semibold tracking-[0.35em] text-[var(--cb-accent-text)]"
                  />
                </div>
                {fieldErrors.pairingCode && (
                  <p className="mt-1 text-xs text-[var(--cb-danger-text)]">{fieldErrors.pairingCode}</p>
                )}
              </div>
            )}

            <div>
              <label className="block text-xs font-semibold text-[var(--cb-text)]" htmlFor="deviceName">
                Device label
              </label>
              <input
                id="deviceName"
                type="text"
                required
                maxLength={100}
                value={deviceName}
                onChange={(e) => setDeviceName(e.target.value)}
                className="cb-input mt-1.5 w-full px-3.5 py-2.5 text-sm"
              />
            </div>

            <button
              type="submit"
              disabled={submitting}
              className="cb-btn-primary mt-1 flex w-full items-center justify-between px-4 py-3 text-[13px] font-semibold disabled:opacity-50 cursor-pointer"
            >
              <span>{submitting ? 'Connecting...' : copy.cta}</span>
              <ArrowRight className="h-4 w-4" />
            </button>

            <p className="pt-2 text-center font-mono text-[11px] text-[var(--cb-text-faint)]">
              Device-scoped JWT &middot; IndexedDB session &middot; ClipBridge Web
            </p>
          </form>
        </div>
      </main>
    </div>
  );
}
