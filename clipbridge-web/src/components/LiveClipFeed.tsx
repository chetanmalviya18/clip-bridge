import { useEffect, useState } from 'react';
import {
  Check,
  CheckCircle2,
  Copy,
  ExternalLink,
  Globe,
  Inbox,
  Maximize2,
  Pin,
  X,
} from 'lucide-react';
import { clipApi } from '../lib/apiClient';
import type { ClipStatus, LiveClipItem } from '../types/clip';

interface AuthenticatedImageProps {
  token: string;
  imageUrl: string;
  alt: string;
  onZoom: (src: string, alt: string) => void;
}

function AuthenticatedImage({ token, imageUrl, alt, onZoom }: AuthenticatedImageProps) {
  const [blobUrl, setBlobUrl] = useState<string | null>(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    let active = true;
    let createdUrl: string | null = null;

    clipApi
      .fetchImageBlobUrl(token, imageUrl)
      .then((url) => {
        if (!active) {
          URL.revokeObjectURL(url);
          return;
        }
        createdUrl = url;
        setBlobUrl(url);
      })
      .catch(() => {
        if (active) setFailed(true);
      });

    return () => {
      active = false;
      if (createdUrl) {
        URL.revokeObjectURL(createdUrl);
      }
    };
  }, [token, imageUrl]);

  if (failed) {
    return (
      <div className="rounded-[6px] border border-[var(--cb-border)] bg-[var(--cb-surface-subtle)] px-3 py-4 text-xs text-[var(--cb-text-muted)]">
        Screenshot preview unavailable
      </div>
    );
  }

  if (!blobUrl) {
    return (
      <div className="rounded-[6px] border border-[var(--cb-border)] bg-[var(--cb-surface-subtle)] px-3 py-6 text-center font-mono text-xs text-[var(--cb-text-faint)]">
        Loading screenshot...
      </div>
    );
  }

  return (
    <button
      type="button"
      onClick={() => onZoom(blobUrl, alt)}
      className="group relative block w-full overflow-hidden rounded-[6px] border border-[var(--cb-border)] bg-[var(--cb-surface-subtle)] text-left cursor-zoom-in"
    >
      <img
        src={blobUrl}
        alt={alt}
        className="max-h-60 w-full object-contain transition-transform duration-150 group-hover:scale-[1.01]"
      />
      <span className="pointer-events-none absolute bottom-2.5 right-2.5 inline-flex items-center gap-1 rounded-[4px] border border-white/20 bg-black/75 px-2 py-1 font-mono text-[11px] font-medium text-white">
        <Maximize2 className="h-3 w-3" />
        <span>Inspect</span>
      </span>
    </button>
  );
}

interface LiveClipFeedProps {
  token: string;
  clips: LiveClipItem[];
  deviceNamesByUuid: Record<string, string>;
  loading?: boolean;
  busyClipUuid?: string | null;
  onChangeStatus: (clipUuid: string, status: ClipStatus) => Promise<void>;
  onTogglePin: (clipUuid: string, pinned: boolean) => Promise<void>;
  onDeleteClip: (clipUuid: string) => Promise<void>;
}

const STATUS_LABEL: Record<ClipStatus, string> = {
  UNOPENED: 'Unopened',
  OPENED: 'Opened',
  APPLIED: 'Applied',
  ARCHIVED: 'Archived',
};

function formatImageMeta(mimeType?: string, sizeBytes?: number): string | null {
  const parts: string[] = [];
  if (mimeType) {
    const ext = mimeType.split('/').pop()?.toUpperCase();
    if (ext) parts.push(ext);
  }
  if (typeof sizeBytes === 'number' && sizeBytes > 0) {
    parts.push(`${Math.max(1, Math.round(sizeBytes / 1024))} KB`);
  }
  return parts.length > 0 ? parts.join(' · ') : null;
}

export function LiveClipFeed({
  token,
  clips,
  deviceNamesByUuid,
  loading = false,
  busyClipUuid = null,
  onChangeStatus,
  onTogglePin,
  onDeleteClip,
}: LiveClipFeedProps) {
  const [copiedUuid, setCopiedUuid] = useState<string | null>(null);
  const [hiddenFavicons, setHiddenFavicons] = useState<Record<string, boolean>>({});
  const [zoomedImage, setZoomedImage] = useState<{
    src: string;
    alt: string;
    subtitle: string;
  } | null>(null);

  useEffect(() => {
    if (!zoomedImage) return;
    function onKeyDown(e: KeyboardEvent) {
      if (e.key === 'Escape') setZoomedImage(null);
    }
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [zoomedImage]);

  async function handleCopy(clip: LiveClipItem) {
    try {
      await navigator.clipboard.writeText(clip.rawContent);
      setCopiedUuid(clip.clipUuid);
      window.setTimeout(() => {
        setCopiedUuid((prev) => (prev === clip.clipUuid ? null : prev));
      }, 2000);
    } catch {
      // Clipboard blocked
    }
  }

  if (loading && clips.length === 0) {
    return (
      <section className="cb-panel p-10 text-center font-mono text-xs text-[var(--cb-text-muted)]">
        Loading your ClipBridge vault...
      </section>
    );
  }

  if (clips.length === 0) {
    return (
      <section className="cb-panel border-dashed px-6 py-12 text-center">
        <Inbox className="mx-auto h-7 w-7 text-[var(--cb-text-faint)]" />
        <p className="mt-3 text-sm font-semibold text-[var(--cb-text)]">
          No matching clips in this view
        </p>
        <p className="mt-1 text-xs text-[var(--cb-text-muted)]">
          Dispatch a link, command, or screenshot above—or adjust your filter and search.
        </p>
      </section>
    );
  }

  return (
    <>
      <section aria-label="Clip feed" className="space-y-3">
        {clips.map((clip) => {
          const isBusy = busyClipUuid === clip.clipUuid;
          const sourceLabel =
            deviceNamesByUuid[clip.sourceDeviceUuid] ||
            clip.sourceDeviceName ||
            clip.sourceDeviceUuid.slice(0, 8);
          const formattedTime = new Date(clip.createdAt).toLocaleString([], {
            month: 'short',
            day: 'numeric',
            hour: '2-digit',
            minute: '2-digit',
          });
          const showFavicon =
            clip.contentType === 'URL' &&
            clip.metadata?.faviconUrl &&
            !hiddenFavicons[clip.clipUuid];
          const imageMeta =
            clip.contentType === 'IMAGE'
              ? formatImageMeta(clip.metadata?.mimeType, clip.metadata?.sizeBytes)
              : null;
          const lineCount =
            clip.metadata?.lineCount ?? Math.max(1, clip.rawContent.split('\n').length);
          const codeLang =
            clip.metadata?.language ||
            (clip.contentType === 'COMMAND' ? 'shell' : 'code');

          return (
            <article
              key={clip.clipUuid}
              className={`cb-panel p-4 flex flex-col gap-3 ${
                clip.isPinned ? 'border-l-2 !border-l-[var(--cb-accent)]' : ''
              }`}
            >
              {/* Metadata Header */}
              <header className="flex flex-wrap items-center justify-between gap-2">
                <div className="flex flex-wrap items-center gap-1.5 font-mono text-[11px] text-[var(--cb-text-muted)]">
                  {clip.isPinned && (
                    <Pin
                      className="h-3 w-3 text-[var(--cb-accent-text)]"
                      aria-label="Pinned"
                    />
                  )}
                  <span>{clip.contentType}</span>
                  <span>&middot;</span>
                  {clip.isOverdue ? (
                    <span className="font-semibold text-[var(--cb-warning-text)]">
                      Overdue &gt;24h
                    </span>
                  ) : (
                    <span
                      className={
                        clip.status === 'APPLIED'
                          ? 'text-[var(--cb-success-text)]'
                          : undefined
                      }
                    >
                      {STATUS_LABEL[clip.status]}
                    </span>
                  )}
                  <span>&middot;</span>
                  <span>from {sourceLabel}</span>
                  <span>&middot;</span>
                  <time>{formattedTime}</time>
                </div>

                {clip.contentType === 'URL' &&
                  clip.metadata?.tags &&
                  clip.metadata.tags.length > 0 && (
                    <div className="flex flex-wrap items-center gap-1.5">
                      {clip.metadata.tags.map((tag) => (
                        <span
                          key={tag}
                          className="rounded-[4px] border border-[var(--cb-border)] px-2 py-0.5 font-mono text-[11px] text-[var(--cb-text-muted)]"
                        >
                          {tag}
                        </span>
                      ))}
                    </div>
                  )}

                {imageMeta && (
                  <span className="font-mono text-[11px] tabular-nums text-[var(--cb-text-muted)]">
                    {imageMeta}
                  </span>
                )}
              </header>

              {/* Body by Clip Content Type */}
              {clip.contentType === 'URL' ? (
                <div className="flex items-start gap-3">
                  <div className="mt-0.5 flex h-8 w-8 shrink-0 items-center justify-center rounded-[6px] border border-[var(--cb-border)] bg-[var(--cb-surface-subtle)]">
                    {showFavicon ? (
                      <img
                        src={clip.metadata.faviconUrl}
                        alt=""
                        onError={() =>
                          setHiddenFavicons((prev) => ({ ...prev, [clip.clipUuid]: true }))
                        }
                        className="h-4 w-4 rounded-[2px]"
                      />
                    ) : (
                      <Globe
                        className={`h-4 w-4 ${
                          clip.isOverdue
                            ? 'text-[var(--cb-warning-text)]'
                            : 'text-[var(--cb-accent-text)]'
                        }`}
                      />
                    )}
                  </div>
                  <div className="min-w-0 flex-1 space-y-1">
                    <h3 className="text-[14px] font-semibold leading-snug text-[var(--cb-text)] break-words">
                      {clip.metadata?.title || clip.rawContent}
                    </h3>
                    {clip.metadata?.description && (
                      <p className="line-clamp-2 text-[13px] leading-snug text-[var(--cb-text-muted)]">
                        {clip.metadata.description}
                      </p>
                    )}
                    <a
                      href={clip.rawContent}
                      target="_blank"
                      rel="noopener noreferrer"
                      onClick={() => {
                        if (clip.status === 'UNOPENED') {
                          void onChangeStatus(clip.clipUuid, 'OPENED');
                        }
                      }}
                      className="inline-block max-w-full truncate font-mono text-[11px] text-[var(--cb-accent-text)] hover:underline"
                    >
                      {clip.metadata?.domain || clip.rawContent}
                    </a>
                  </div>
                </div>
              ) : clip.contentType === 'IMAGE' && clip.metadata?.imageUrl ? (
                <AuthenticatedImage
                  token={token}
                  imageUrl={clip.metadata.imageUrl}
                  alt={clip.rawContent}
                  onZoom={(src, alt) =>
                    setZoomedImage({
                      src,
                      alt,
                      subtitle: `IMAGE · from ${sourceLabel}${imageMeta ? ` · ${imageMeta}` : ''}`,
                    })
                  }
                />
              ) : clip.contentType === 'COMMAND' || clip.contentType === 'CODE' ? (
                <div className="overflow-hidden rounded-[6px] border border-[var(--cb-border)] bg-[var(--cb-surface-subtle)]">
                  <div className="flex items-center justify-between border-b border-[var(--cb-border)] px-3 py-1.5 font-mono text-[11px] text-[var(--cb-text-muted)]">
                    <span>{codeLang}</span>
                    <span className="tabular-nums">
                      {lineCount} {lineCount === 1 ? 'line' : 'lines'}
                    </span>
                  </div>
                  <pre className="max-h-52 overflow-auto whitespace-pre-wrap break-words px-3 py-2.5 font-mono text-xs leading-relaxed text-[var(--cb-text)]">
                    <code>{clip.rawContent}</code>
                  </pre>
                </div>
              ) : (
                <p className="max-w-prose whitespace-pre-wrap break-words text-[13px] leading-relaxed text-[var(--cb-text)]">
                  {clip.rawContent}
                </p>
              )}

              {/* Left / Right Baseline Actions */}
              <footer className="flex flex-wrap items-center justify-between gap-2 border-t border-[var(--cb-border)] pt-2.5">
                <div className="flex flex-wrap items-center gap-1">
                  {clip.contentType !== 'IMAGE' && (
                    <button
                      type="button"
                      onClick={() => void handleCopy(clip)}
                      className="cb-btn-quiet inline-flex items-center gap-1.5 px-2.5 py-1 text-xs font-medium cursor-pointer"
                    >
                      {copiedUuid === clip.clipUuid ? (
                        <>
                          <Check className="h-3.5 w-3.5 text-[var(--cb-success-text)]" />
                          <span className="text-[var(--cb-success-text)]">Copied</span>
                        </>
                      ) : (
                        <>
                          <Copy className="h-3.5 w-3.5" />
                          <span>Copy</span>
                        </>
                      )}
                    </button>
                  )}

                  {clip.contentType === 'URL' && (
                    <a
                      href={clip.rawContent}
                      target="_blank"
                      rel="noopener noreferrer"
                      onClick={() => {
                        if (clip.status === 'UNOPENED') {
                          void onChangeStatus(clip.clipUuid, 'OPENED');
                        }
                      }}
                      className="cb-btn-quiet inline-flex items-center gap-1.5 px-2.5 py-1 text-xs font-medium"
                    >
                      <ExternalLink className="h-3.5 w-3.5" />
                      <span>Open link</span>
                    </a>
                  )}

                  {clip.status !== 'APPLIED' && (
                    <button
                      type="button"
                      disabled={isBusy}
                      onClick={() => void onChangeStatus(clip.clipUuid, 'APPLIED')}
                      className="cb-btn-quiet inline-flex items-center gap-1.5 px-2.5 py-1 text-xs font-medium text-[var(--cb-accent-text)] disabled:opacity-50 cursor-pointer"
                    >
                      <CheckCircle2 className="h-3.5 w-3.5" />
                      <span>Mark applied</span>
                    </button>
                  )}
                </div>

                <div className="flex items-center gap-1">
                  {clip.status !== 'ARCHIVED' ? (
                    <button
                      type="button"
                      disabled={isBusy}
                      onClick={() => void onChangeStatus(clip.clipUuid, 'ARCHIVED')}
                      className="cb-btn-quiet px-2 py-1 text-xs font-medium disabled:opacity-50 cursor-pointer"
                    >
                      Archive
                    </button>
                  ) : (
                    <button
                      type="button"
                      disabled={isBusy}
                      onClick={() => void onChangeStatus(clip.clipUuid, 'OPENED')}
                      className="cb-btn-quiet px-2 py-1 text-xs font-medium disabled:opacity-50 cursor-pointer"
                    >
                      Restore
                    </button>
                  )}

                  <button
                    type="button"
                    disabled={isBusy}
                    onClick={() => void onTogglePin(clip.clipUuid, !clip.isPinned)}
                    className={`cb-btn-quiet px-2 py-1 text-xs font-medium disabled:opacity-50 cursor-pointer ${
                      clip.isPinned ? 'text-[var(--cb-accent-text)]' : ''
                    }`}
                  >
                    {clip.isPinned ? 'Unpin' : 'Pin'}
                  </button>

                  <button
                    type="button"
                    disabled={isBusy}
                    onClick={() => void onDeleteClip(clip.clipUuid)}
                    aria-label="Delete clip"
                    className="rounded-[6px] px-2 py-1 text-xs font-medium text-[var(--cb-danger-text)] transition hover:bg-[var(--cb-danger-soft)] disabled:opacity-50 cursor-pointer"
                  >
                    Delete
                  </button>
                </div>
              </footer>
            </article>
          );
        })}
      </section>

      {zoomedImage && (
        <div
          role="dialog"
          aria-modal="true"
          aria-label="Screenshot preview"
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/80 p-4 sm:p-8"
          onClick={() => setZoomedImage(null)}
        >
          <div
            className="flex max-h-[90vh] w-full max-w-4xl flex-col gap-3 rounded-[6px] border border-[var(--cb-border)] bg-[var(--cb-surface)] p-4"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-center justify-between gap-3">
              <span className="font-mono text-xs text-[var(--cb-text-muted)]">
                {zoomedImage.subtitle}
              </span>
              <button
                type="button"
                onClick={() => setZoomedImage(null)}
                aria-label="Close preview"
                className="cb-btn-secondary inline-flex h-8 w-8 items-center justify-center cursor-pointer"
              >
                <X className="h-4 w-4" />
              </button>
            </div>
            <img
              src={zoomedImage.src}
              alt={zoomedImage.alt}
              className="max-h-[75vh] w-full rounded-[6px] border border-[var(--cb-border)] object-contain"
            />
          </div>
        </div>
      )}
    </>
  );
}
