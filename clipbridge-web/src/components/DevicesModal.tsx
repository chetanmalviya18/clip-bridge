import { useCallback, useEffect, useState } from 'react';
import {
  Check,
  Copy,
  KeyRound,
  Laptop,
  Link as LinkIcon,
  RefreshCw,
  ShieldOff,
  Smartphone,
  X,
} from 'lucide-react';
import { ApiError, deviceApi } from '../lib/apiClient';
import type { AuthSession, DeviceResponse, DeviceType } from '../types/auth';

interface DevicesModalProps {
  session: AuthSession;
  onClose: () => void;
  onCurrentDeviceRevoked: () => void;
}

function DeviceTypeIcon({ type }: { type: DeviceType }) {
  if (type === 'WEB_PWA') return <Smartphone className="h-4 w-4 text-[var(--cb-accent-text)]" />;
  return <Laptop className="h-4 w-4 text-[var(--cb-accent-text)]" />;
}

export function DevicesModal({ session, onClose, onCurrentDeviceRevoked }: DevicesModalProps) {
  const [devices, setDevices] = useState<DeviceResponse[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [pairingCode, setPairingCode] = useState<string | null>(null);
  const [secondsLeft, setSecondsLeft] = useState(0);
  const [generating, setGenerating] = useState(false);
  const [copiedLabel, setCopiedLabel] = useState<string | null>(null);

  const loadDevices = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const list = await deviceApi.listDevices(session.deviceToken);
      setDevices(list);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Failed to load paired devices');
    } finally {
      setLoading(false);
    }
  }, [session.deviceToken]);

  useEffect(() => {
    void loadDevices();
  }, [loadDevices]);

  useEffect(() => {
    function handleKeyDown(e: KeyboardEvent) {
      if (e.key === 'Escape') onClose();
    }
    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [onClose]);

  useEffect(() => {
    if (secondsLeft <= 0) {
      if (pairingCode && secondsLeft === 0) {
        setPairingCode(null);
      }
      return;
    }
    const timer = window.setInterval(() => {
      setSecondsLeft((prev) => Math.max(0, prev - 1));
    }, 1000);
    return () => window.clearInterval(timer);
  }, [secondsLeft, pairingCode]);

  async function handleGenerateCode() {
    setGenerating(true);
    setError(null);
    try {
      const res = await deviceApi.generatePairingCode(session.deviceToken);
      setPairingCode(res.pairingCode);
      setSecondsLeft(res.expiresInSeconds);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Could not generate pairing code');
    } finally {
      setGenerating(false);
    }
  }

  async function handleTogglePreference(
    device: DeviceResponse,
    field: 'autoCopyEnabled' | 'autoOpenUrls',
  ) {
    const nextPrefs = {
      autoCopyEnabled:
        field === 'autoCopyEnabled' ? !device.autoCopyEnabled : device.autoCopyEnabled,
      autoOpenUrls: field === 'autoOpenUrls' ? !device.autoOpenUrls : device.autoOpenUrls,
    };

    try {
      const updated = await deviceApi.updatePreferences(
        session.deviceToken,
        device.deviceUuid,
        nextPrefs,
      );
      setDevices((prev) =>
        prev.map((d) => (d.deviceUuid === updated.deviceUuid ? updated : d)),
      );
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Failed to update preference');
    }
  }

  async function handleRevoke(deviceUuid: string) {
    setError(null);
    try {
      await deviceApi.revokeDevice(session.deviceToken, deviceUuid);
      if (deviceUuid === session.deviceUuid) {
        onCurrentDeviceRevoked();
        return;
      }
      setDevices((prev) => prev.filter((d) => d.deviceUuid !== deviceUuid));
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Failed to revoke device');
    }
  }

  async function copyText(text: string, label: string) {
    try {
      await navigator.clipboard.writeText(text);
      setCopiedLabel(label);
      window.setTimeout(() => setCopiedLabel(null), 2000);
    } catch {
      setError('Clipboard write blocked by browser permissions');
    }
  }

  const minutes = String(Math.floor(secondsLeft / 60)).padStart(2, '0');
  const secs = String(secondsLeft % 60).padStart(2, '0');

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-label="Paired Devices and Pairing Code"
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/45 p-4 backdrop-blur-xs"
      onClick={(e) => {
        if (e.target === e.currentTarget) onClose();
      }}
    >
      <div className="cb-card-elevated max-h-[90vh] w-full max-w-2xl overflow-y-auto rounded-2xl p-6">
        <div className="flex items-start justify-between gap-4">
          <div>
            <h2 className="text-lg font-bold tracking-tight">Devices &amp; 6-Digit Pairing</h2>
            <p className="mt-0.5 text-xs text-[var(--cb-text-muted)]">
              Pair your phone PWA or Windows Desktop Agent and manage sync preferences
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close modal"
            className="cb-btn-secondary inline-flex h-8 w-8 items-center justify-center rounded-lg cursor-pointer"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        {error && (
          <div
            role="alert"
            className="mt-4 rounded-xl border border-[var(--cb-danger-border)] bg-[var(--cb-danger-soft)] px-3.5 py-2.5 text-xs font-medium text-[var(--cb-danger-text)]"
          >
            {error}
          </div>
        )}

        <section className="mt-5 rounded-2xl border border-[var(--cb-border)] bg-[var(--cb-surface-subtle)] p-4">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div className="flex items-center gap-2.5">
              <span className="inline-flex h-8 w-8 items-center justify-center rounded-xl bg-[var(--cb-accent-soft)] text-[var(--cb-accent-text)]">
                <KeyRound className="h-4 w-4" />
              </span>
              <div>
                <h3 className="text-sm font-semibold">Pair a New Device</h3>
                <p className="text-xs text-[var(--cb-text-muted)]">
                  Single-use 6-digit code expires in 5 minutes
                </p>
              </div>
            </div>
            <button
              type="button"
              onClick={handleGenerateCode}
              disabled={generating}
              className="cb-btn-primary rounded-xl px-4 py-2 text-xs font-semibold disabled:opacity-50 cursor-pointer"
            >
              {generating
                ? 'Generating...'
                : pairingCode
                  ? 'Generate New Code'
                  : 'Generate 6-Digit Code'}
            </button>
          </div>

          {pairingCode && (
            <div className="mt-4 flex flex-col items-center justify-between gap-4 rounded-xl border border-[var(--cb-accent-soft)] bg-[var(--cb-surface)] p-4 sm:flex-row">
              <div>
                <div className="font-mono text-3xl font-bold tracking-[0.25em] text-[var(--cb-accent-text)]">
                  {pairingCode.slice(0, 3)} {pairingCode.slice(3)}
                </div>
                <p className="mt-1 text-xs text-[var(--cb-text-muted)]">
                  Expires in{' '}
                  <span className="font-mono font-semibold text-[var(--cb-text)]">
                    {minutes}:{secs}
                  </span>
                </p>
              </div>
              <div className="flex flex-wrap gap-2">
                <button
                  type="button"
                  onClick={() => void copyText(pairingCode, 'code')}
                  className="cb-btn-secondary inline-flex items-center gap-1.5 rounded-lg px-3 py-1.5 text-xs font-medium cursor-pointer"
                >
                  {copiedLabel === 'code' ? (
                    <>
                      <Check className="h-3.5 w-3.5 text-[var(--cb-success-text)]" />
                      <span>Copied</span>
                    </>
                  ) : (
                    <>
                      <Copy className="h-3.5 w-3.5" />
                      <span>Copy Code</span>
                    </>
                  )}
                </button>
                <button
                  type="button"
                  onClick={() =>
                    void copyText(`${window.location.origin}/?pair=${pairingCode}`, 'link')
                  }
                  className="inline-flex items-center gap-1.5 rounded-lg border border-[var(--cb-accent-soft)] bg-[var(--cb-accent-soft)] px-3 py-1.5 text-xs font-semibold text-[var(--cb-accent-text)] transition hover:opacity-85 cursor-pointer"
                >
                  <LinkIcon className="h-3.5 w-3.5" />
                  <span>{copiedLabel === 'link' ? 'Link Copied' : 'Copy Pair Link'}</span>
                </button>
              </div>
            </div>
          )}
        </section>

        <section className="mt-5 space-y-3">
          <div className="flex items-center justify-between">
            <h3 className="text-xs font-semibold uppercase tracking-wider text-[var(--cb-text-faint)]">
              Registered Devices ({devices.length})
            </h3>
            <button
              type="button"
              onClick={() => void loadDevices()}
              className="inline-flex items-center gap-1 text-xs font-medium text-[var(--cb-accent-text)] hover:underline cursor-pointer"
            >
              <RefreshCw className="h-3 w-3" />
              <span>Refresh</span>
            </button>
          </div>

          {loading ? (
            <p className="py-6 text-center text-xs text-[var(--cb-text-muted)]">
              Loading devices...
            </p>
          ) : devices.length === 0 ? (
            <p className="py-6 text-center text-xs text-[var(--cb-text-muted)]">
              No devices registered yet.
            </p>
          ) : (
            devices.map((device) => {
              const isCurrent = device.deviceUuid === session.deviceUuid;
              return (
                <div
                  key={device.deviceUuid}
                  className="rounded-xl border border-[var(--cb-border)] bg-[var(--cb-surface)] p-4"
                >
                  <div className="flex flex-wrap items-start justify-between gap-2">
                    <div className="flex items-center gap-3">
                      <span className="inline-flex h-9 w-9 items-center justify-center rounded-xl bg-[var(--cb-surface-subtle)]">
                        <DeviceTypeIcon type={device.deviceType} />
                      </span>
                      <div>
                        <div className="flex flex-wrap items-center gap-2">
                          <span className="text-sm font-semibold">{device.deviceName}</span>
                          {isCurrent && (
                            <span className="rounded-full bg-[var(--cb-accent-soft)] px-2 py-0.5 text-[10px] font-semibold text-[var(--cb-accent-text)]">
                              This device
                            </span>
                          )}
                        </div>
                        <div className="mt-0.5 flex items-center gap-1.5 text-xs text-[var(--cb-text-muted)]">
                          <span
                            className={`h-2 w-2 rounded-full ${
                              device.online ? 'bg-emerald-500' : 'bg-gray-400'
                            }`}
                          />
                          <span>{device.online ? 'Online' : 'Offline'}</span>
                          <span>&bull;</span>
                          <span>{device.deviceType}</span>
                        </div>
                      </div>
                    </div>

                    <button
                      type="button"
                      onClick={() => void handleRevoke(device.deviceUuid)}
                      className="inline-flex items-center gap-1.5 rounded-lg border border-[var(--cb-danger-border)] bg-[var(--cb-danger-soft)] px-2.5 py-1.5 text-xs font-medium text-[var(--cb-danger-text)] transition hover:opacity-85 cursor-pointer"
                    >
                      <ShieldOff className="h-3.5 w-3.5" />
                      <span>Revoke</span>
                    </button>
                  </div>

                  <div className="mt-3.5 flex flex-wrap gap-6 border-t border-[var(--cb-border)] pt-3 text-xs">
                    <label className="inline-flex items-center gap-2.5 cursor-pointer select-none">
                      <button
                        type="button"
                        role="switch"
                        aria-checked={device.autoCopyEnabled}
                        onClick={() => void handleTogglePreference(device, 'autoCopyEnabled')}
                        className={`relative inline-flex h-5 w-9 shrink-0 items-center rounded-full transition cursor-pointer ${
                          device.autoCopyEnabled
                            ? 'bg-[var(--cb-accent)]'
                            : 'bg-[var(--cb-border-strong)]'
                        }`}
                      >
                        <span
                          className={`inline-block h-3.5 w-3.5 transform rounded-full bg-white shadow-xs transition ${
                            device.autoCopyEnabled ? 'translate-x-4.5' : 'translate-x-1'
                          }`}
                        />
                      </button>
                      <span className="text-[var(--cb-text-muted)]">Auto-copy incoming clips</span>
                    </label>

                    <label className="inline-flex items-center gap-2.5 cursor-pointer select-none">
                      <button
                        type="button"
                        role="switch"
                        aria-checked={device.autoOpenUrls}
                        onClick={() => void handleTogglePreference(device, 'autoOpenUrls')}
                        className={`relative inline-flex h-5 w-9 shrink-0 items-center rounded-full transition cursor-pointer ${
                          device.autoOpenUrls
                            ? 'bg-[var(--cb-accent)]'
                            : 'bg-[var(--cb-border-strong)]'
                        }`}
                      >
                        <span
                          className={`inline-block h-3.5 w-3.5 transform rounded-full bg-white shadow-xs transition ${
                            device.autoOpenUrls ? 'translate-x-4.5' : 'translate-x-1'
                          }`}
                        />
                      </button>
                      <span className="text-[var(--cb-text-muted)]">Auto-open incoming URLs</span>
                    </label>
                  </div>
                </div>
              );
            })
          )}
        </section>
      </div>
    </div>
  );
}
