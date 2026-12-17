import { useEffect, useState } from 'react';
import { clipApi } from '../lib/apiClient';
import type { LiveClipItem } from '../types/clip';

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
}

const TYPE_STYLES: Record<LiveClipItem['contentType'], string> = {
  URL: 'bg-sky-500/15 text-sky-300',
  COMMAND: 'bg-amber-500/15 text-amber-300',
  CODE: 'bg-violet-500/15 text-violet-300',
  IMAGE: 'bg-emerald-500/15 text-emerald-300',
  TEXT: 'bg-slate-700/60 text-slate-300',
};

export function LiveClipFeed({ token, clips }: LiveClipFeedProps) {
  const [copiedUuid, setCopiedUuid] = useState<string | null>(null);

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

  if (clips.length === 0) {
    return (
      <section className="rounded-2xl border border-dashed border-slate-800 bg-slate-900/30 p-8 text-center">
        <p className="text-sm font-medium text-slate-300">No live clips yet in this session</p>
        <p className="mt-1 text-xs text-slate-500">
          Push a link, command, or screenshot above—or share from another paired device.
        </p>
      </section>
    );
  }

  return (
    <section className="space-y-3">
      {clips.map((clip) => (
        <article
          key={clip.clipUuid}
          className="rounded-2xl border border-slate-800 bg-slate-900/70 p-4 shadow-sm"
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
              {clip.isOverdue && (
                <span className="rounded-md bg-rose-500/20 px-2 py-0.5 text-[11px] font-semibold text-rose-300">
                  Overdue &gt;24h
                </span>
              )}
              <span className="text-xs text-slate-400">
                from <strong className="text-slate-200">{clip.sourceDeviceName}</strong>
              </span>
            </div>

            <span className="text-[11px] text-slate-500">
              {new Date(clip.createdAt).toLocaleTimeString([], {
                hour: '2-digit',
                minute: '2-digit',
              })}
            </span>
          </div>

          {clip.metadata?.title && (
            <h3 className="mt-2 text-sm font-semibold text-white">{clip.metadata.title}</h3>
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
                className="rounded-lg bg-sky-500/15 px-3 py-1.5 text-xs font-medium text-sky-300 hover:bg-sky-500/25"
              >
                Open Link
              </a>
            )}
          </div>
        </article>
      ))}
    </section>
  );
}
