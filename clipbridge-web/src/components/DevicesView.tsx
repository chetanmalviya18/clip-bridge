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
} from 'lucide-react';
import { ApiError, deviceApi } from '../lib/apiClient';
import type { AuthSession, DeviceResponse, DeviceType } from '../types/auth';

interface DevicesViewProps {
  session: AuthSession;
  onDevicesLoaded?: (devices: DeviceResponse[]) => void;
  onCurrentDeviceRevoked: () => void;
}

function DeviceTypeIcon({ type }: { type: DeviceType }) {
  if (type === 'WEB_PWA') return <Smartphone className="h-4 w-4 text-[var(--cb-text-muted)]" />;
  return <Laptop className="h-4 w-4 text-[var(--cb-text-muted)]" />;
}

export function DevicesView({
  session,
  onDevicesLoaded,
  onCurrentDeviceRevoked,
}: DevicesViewProps) {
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
      onDevicesLoaded?.(list);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Failed to load paired devices');
    } finally {
      setLoading(false);
    }
  }, [session.deviceToken, onDevicesLoaded]);

  useEffect(() => {
    void loadDevices();
  }, [loadDevices]);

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
      setDevices((prev) => {
        const nextList = prev.map((d) => (d.deviceUuid === updated.deviceUuid ? updated : d));
        onDevicesLoaded?.(nextList);
        return nextList;
      });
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
      setDevices((prev) => {
        const nextList = prev.filter((d) => d.deviceUuid !== deviceUuid);
        onDevicesLoaded?.(nextList);
        return nextList;
      });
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
    <div className="cb-view-enter space-y-6">
      {error && (
        <div
          role="alert"
          className="rounded-[6px] border border-[var(--cb-danger-border)] bg-[var(--cb-danger-soft)] px-3.5 py-2.5 text-xs font-medium text-[var(--cb-danger-text)]"
        >
          {error}
        </div>
      )}

      {/* Pairing Generator */}
      <section className="cb-panel p-5">
        <div className="flex flex-wrap items-center justify-between gap-4">
          <div className="flex items-start gap-3">
            <span className="mt-0.5 inline-flex h-8 w-8 shrink-0 items-center justify-center rounded-[6px] border border-[var(--cb-border)] bg-[var(--cb-surface-subtle)] text-[var(--cb-text)]">
              <KeyRound className="h-4 w-4" />
            </span>
            <div>
              <p className="cb-eyebrow">Quick Pairing</p>
              <h3 className="mt-0.5 text-sm font-semibold text-[var(--cb-text)]">
                Link a desktop agent or mobile browser
              </h3>
              <p className="mt-0.5 text-xs text-[var(--cb-text-muted)]">
                Generate a single-use 6-digit code valid for 5 minutes.
              </p>
            </div>
          </div>

          <button
            type="button"
            onClick={handleGenerateCode}
            disabled={generating}
            className="cb-btn-primary px-4 py-2 text-xs font-semibold disabled:opacity-50 cursor-pointer"
          >
            {generating
              ? 'Generating...'
              : pairingCode
                ? 'Generate new code'
                : 'Generate 6-digit code'}
          </button>
        </div>

        {pairingCode && (
          <div className="mt-5 flex flex-col items-start justify-between gap-4 rounded-[6px] border border-[var(--cb-border)] bg-[var(--cb-surface-subtle)] p-4 sm:flex-row sm:items-center">
            <div>
              <div className="font-mono text-3xl font-bold tracking-[0.24em] text-[var(--cb-accent-text)]">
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
                className="cb-btn-secondary inline-flex items-center gap-1.5 px-3 py-1.5 text-xs font-medium cursor-pointer"
              >
                {copiedLabel === 'code' ? (
                  <>
                    <Check className="h-3.5 w-3.5 text-[var(--cb-success-text)]" />
                    <span>Copied</span>
                  </>
                ) : (
                  <>
                    <Copy className="h-3.5 w-3.5" />
                    <span>Copy code</span>
                  </>
                )}
              </button>

              <button
                type="button"
                onClick={() =>
                  void copyText(`${window.location.origin}/?pair=${pairingCode}`, 'link')
                }
                className="cb-btn-secondary inline-flex items-center gap-1.5 px-3 py-1.5 text-xs font-medium text-[var(--cb-accent-text)] cursor-pointer"
              >
                <LinkIcon className="h-3.5 w-3.5" />
                <span>{copiedLabel === 'link' ? 'Link copied' : 'Copy pair link'}</span>
              </button>
            </div>
          </div>
        )}
      </section>

      {/* Registered Devices List */}
      <section className="space-y-3">
        <div className="flex items-center justify-between gap-3">
          <p className="cb-eyebrow">Registered devices</p>
          <div className="flex items-center gap-3">
            <span className="font-mono text-[11px] tabular-nums text-[var(--cb-text-muted)]">
              {devices.filter((d) => d.online).length} online &middot; {devices.length} total
            </span>
            <button
              type="button"
              onClick={() => void loadDevices()}
              className="cb-btn-quiet inline-flex items-center gap-1.5 px-2.5 py-1 text-xs font-medium cursor-pointer"
            >
              <RefreshCw className="h-3 w-3" />
              <span>Refresh</span>
            </button>
          </div>
        </div>

        {loading ? (
          <div className="cb-panel p-8 text-center text-xs text-[var(--cb-text-muted)]">
            Loading paired devices...
          </div>
        ) : devices.length === 0 ? (
          <div className="cb-panel p-8 text-center text-xs text-[var(--cb-text-muted)]">
            No devices registered yet.
          </div>
        ) : (
          <div className="cb-panel divide-y divide-[var(--cb-border)] overflow-hidden">
            {devices.map((device) => {
              const isCurrent = device.deviceUuid === session.deviceUuid;
              return (
                <div key={device.deviceUuid} className="p-4 sm:p-5">
                  <div className="flex flex-wrap items-start justify-between gap-3">
                    <div className="flex items-start gap-3">
                      <span className="mt-0.5 inline-flex h-8 w-8 shrink-0 items-center justify-center rounded-[6px] border border-[var(--cb-border)] bg-[var(--cb-surface-subtle)]">
                        <DeviceTypeIcon type={device.deviceType} />
                      </span>
                      <div>
                        <div className="flex flex-wrap items-center gap-2">
                          <span className="text-sm font-semibold text-[var(--cb-text)]">
                            {device.deviceName}
                          </span>
                          <span className="rounded-[4px] border border-[var(--cb-border)] px-1.5 py-0.5 font-mono text-[10px] text-[var(--cb-text-muted)]">
                            {device.deviceType}
                          </span>
                          {isCurrent && (
                            <span className="rounded-[4px] border border-[var(--cb-border)] bg-[var(--cb-surface-subtle)] px-1.5 py-0.5 font-mono text-[10px] font-semibold uppercase tracking-wide text-[var(--cb-accent-text)]">
                              This device
                            </span>
                          )}
                          <span className="inline-flex items-center gap-1.5 font-mono text-[10px] font-medium text-[var(--cb-text-muted)]">
                            <span
                              className={`h-1.5 w-1.5 rounded-full ${
                                device.online ? 'bg-[var(--cb-success)]' : 'bg-[var(--cb-text-faint)]'
                              }`}
                            />
                            <span className={device.online ? 'text-[var(--cb-success-text)]' : ''}>
                              {device.online ? 'ONLINE' : 'OFFLINE'}
                            </span>
                          </span>
                        </div>
                      </div>
                    </div>

                    <button
                      type="button"
                      onClick={() => void handleRevoke(device.deviceUuid)}
                      className="inline-flex items-center gap-1.5 rounded-[6px] border border-[var(--cb-danger-border)] bg-[var(--cb-danger-soft)] px-2.5 py-1.5 text-xs font-medium text-[var(--cb-danger-text)] transition hover:opacity-85 cursor-pointer"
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
                          className={`inline-block h-3.5 w-3.5 transform rounded-full bg-white transition ${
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
                          className={`inline-block h-3.5 w-3.5 transform rounded-full bg-white transition ${
                            device.autoOpenUrls ? 'translate-x-4.5' : 'translate-x-1'
                          }`}
                        />
                      </button>
                      <span className="text-[var(--cb-text-muted)]">Auto-open incoming URLs</span>
                    </label>
                  </div>
                </div>
              );
            })}
          </div>
        )}
      </section>
    </div>
  );
}
