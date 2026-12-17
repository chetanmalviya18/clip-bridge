import { useEffect, useState } from 'react';
import { clipApi } from '../lib/apiClient';
import type { ClipStatus, LiveClipItem } from '../types/clip';

interface AuthenticatedImageProps {
  token: string;
  imageUrl: string;
  alt: string;
}

function AuthenticatedImage({ token, imageUrl, alt }: AuthenticatedImageProps) {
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
      <div className="rounded-xl border border-slate-800 bg-slate-950 px-3 py-4 text-xs text-slate-400">
        Screenshot preview unavailable
      </div>
    );
  }

  if (!blobUrl) {
    return (
      <div className="rounded-xl border border-slate-800 bg-slate-950 px-3 py-6 text-center text-xs text-slate-500">
        Loading screenshot...
      </div>
    );
  }

  return (
    <img
      src={blobUrl}
      alt={alt}
      className="max-h-72 w-auto rounded-xl border border-slate-800 object-contain bg-slate-950"
    />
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

const TYPE_STYLES: Record<LiveClipItem['contentType'], string> = {
  URL: 'bg-sky-500/15 text-sky-300',
  COMMAND: 'bg-amber-500/15 text-amber-300',
  CODE: 'bg-violet-500/15 text-violet-300',
  IMAGE: 'bg-emerald-500/15 text-emerald-300',
  TEXT: 'bg-slate-700/60 text-slate-300',
};

const STATUS_STYLES: Record<ClipStatus, string> = {
  UNOPENED: 'border-slate-700 bg-slate-800/80 text-slate-200',
  OPENED: 'border-sky-500/30 bg-sky-500/10 text-sky-300',
  APPLIED: 'border-emerald-500/30 bg-emerald-500/10 text-emerald-300',
  ARCHIVED: 'border-slate-800 bg-slate-950 text-slate-500',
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
      <section className="rounded-2xl border border-slate-800 bg-slate-900/40 p-8 text-center text-xs text-slate-400">
        Loading your ClipBridge vault...
      </section>
    );
  }

  if (clips.length === 0) {
    return (
      <section className="rounded-2xl border border-dashed border-slate-800 bg-slate-900/30 p-8 text-center">
        <p className="text-sm font-medium text-slate-300">No matching clips in this view</p>
        <p className="mt-1 text-xs text-slate-500">
          Push a link, command, or screenshot above—or switch tabs/search filters.
        </p>
      </section>
    );
  }

  return (
    <section className="space-y-3">
      {clips.map((clip) => {
        const isBusy = busyClipUuid === clip.clipUuid;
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
            className={`rounded-2xl border p-4 shadow-sm transition ${
              clip.isPinned
                ? 'border-amber-500/40 bg-slate-900/90'
                : 'border-slate-800 bg-slate-900/70'
            }`}
          >
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex flex-wrap items-center gap-2">
                <span
                  className={`rounded-md px-2 py-0.5 text-[11px] font-semibold ${
                    TYPE_STYLES[clip.contentType]
                  }`}
                >
                  {clip.contentType}
                </span>

                <span
                  className={`rounded-md border px-2 py-0.5 text-[10px] font-semibold ${
                    STATUS_STYLES[clip.status]
                  }`}
                >
                  {clip.status}
                </span>

                {clip.isPinned && (
                  <span className="rounded-md bg-amber-500/20 px-2 py-0.5 text-[10px] font-semibold text-amber-300">
                    Pinned
                  </span>
                )}

                {clip.isOverdue && (
                  <span className="rounded-md bg-rose-500/20 px-2 py-0.5 text-[11px] font-semibold text-rose-300">
                    Overdue &gt;24h
                  </span>
                )}

                <span className="text-xs text-slate-400">
                  from <strong className="text-slate-200">{sourceLabel}</strong>
                </span>
              </div>

              <span className="text-[11px] text-slate-500">
                {new Date(clip.createdAt).toLocaleString([], {
                  month: 'short',
                  day: 'numeric',
                  hour: '2-digit',
                  minute: '2-digit',
                })}
              </span>
            </div>

            {clip.contentType === 'URL' && (clip.metadata?.title || clip.metadata?.domain || clip.metadata?.description) && (
              <div className="mt-2.5 rounded-xl border border-slate-800/80 bg-slate-950/60 p-3">
                <div className="flex items-start gap-2.5">
                  {showFavicon && (
                    <img
                      src={clip.metadata.faviconUrl}
                      alt=""
                      onError={() =>
                        setHiddenFavicons((prev) => ({ ...prev, [clip.clipUuid]: true }))
                      }
                      className="mt-0.5 h-4 w-4 shrink-0 rounded-sm"
                    />
                  )}
                  <div className="min-w-0 flex-1 space-y-1">
                    {clip.metadata?.title && (
                      <h3 className="text-sm font-semibold text-white leading-snug">
                        {clip.metadata.title}
                      </h3>
                    )}
                    {clip.metadata?.description && (
                      <p className="text-xs text-slate-400 line-clamp-2">
                        {clip.metadata.description}
                      </p>
                    )}
                    <div className="flex flex-wrap items-center gap-1.5 pt-0.5">
                      {clip.metadata?.domain && (
                        <span className="text-[11px] text-sky-400">{clip.metadata.domain}</span>
                      )}
                      {clip.metadata?.tags?.map((tag) => (
                        <span
                          key={tag}
                          className="rounded-md bg-indigo-500/20 px-1.5 py-0.5 text-[10px] font-semibold text-indigo-300"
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
                <div className="mt-2 flex flex-wrap items-center gap-1.5">
                  {clip.metadata?.language && (
                    <span className="rounded bg-slate-800 px-2 py-0.5 text-[10px] font-mono text-slate-300">
                      {clip.metadata.language}
                    </span>
                  )}
                  {clip.metadata?.lineCount !== undefined && (
                    <span className="rounded bg-slate-800 px-2 py-0.5 text-[10px] text-slate-400">
                      {clip.metadata.lineCount} {clip.metadata.lineCount === 1 ? 'line' : 'lines'}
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
                />
              </div>
            ) : (
              <pre className="mt-2.5 max-h-48 overflow-auto whitespace-pre-wrap break-words rounded-xl bg-slate-950 p-3 font-mono text-xs text-slate-200">
                {clip.rawContent}
              </pre>
            )}

            <div className="mt-3 flex flex-wrap items-center gap-2">
              {clip.contentType !== 'IMAGE' && (
                <button
                  type="button"
                  onClick={() => void handleCopy(clip)}
                  className="rounded-lg border border-slate-700 bg-slate-950 px-3 py-1.5 text-xs font-medium text-slate-200 hover:bg-slate-800 cursor-pointer"
                >
                  {copiedUuid === clip.clipUuid ? 'Copied!' : 'Copy'}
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
                  className="rounded-lg bg-sky-500/15 px-3 py-1.5 text-xs font-medium text-sky-300 hover:bg-sky-500/25"
                >
                  Open Link
                </a>
              )}

              {clip.status !== 'APPLIED' && (
                <button
                  type="button"
                  disabled={isBusy}
                  onClick={() => void onChangeStatus(clip.clipUuid, 'APPLIED')}
                  className="rounded-lg border border-emerald-500/30 bg-emerald-500/10 px-3 py-1.5 text-xs font-medium text-emerald-300 hover:bg-emerald-500/20 disabled:opacity-50 cursor-pointer"
                >
                  Mark Applied
                </button>
              )}

              {clip.status !== 'ARCHIVED' ? (
                <button
                  type="button"
                  disabled={isBusy}
                  onClick={() => void onChangeStatus(clip.clipUuid, 'ARCHIVED')}
                  className="rounded-lg border border-slate-700 px-3 py-1.5 text-xs font-medium text-slate-300 hover:bg-slate-800 disabled:opacity-50 cursor-pointer"
                >
                  Archive
                </button>
              ) : (
                <button
                  type="button"
                  disabled={isBusy}
                  onClick={() => void onChangeStatus(clip.clipUuid, 'OPENED')}
                  className="rounded-lg border border-slate-700 px-3 py-1.5 text-xs font-medium text-slate-300 hover:bg-slate-800 disabled:opacity-50 cursor-pointer"
                >
                  Restore
                </button>
              )}

              <button
                type="button"
                disabled={isBusy}
                onClick={() => void onTogglePin(clip.clipUuid, !clip.isPinned)}
                className="rounded-lg border border-amber-500/30 bg-amber-500/10 px-3 py-1.5 text-xs font-medium text-amber-200 hover:bg-amber-500/20 disabled:opacity-50 cursor-pointer"
              >
                {clip.isPinned ? 'Unpin' : 'Pin'}
              </button>

              <button
                type="button"
                disabled={isBusy}
                onClick={() => void onDeleteClip(clip.clipUuid)}
                className="ml-auto rounded-lg border border-rose-500/30 bg-rose-500/10 px-3 py-1.5 text-xs font-medium text-rose-300 hover:bg-rose-500/20 disabled:opacity-50 cursor-pointer"
              >
                Delete
              </button>
            </div>
          </article>
        );
      })}
    </section>
  );
}
