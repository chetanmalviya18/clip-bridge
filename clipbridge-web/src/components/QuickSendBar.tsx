import { useRef, useState, type ClipboardEvent, type FormEvent } from 'react';
import { ApiError, clipApi } from '../lib/apiClient';
import type { AuthSession, DeviceResponse } from '../types/auth';
import type { ClipContentType, LiveClipItem } from '../types/clip';

const MAX_IMAGE_BYTES = 2 * 1024 * 1024;

interface QuickSendBarProps {
  session: AuthSession;
  devices: DeviceResponse[];
  onSentClip: (clip: LiveClipItem) => void;
}

export function QuickSendBar({ session, devices, onSentClip }: QuickSendBarProps) {
  const [content, setContent] = useState('');
  const [targetDeviceUuid, setTargetDeviceUuid] = useState('');
  const [sending, setSending] = useState(false);
  const [feedback, setFeedback] = useState<{ kind: 'ok' | 'err'; text: string } | null>(null);
  const fileInputRef = useRef<HTMLInputElement | null>(null);

  const otherDevices = devices.filter((d) => d.deviceUuid !== session.deviceUuid);

  function notify(kind: 'ok' | 'err', text: string) {
    setFeedback({ kind, text });
    window.setTimeout(() => {
      setFeedback((prev) => (prev?.text === text ? null : prev));
    }, 3000);
  }

  function inferClientType(text: string): ClipContentType {
    const trimmed = text.trim();
    if (/^https?:\/\/\S+$/i.test(trimmed)) return 'URL';
    if (
      !trimmed.includes('\n') &&
      /^(docker|git|mvn|npm|kubectl|curl|ssh|sudo)\s+/i.test(trimmed)
    ) {
      return 'COMMAND';
    }
    if (trimmed.includes('\n') && /[{};]|def |function |SELECT /i.test(trimmed)) {
      return 'CODE';
    }
    return 'TEXT';
  }

  async function submitText(raw: string) {
    const trimmed = raw.trim();
    if (!trimmed) return;
    setSending(true);
    setFeedback(null);
    try {
      const target = targetDeviceUuid || null;
      const res = await clipApi.pushClip(session.deviceToken, {
        content: raw,
        targetDeviceUuid: target,
      });
      setContent('');
      if (res.deduplicated) {
        notify('ok', 'Duplicate skipped (already synced within 5s).');
      } else {
        if (res.clipUuid) {
          onSentClip({
            clipUuid: res.clipUuid,
            userId: session.user.id,
            sourceDeviceUuid: session.deviceUuid,
            sourceDeviceName: 'This device',
            targetDeviceUuid: target,
            contentType: inferClientType(raw),
            rawContent: raw,
            contentHash: '',
            status: 'UNOPENED',
            metadata: {},
            createdAt: new Date().toISOString(),
          });
        }
        notify('ok', 'Clip pushed to paired devices.');
      }
    } catch (err) {
      notify('err', err instanceof ApiError ? err.message : 'Failed to push clip');
    } finally {
      setSending(false);
    }
  }

  async function submitImage(file: File) {
    if (file.size > MAX_IMAGE_BYTES) {
      notify('err', 'Screenshot exceeds 2 MB limit.');
      return;
    }
    setSending(true);
    setFeedback(null);
    try {
      const target = targetDeviceUuid || null;
      const res = await clipApi.uploadScreenshot(session.deviceToken, file, target);
      if (res.deduplicated) {
        notify('ok', 'Duplicate screenshot skipped (5s dedup).');
      } else {
        if (res.clipUuid && res.imageUrl) {
          onSentClip({
            clipUuid: res.clipUuid,
            userId: session.user.id,
            sourceDeviceUuid: session.deviceUuid,
            sourceDeviceName: 'This device',
            targetDeviceUuid: target,
            contentType: 'IMAGE',
            rawContent: file.name || 'screenshot.png',
            contentHash: '',
            status: 'UNOPENED',
            metadata: {
              imageUrl: res.imageUrl,
              mimeType: file.type,
              sizeBytes: file.size,
            },
            createdAt: new Date().toISOString(),
          });
        }
        notify('ok', 'Screenshot synced.');
      }
    } catch (err) {
      notify('err', err instanceof ApiError ? err.message : 'Failed to upload screenshot');
    } finally {
      setSending(false);
    }
  }

  function handleSubmit(e: FormEvent) {
    e.preventDefault();
    void submitText(content);
  }

  function handlePaste(e: ClipboardEvent<HTMLTextAreaElement>) {
    const items = e.clipboardData?.items;
    if (!items) return;
    for (const item of items) {
      if (item.type.startsWith('image/')) {
        const file = item.getAsFile();
        if (file) {
          e.preventDefault();
          void submitImage(file);
          return;
        }
      }
    }
  }

  async function handleReadClipboard() {
    if (!navigator.clipboard?.readText) {
      notify('err', 'Clipboard read requires HTTPS or localhost permission.');
      return;
    }
    try {
      const text = await navigator.clipboard.readText();
      if (!text.trim()) {
        notify('err', 'Clipboard is empty.');
        return;
      }
      await submitText(text);
    } catch {
      notify('err', 'Browser denied clipboard read permission.');
    }
  }

  return (
    <section className="rounded-2xl border border-slate-800 bg-slate-900/70 p-4 sm:p-5">
      <form onSubmit={handleSubmit} className="space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h2 className="text-sm font-semibold text-white">Quick Send</h2>
          <div className="flex flex-wrap items-center gap-2">
            {otherDevices.length > 0 && (
              <select
                value={targetDeviceUuid}
                onChange={(e) => setTargetDeviceUuid(e.target.value)}
                aria-label="Target Device"
                className="rounded-lg border border-slate-700 bg-slate-950 px-2.5 py-1.5 text-xs text-slate-200 focus:border-sky-400 focus:outline-none"
              >
                <option value="">All paired devices</option>
                {otherDevices.map((d) => (
                  <option key={d.deviceUuid} value={d.deviceUuid}>
                    {d.deviceName} ({d.online ? 'Online' : 'Offline'})
                  </option>
                ))}
              </select>
            )}

            <button
              type="button"
              disabled={sending}
              onClick={() => void handleReadClipboard()}
              className="rounded-lg border border-slate-700 bg-slate-950 px-3 py-1.5 text-xs font-medium text-slate-200 hover:bg-slate-800 disabled:opacity-50 cursor-pointer"
            >
              Read Clipboard
            </button>

            <button
              type="button"
              disabled={sending}
              onClick={() => fileInputRef.current?.click()}
              className="rounded-lg border border-slate-700 bg-slate-950 px-3 py-1.5 text-xs font-medium text-slate-200 hover:bg-slate-800 disabled:opacity-50 cursor-pointer"
            >
              Image (≤ 2 MB)
            </button>
            <input
              ref={fileInputRef}
              type="file"
              accept="image/png,image/jpeg,image/webp"
              className="hidden"
              onChange={(e) => {
                const file = e.target.files?.[0];
                if (file) {
                  void submitImage(file);
                }
                e.target.value = '';
              }}
            />
          </div>
        </div>

        <textarea
          rows={3}
          value={content}
          onChange={(e) => setContent(e.target.value)}
          onPaste={handlePaste}
          placeholder="Paste a job URL, terminal command, code snippet, or Ctrl+V a screenshot..."
          className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3.5 py-2.5 text-sm text-white placeholder-slate-500 focus:border-sky-400 focus:outline-none"
        />

        <div className="flex items-center justify-between gap-3">
          <div className="text-xs">
            {feedback ? (
              <span className={feedback.kind === 'err' ? 'text-rose-400' : 'text-emerald-400'}>
                {feedback.text}
              </span>
            ) : (
              <span className="text-slate-500">Max 100 KB text &bull; 2 MB PNG/JPEG/WebP</span>
            )}
          </div>
          <button
            type="submit"
            disabled={sending || !content.trim()}
            className="rounded-xl bg-sky-500 px-4 py-2 text-xs font-semibold text-slate-950 hover:bg-sky-400 disabled:opacity-50 cursor-pointer"
          >
            {sending ? 'Sending...' : 'Push Clip'}
          </button>
        </div>
      </form>
    </section>
  );
}
