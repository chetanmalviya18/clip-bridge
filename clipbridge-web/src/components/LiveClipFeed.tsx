import { useEffect, useState, type ComponentType } from 'react';
import {
  Archive,
  ArchiveRestore,
  Check,
  CheckCircle2,
  Clock,
  Code2,
  Copy,
  ExternalLink,
  FileText,
  Image as ImageIcon,
  Inbox,
  Link2,
  Maximize2,
  Pin,
  PinOff,
  Terminal,
  Trash2,
  X,
} from 'lucide-react';
import { clipApi } from '../lib/apiClient';
import type { ClipContentType, ClipStatus, LiveClipItem } from '../types/clip';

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
      <div className="rounded-xl border border-[var(--cb-border)] bg-[var(--cb-surface-subtle)] px-3 py-4 text-xs text-[var(--cb-text-muted)]">
        Screenshot preview unavailable
      </div>
    );
  }

  if (!blobUrl) {
    return (
      <div className="rounded-xl border border-[var(--cb-border)] bg-[var(--cb-surface-subtle)] px-3 py-6 text-center text-xs text-[var(--cb-text-faint)]">
        Loading screenshot...
      </div>
    );
  }

  return (
    <div className="group relative inline-block">
      <button
        type="button"
        onClick={() => onZoom(blobUrl, alt)}
        className="block overflow-hidden rounded-xl border border-[var(--cb-border)] bg-[var(--cb-surface-subtle)] cursor-zoom-in"
      >
        <img src={blobUrl} alt={alt} className="max-h-64 w-auto object-contain" />
      </button>
      <span className="pointer-events-none absolute right-2 top-2 inline-flex items-center gap-1 rounded-lg bg-black/65 px-2 py-1 text-[10px] font-medium text-white opacity-0 transition group-hover:opacity-100">
        <Maximize2 className="h-3 w-3" />
        Zoom
      </span>
    </div>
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

const TYPE_META: Record<
  ClipContentType,
  { label: string; badgeClass: string; Icon: ComponentType<{ className?: string }> }
> = {
  URL: {
    label: 'Link',
    badgeClass: 'bg-sky-500/12 text-sky-700 dark:text-sky-300',
    Icon: Link2,
  },
  COMMAND: {
    label: 'Command',
    badgeClass: 'bg-amber-500/12 text-amber-700 dark:text-amber-300',
    Icon: Terminal,
  },
  CODE: {
    label: 'Code',
    badgeClass: 'bg-indigo-500/12 text-indigo-700 dark:text-indigo-300',
    Icon: Code2,
  },
  IMAGE: {
    label: 'Screenshot',
    badgeClass: 'bg-emerald-500/12 text-emerald-700 dark:text-emerald-300',
    Icon: ImageIcon,
  },
  TEXT: {
    label: 'Note',
    badgeClass: 'bg-[var(--cb-surface-subtle)] text-[var(--cb-text-muted)]',
    Icon: FileText,
  },
};

const STATUS_META: Record<ClipStatus, { label: string; pillClass: string }> = {
  UNOPENED: {
    label: 'Unopened',
    pillClass: 'border-[var(--cb-border)] bg-[var(--cb-surface-subtle)] text-[var(--cb-text)]',
  },
  OPENED: {
    label: 'Opened',
    pillClass: 'border-[var(--cb-accent-soft)] bg-[var(--cb-accent-soft)] text-[var(--cb-accent-text)]',
  },
  APPLIED: {
    label: 'Applied',
    pillClass: 'border-[var(--cb-success-border)] bg-[var(--cb-success-soft)] text-[var(--cb-success-text)]',
  },
  ARCHIVED: {
    label: 'Archived',
    pillClass: 'border-[var(--cb-border)] bg-transparent text-[var(--cb-text-faint)]',
  },
};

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
  const [zoomedImage, setZoomedImage] = useState<{ src: string; alt: string } | null>(null);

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
      <section className="cb-card rounded-2xl p-10 text-center text-xs text-[var(--cb-text-muted)]">
        Loading your ClipBridge vault...
      </section>
    );
  }

  if (clips.length === 0) {
    return (
      <section className="rounded-2xl border border-dashed border-[var(--cb-border-strong)] bg-[var(--cb-surface)] px-6 py-12 text-center">
        <Inbox className="mx-auto h-8 w-8 text-[var(--cb-text-faint)]" />
        <p className="mt-3 text-sm font-semibold">No matching clips in this view</p>
        <p className="mt-1 text-xs text-[var(--cb-text-muted)]">
          Push a link, command, or screenshot above—or switch tabs/search keywords.
        </p>
      </section>
    );
  }

  return (
    <>
      <section className="space-y-3">
        {clips.map((clip) => {
          const isBusy = busyClipUuid === clip.clipUuid;
          const typeMeta = TYPE_META[clip.contentType];
          const statusMeta = STATUS_META[clip.status];
          const TypeIcon = typeMeta.Icon;
          const sourceLabel =
            deviceNamesByUuid[clip.sourceDeviceUuid] ||
            clip.sourceDeviceName ||
            clip.sourceDeviceUuid.slice(0, 8);
          const showFavicon =
            clip.contentType === 'URL' &&
            clip.metadata?.faviconUrl &&
            !hiddenFavicons[clip.clipUuid];

          return (
            <article
              key={clip.clipUuid}
              className={`cb-card rounded-2xl p-4 sm:p-5 transition ${
                clip.isPinned ? 'border-l-4 !border-l-[var(--cb-accent)]' : ''
              }`}
            >
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div className="flex flex-wrap items-center gap-2">
                  <span
                    className={`inline-flex items-center gap-1 rounded-md px-2 py-0.5 text-[11px] font-semibold ${typeMeta.badgeClass}`}
                  >
                    <TypeIcon className="h-3 w-3" />
                    {typeMeta.label}
                  </span>

                  <span
                    className={`rounded-md border px-2 py-0.5 text-[10px] font-semibold ${statusMeta.pillClass}`}
                  >
                    {statusMeta.label}
                  </span>

                  {clip.isPinned && (
                    <span className="inline-flex items-center gap-1 rounded-md bg-[var(--cb-accent-soft)] px-2 py-0.5 text-[10px] font-semibold text-[var(--cb-accent-text)]">
                      <Pin className="h-2.5 w-2.5" />
                      Pinned
                    </span>
                  )}

                  {clip.isOverdue && (
                    <span className="inline-flex items-center gap-1 rounded-md bg-[var(--cb-danger-soft)] px-2 py-0.5 text-[10px] font-semibold text-[var(--cb-danger-text)]">
                      <Clock className="h-2.5 w-2.5" />
                      Overdue &gt;24h
                    </span>
                  )}

                  <span className="text-xs text-[var(--cb-text-faint)]">
                    from <strong className="font-medium text-[var(--cb-text-muted)]">{sourceLabel}</strong>
                  </span>
                </div>

                <time className="text-[11px] text-[var(--cb-text-faint)]">
                  {new Date(clip.createdAt).toLocaleString([], {
                    month: 'short',
                    day: 'numeric',
                    hour: '2-digit',
                    minute: '2-digit',
                  })}
                </time>
              </div>

              {clip.contentType === 'URL' &&
                (clip.metadata?.title || clip.metadata?.domain || clip.metadata?.description) && (
                  <div className="mt-3 rounded-xl border border-[var(--cb-border)] bg-[var(--cb-surface-subtle)] p-3.5">
                    <div className="flex items-start gap-2.5">
                      {showFavicon && (
                        <img
                          src={clip.metadata.faviconUrl}
                          alt=""
                          onError={() =>
                            setHiddenFavicons((prev) => ({ ...prev, [clip.clipUuid]: true }))
                          }
                          className="mt-0.5 h-4 w-4 shrink-0 rounded-xs"
                        />
                      )}
                      <div className="min-w-0 flex-1 space-y-1">
                        {clip.metadata?.title && (
                          <h3 className="text-sm font-semibold leading-snug text-[var(--cb-text)]">
                            {clip.metadata.title}
                          </h3>
                        )}
                        {clip.metadata?.description && (
                          <p className="line-clamp-2 text-xs leading-relaxed text-[var(--cb-text-muted)]">
                            {clip.metadata.description}
                          </p>
                        )}
                        <div className="flex flex-wrap items-center gap-1.5 pt-0.5">
                          {clip.metadata?.domain && (
                            <span className="text-[11px] font-medium text-[var(--cb-accent-text)]">
                              {clip.metadata.domain}
                            </span>
                          )}
                          {clip.metadata?.tags?.map((tag) => (
                            <span
                              key={tag}
                              className="rounded-md border border-[var(--cb-border)] bg-[var(--cb-surface)] px-1.5 py-0.5 text-[10px] font-semibold text-[var(--cb-text-muted)]"
                            >
                              {tag}
                            </span>
                          ))}
                        </div>
                      </div>
                    </div>
                  </div>
                )}

              {clip.contentType !== 'URL' &&
                (clip.metadata?.language || clip.metadata?.lineCount !== undefined) && (
                  <div className="mt-2.5 flex flex-wrap items-center gap-1.5">
                    {clip.metadata?.language && (
                      <span className="rounded-md bg-[var(--cb-surface-subtle)] px-2 py-0.5 font-mono text-[10px] font-medium text-[var(--cb-text-muted)]">
                        {clip.metadata.language}
                      </span>
                    )}
                    {clip.metadata?.lineCount !== undefined && (
                      <span className="rounded-md bg-[var(--cb-surface-subtle)] px-2 py-0.5 text-[10px] text-[var(--cb-text-faint)]">
                        {clip.metadata.lineCount}{' '}
                        {clip.metadata.lineCount === 1 ? 'line' : 'lines'}
                      </span>
                    )}
                  </div>
                )}

              {clip.contentType === 'IMAGE' && clip.metadata?.imageUrl ? (
                <div className="mt-3">
                  <AuthenticatedImage
                    token={token}
                    imageUrl={clip.metadata.imageUrl}
                    alt={clip.rawContent}
                    onZoom={(src, alt) => setZoomedImage({ src, alt })}
                  />
                </div>
              ) : (
                <pre className="mt-3 max-h-48 overflow-auto whitespace-pre-wrap break-words rounded-xl border border-[var(--cb-border)] bg-[var(--cb-surface-subtle)] p-3.5 font-mono text-xs leading-relaxed text-[var(--cb-text)]">
                  {clip.rawContent}
                </pre>
              )}

              <div className="mt-3.5 flex flex-wrap items-center gap-1.5 border-t border-[var(--cb-border)] pt-3">
                {clip.contentType !== 'IMAGE' && (
                  <button
                    type="button"
                    onClick={() => void handleCopy(clip)}
                    className="cb-btn-secondary inline-flex items-center gap-1.5 rounded-lg px-2.5 py-1.5 text-xs font-medium cursor-pointer"
                  >
                    {copiedUuid === clip.clipUuid ? (
                      <>
                        <Check className="h-3.5 w-3.5 text-[var(--cb-success-text)]" />
                        <span className="text-[var(--cb-success-text)]">Copied</span>
                      </>
                    ) : (
                      <>
                        <Copy className="h-3.5 w-3.5 text-[var(--cb-text-muted)]" />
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
                    className="cb-btn-primary inline-flex items-center gap-1.5 rounded-lg px-3 py-1.5 text-xs font-semibold"
                  >
                    <span>Open Link</span>
                    <ExternalLink className="h-3 w-3" />
                  </a>
                )}

                {clip.status !== 'APPLIED' && (
                  <button
                    type="button"
                    disabled={isBusy}
                    onClick={() => void onChangeStatus(clip.clipUuid, 'APPLIED')}
                    className="inline-flex items-center gap-1.5 rounded-lg border border-[var(--cb-success-border)] bg-[var(--cb-success-soft)] px-2.5 py-1.5 text-xs font-medium text-[var(--cb-success-text)] transition hover:opacity-85 disabled:opacity-50 cursor-pointer"
                  >
                    <CheckCircle2 className="h-3.5 w-3.5" />
                    <span>Mark Applied</span>
                  </button>
                )}

                {clip.status !== 'ARCHIVED' ? (
                  <button
                    type="button"
                    disabled={isBusy}
                    onClick={() => void onChangeStatus(clip.clipUuid, 'ARCHIVED')}
                    className="cb-btn-secondary inline-flex items-center gap-1.5 rounded-lg px-2.5 py-1.5 text-xs font-medium text-[var(--cb-text-muted)] disabled:opacity-50 cursor-pointer"
                  >
                    <Archive className="h-3.5 w-3.5" />
                    <span>Archive</span>
                  </button>
                ) : (
                  <button
                    type="button"
                    disabled={isBusy}
                    onClick={() => void onChangeStatus(clip.clipUuid, 'OPENED')}
                    className="cb-btn-secondary inline-flex items-center gap-1.5 rounded-lg px-2.5 py-1.5 text-xs font-medium text-[var(--cb-text-muted)] disabled:opacity-50 cursor-pointer"
                  >
                    <ArchiveRestore className="h-3.5 w-3.5" />
                    <span>Restore</span>
                  </button>
                )}

                <button
                  type="button"
                  disabled={isBusy}
                  onClick={() => void onTogglePin(clip.clipUuid, !clip.isPinned)}
                  className={`inline-flex items-center gap-1.5 rounded-lg border px-2.5 py-1.5 text-xs font-medium transition disabled:opacity-50 cursor-pointer ${
                    clip.isPinned
                      ? 'border-[var(--cb-accent-soft)] bg-[var(--cb-accent-soft)] text-[var(--cb-accent-text)]'
                      : 'cb-btn-secondary text-[var(--cb-text-muted)]'
                  }`}
                >
                  {clip.isPinned ? (
                    <>
                      <PinOff className="h-3.5 w-3.5" />
                      <span>Unpin</span>
                    </>
                  ) : (
                    <>
                      <Pin className="h-3.5 w-3.5" />
                      <span>Pin</span>
                    </>
                  )}
                </button>

                <button
                  type="button"
                  disabled={isBusy}
                  onClick={() => void onDeleteClip(clip.clipUuid)}
                  aria-label="Delete clip"
                  className="ml-auto inline-flex items-center gap-1.5 rounded-lg border border-transparent px-2.5 py-1.5 text-xs font-medium text-[var(--cb-text-faint)] transition hover:border-[var(--cb-danger-border)] hover:bg-[var(--cb-danger-soft)] hover:text-[var(--cb-danger-text)] disabled:opacity-50 cursor-pointer"
                >
                  <Trash2 className="h-3.5 w-3.5" />
                  <span className="hidden sm:inline">Delete</span>
                </button>
              </div>
            </article>
          );
        })}
      </section>

      {zoomedImage && (
        <div
          role="dialog"
          aria-modal="true"
          aria-label="Screenshot preview"
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/75 p-4 backdrop-blur-xs"
          onClick={() => setZoomedImage(null)}
        >
          <div
            className="relative max-h-[90vh] max-w-4xl overflow-auto rounded-2xl border border-[var(--cb-border)] bg-[var(--cb-surface)] p-3 shadow-2xl"
            onClick={(e) => e.stopPropagation()}
          >
            <button
              type="button"
              onClick={() => setZoomedImage(null)}
              aria-label="Close preview"
              className="cb-btn-secondary absolute right-4 top-4 inline-flex h-8 w-8 items-center justify-center rounded-lg cursor-pointer"
            >
              <X className="h-4 w-4" />
            </button>
            <img
              src={zoomedImage.src}
              alt={zoomedImage.alt}
              className="max-h-[82vh] w-auto rounded-xl object-contain"
            />
          </div>
        </div>
      )}
    </>
  );
}
