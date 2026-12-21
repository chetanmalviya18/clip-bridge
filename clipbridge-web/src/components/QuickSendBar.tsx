import {
  useRef,
  useState,
  type ClipboardEvent,
  type DragEvent,
  type FormEvent,
  type KeyboardEvent,
} from 'react';
import { ClipboardPaste, ImagePlus, Send, Upload } from 'lucide-react';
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
  const [draggingOver, setDraggingOver] = useState(false);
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
        notify('ok', 'Clip dispatched to your paired devices.');
      }
    } catch (err) {
      notify('err', err instanceof ApiError ? err.message : 'Failed to push clip');
    } finally {
      setSending(false);
    }
  }

  async function submitImage(file: File) {
    if (!file.type.startsWith('image/')) {
      notify('err', 'Only PNG, JPEG, or WebP screenshots are supported.');
      return;
    }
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
        notify('ok', 'Screenshot synced to paired devices.');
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

  function handleKeyDown(e: KeyboardEvent<HTMLTextAreaElement>) {
    if ((e.ctrlKey || e.metaKey) && e.key === 'Enter' && content.trim() && !sending) {
      e.preventDefault();
      void submitText(content);
    }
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

  function handleDragOver(e: DragEvent<HTMLElement>) {
    if (e.dataTransfer?.types.includes('Files')) {
      e.preventDefault();
      setDraggingOver(true);
    }
  }

  function handleDrop(e: DragEvent<HTMLElement>) {
    e.preventDefault();
    setDraggingOver(false);
    const file = e.dataTransfer?.files?.[0];
    if (file) {
      void submitImage(file);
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
    <section
      onDragOver={handleDragOver}
      onDragLeave={() => setDraggingOver(false)}
      onDrop={handleDrop}
      className={`cb-panel p-4 sm:p-5 transition ${
        draggingOver ? '!border-[var(--cb-accent)] bg-[var(--cb-accent-soft)]' : ''
      }`}
    >
      <form onSubmit={handleSubmit} className="space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-2.5">
          <div className="flex items-center gap-2">
            {otherDevices.length > 0 ? (
              <>
                <label
                  htmlFor="target-device"
                  className="cb-eyebrow select-none"
                >
                  Target
                </label>
                <select
                  id="target-device"
                  value={targetDeviceUuid}
                  onChange={(e) => setTargetDeviceUuid(e.target.value)}
                  className="cb-input bg-[var(--cb-surface-subtle)] py-1 px-2.5 text-xs font-medium cursor-pointer"
                >
                  <option value="">
                    All devices ({devices.filter((d) => d.online).length} online)
                  </option>
                  {otherDevices.map((d) => (
                    <option key={d.deviceUuid} value={d.deviceUuid}>
                      {d.deviceName} ({d.online ? 'Online' : 'Offline'})
                    </option>
                  ))}
                </select>
              </>
            ) : (
              <span className="cb-eyebrow">Quick Dispatch</span>
            )}
          </div>

          <div className="flex flex-wrap items-center gap-2">
            <button
              type="button"
              disabled={sending}
              onClick={() => fileInputRef.current?.click()}
              className="cb-btn-secondary inline-flex items-center gap-1.5 px-2.5 py-1.5 text-xs font-medium disabled:opacity-50 cursor-pointer"
            >
              <ImagePlus className="h-3.5 w-3.5 text-[var(--cb-text-muted)]" />
              <span>Screenshot</span>
            </button>

            <button
              type="button"
              disabled={sending}
              onClick={() => void handleReadClipboard()}
              className="cb-btn-secondary inline-flex items-center gap-1.5 px-2.5 py-1.5 text-xs font-medium disabled:opacity-50 cursor-pointer"
            >
              <ClipboardPaste className="h-3.5 w-3.5 text-[var(--cb-text-muted)]" />
              <span>Paste &amp; send</span>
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
          rows={2}
          value={content}
          onChange={(e) => setContent(e.target.value)}
          onKeyDown={handleKeyDown}
          onPaste={handlePaste}
          placeholder="Paste a URL, terminal command, code snippet, or plain note to dispatch..."
          className="cb-input w-full resize-y bg-[var(--cb-surface-subtle)] px-3 py-2 text-[13px] leading-relaxed"
        />

        <div className="flex flex-wrap items-center justify-between gap-2.5">
          <div className="flex items-center gap-2 font-mono text-[11px]">
            {draggingOver ? (
              <span className="font-medium text-[var(--cb-accent-text)]">
                Drop screenshot to upload...
              </span>
            ) : feedback ? (
              <span
                className={
                  feedback.kind === 'err'
                    ? 'font-medium text-[var(--cb-danger-text)]'
                    : 'font-medium text-[var(--cb-success-text)]'
                }
              >
                {feedback.text}
              </span>
            ) : (
              <span className="inline-flex items-center gap-1.5 text-[var(--cb-text-faint)]">
                <Upload className="h-3.5 w-3.5 shrink-0" />
                <span>Drop PNG, JPG, or WebP screenshot here (max 2 MB)</span>
              </span>
            )}
          </div>

          <div className="flex items-center gap-2.5">
            <span className="hidden font-mono text-[11px] text-[var(--cb-text-faint)] sm:inline">
              Ctrl+Enter to send
            </span>
            <button
              type="submit"
              disabled={sending || !content.trim()}
              className="cb-btn-primary inline-flex items-center gap-1.5 px-3.5 py-1.5 text-xs font-semibold disabled:opacity-45 cursor-pointer"
            >
              <Send className="h-3.5 w-3.5" />
              <span>{sending ? 'Sending...' : 'Push clip'}</span>
            </button>
          </div>
        </div>
      </form>
    </section>
  );
}
