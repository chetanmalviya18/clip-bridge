import { useCallback, useEffect, useState } from 'react';
import { ApiError, deviceApi } from '../lib/apiClient';
import type { AuthSession, DeviceResponse } from '../types/auth';

interface DevicesModalProps {
  session: AuthSession;
  onClose: () => void;
  onCurrentDeviceRevoked: () => void;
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
      className="fixed inset-0 z-50 flex items-center justify-center bg-slate-950/80 p-4 backdrop-blur-sm"
      onClick={(e) => {
        if (e.target === e.currentTarget) onClose();
      }}
    >
      <div className="max-h-[90vh] w-full max-w-2xl overflow-y-auto rounded-2xl border border-slate-800 bg-slate-900 p-6 shadow-2xl">
        <div className="flex items-center justify-between">
          <div>
            <h2 className="text-lg font-semibold text-white">Devices &amp; 6-Digit Pairing</h2>
            <p className="text-xs text-slate-400">
              Pair your phone PWA or Windows Desktop Agent and control sync rules
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            className="rounded-lg border border-slate-700 px-3 py-1.5 text-xs font-medium text-slate-300 hover:bg-slate-800 cursor-pointer"
          >
            Close
          </button>
        </div>

        {error && (
          <div className="mt-4 rounded-xl border border-rose-500/40 bg-rose-500/10 px-3.5 py-2.5 text-sm text-rose-200">
            {error}
          </div>
        )}

        <section className="mt-5 rounded-xl border border-slate-800 bg-slate-950/80 p-4">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div>
              <h3 className="text-sm font-medium text-white">Pair New Device</h3>
              <p className="text-xs text-slate-400">
                Single-use code expires automatically in 5 minutes
              </p>
            </div>
            <button
              type="button"
              onClick={handleGenerateCode}
              disabled={generating}
              className="rounded-xl bg-sky-500 px-4 py-2 text-xs font-semibold text-slate-950 hover:bg-sky-400 disabled:opacity-50 cursor-pointer"
            >
              {generating ? 'Generating...' : pairingCode ? 'Generate New Code' : 'Generate 6-Digit Code'}
            </button>
          </div>

          {pairingCode && (
            <div className="mt-4 flex flex-col items-center justify-between gap-4 rounded-xl border border-sky-500/30 bg-sky-500/5 p-4 sm:flex-row">
              <div>
                <div className="font-mono text-3xl font-bold tracking-[0.25em] text-sky-300">
                  {pairingCode.slice(0, 3)} {pairingCode.slice(3)}
                </div>
                <p className="mt-1 text-xs text-slate-400">
                  Expires in <span className="font-mono text-slate-200">{minutes}:{secs}</span>
                </p>
              </div>
              <div className="flex gap-2">
                <button
                  type="button"
                  onClick={() => void copyText(pairingCode, 'code')}
                  className="rounded-lg border border-slate-700 bg-slate-900 px-3 py-1.5 text-xs font-medium text-slate-200 hover:bg-slate-800 cursor-pointer"
                >
                  {copiedLabel === 'code' ? 'Copied!' : 'Copy Code'}
                </button>
                <button
                  type="button"
                  onClick={() =>
                    void copyText(`${window.location.origin}/?pair=${pairingCode}`, 'link')
                  }
                  className="rounded-lg border border-sky-500/40 bg-sky-500/10 px-3 py-1.5 text-xs font-medium text-sky-300 hover:bg-sky-500/20 cursor-pointer"
                >
                  {copiedLabel === 'link' ? 'Link Copied!' : 'Copy Pair Link'}
                </button>
              </div>
            </div>
          )}
        </section>

        <section className="mt-5 space-y-3">
          <div className="flex items-center justify-between">
            <h3 className="text-sm font-medium text-white">
              Registered Devices ({devices.length})
            </h3>
            <button
              type="button"
              onClick={() => void loadDevices()}
              className="text-xs text-sky-400 hover:text-sky-300 cursor-pointer"
            >
              Refresh
            </button>
          </div>

          {loading ? (
            <p className="py-6 text-center text-sm text-slate-400">Loading devices...</p>
          ) : devices.length === 0 ? (
            <p className="py-6 text-center text-sm text-slate-400">No devices registered yet.</p>
          ) : (
            devices.map((device) => {
              const isCurrent = device.deviceUuid === session.deviceUuid;
              return (
                <div
                  key={device.deviceUuid}
                  className="rounded-xl border border-slate-800 bg-slate-950/60 p-4"
                >
                  <div className="flex flex-wrap items-start justify-between gap-2">
                    <div>
                      <div className="flex items-center gap-2">
                        <span
                          className={`h-2.5 w-2.5 rounded-full ${
                            device.online ? 'bg-emerald-400' : 'bg-slate-600'
                          }`}
                          title={device.online ? 'Online' : 'Offline'}
                        />
                        <span className="font-medium text-white">{device.deviceName}</span>
                        {isCurrent && (
                          <span className="rounded-full bg-sky-500/15 px-2 py-0.5 text-[11px] font-medium text-sky-300">
                            This device
                          </span>
                        )}
                      </div>
                      <p className="mt-1 text-xs text-slate-400">
                        {device.deviceType} &bull; {device.online ? 'Online' : 'Offline'}
                      </p>
                    </div>

                    <button
                      type="button"
                      onClick={() => void handleRevoke(device.deviceUuid)}
                      className="rounded-lg border border-rose-500/30 px-2.5 py-1 text-xs font-medium text-rose-300 hover:bg-rose-500/10 cursor-pointer"
                    >
                      Revoke
                    </button>
                  </div>

                  <div className="mt-3 flex flex-wrap gap-4 border-t border-slate-800/80 pt-3 text-xs text-slate-300">
                    <label className="flex items-center gap-2 cursor-pointer">
                      <input
                        type="checkbox"
                        checked={device.autoCopyEnabled}
                        onChange={() => void handleTogglePreference(device, 'autoCopyEnabled')}
                        className="h-4 w-4 accent-sky-500"
                      />
                      Auto-copy incoming clips
                    </label>
                    <label className="flex items-center gap-2 cursor-pointer">
                      <input
                        type="checkbox"
                        checked={device.autoOpenUrls}
                        onChange={() => void handleTogglePreference(device, 'autoOpenUrls')}
                        className="h-4 w-4 accent-sky-500"
                      />
                      Auto-open incoming URLs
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
