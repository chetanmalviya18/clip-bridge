import { useEffect, useState } from 'react';
import { Search, X } from 'lucide-react';
import type { VaultTabKey } from '../types/clip';

interface VaultFiltersProps {
  activeTab: VaultTabKey;
  onTabChange: (tab: VaultTabKey) => void;
  searchQuery: string;
  onSearchChange: (q: string) => void;
  overdueCount: number;
  showingCount?: number;
  totalCount?: number;
}

const TABS: { key: VaultTabKey; label: string }[] = [
  { key: 'ALL', label: 'All clips' },
  { key: 'UNOPENED', label: 'Unopened' },
  { key: 'OVERDUE', label: 'Overdue >24h' },
  { key: 'CODE_CMD', label: 'Code & cmd' },
  { key: 'APPLIED', label: 'Applied' },
  { key: 'ARCHIVED', label: 'Archived' },
];

export function VaultFilters({
  activeTab,
  onTabChange,
  searchQuery,
  onSearchChange,
  overdueCount,
  showingCount,
  totalCount,
}: VaultFiltersProps) {
  const [draftSearch, setDraftSearch] = useState(searchQuery);

  useEffect(() => {
    setDraftSearch(searchQuery);
  }, [searchQuery]);

  useEffect(() => {
    const timer = window.setTimeout(() => {
      if (draftSearch !== searchQuery) {
        onSearchChange(draftSearch);
      }
    }, 300);
    return () => window.clearTimeout(timer);
  }, [draftSearch, searchQuery, onSearchChange]);

  const countLabel =
    typeof totalCount === 'number'
      ? typeof showingCount === 'number' && showingCount < totalCount
        ? `Showing ${showingCount} of ${totalCount} clips`
        : `${totalCount} ${totalCount === 1 ? 'clip' : 'clips'}`
      : null;

  return (
    <section className="space-y-3">
      {/* Mobile horizontally scrollable filter chips */}
      <div
        role="tablist"
        aria-label="Clip vault filter tabs"
        className="flex items-center gap-1.5 overflow-x-auto pb-1 lg:hidden"
      >
        {TABS.map((tab) => {
          const selected = activeTab === tab.key;
          const isOverdue = tab.key === 'OVERDUE' && overdueCount > 0;
          return (
            <button
              key={tab.key}
              role="tab"
              aria-selected={selected}
              type="button"
              onClick={() => onTabChange(tab.key)}
              className={`shrink-0 rounded-[6px] border px-3 py-1.5 text-xs font-medium transition cursor-pointer ${
                selected
                  ? 'border-transparent bg-[var(--cb-accent)] text-[var(--cb-accent-fg)] font-semibold'
                  : isOverdue
                    ? 'border-[var(--cb-warning-border)] bg-[var(--cb-warning-soft)] text-[var(--cb-warning-text)]'
                    : 'border-[var(--cb-border)] bg-[var(--cb-surface)] text-[var(--cb-text-muted)] hover:text-[var(--cb-text)]'
              }`}
            >
              {tab.label}
              {isOverdue ? ` (${overdueCount})` : ''}
            </button>
          );
        })}
      </div>

      {/* Slim copper-dot overdue reminder strip */}
      {overdueCount > 0 && activeTab !== 'OVERDUE' && (
        <div className="flex flex-wrap items-center justify-between gap-3 rounded-[6px] border border-[var(--cb-warning-border)] bg-[var(--cb-warning-soft)] px-3.5 py-2.5 text-xs">
          <div className="flex items-center gap-2.5 text-[var(--cb-text)]">
            <span className="h-2 w-2 shrink-0 rounded-full bg-[var(--cb-warning)]" />
            <span>
              {overdueCount} saved {overdueCount === 1 ? 'link is' : 'links are'} unopened past 24
              hours.
            </span>
          </div>
          <button
            type="button"
            onClick={() => onTabChange('OVERDUE')}
            className="font-semibold text-[var(--cb-warning-text)] hover:underline cursor-pointer"
          >
            Review overdue
          </button>
        </div>
      )}

      {/* Search + monospace item counter */}
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="relative min-w-[220px] flex-1">
          <Search className="pointer-events-none absolute left-3 top-1/2 h-3.5 w-3.5 -translate-y-1/2 text-[var(--cb-text-faint)]" />
          <input
            type="search"
            value={draftSearch}
            onChange={(e) => setDraftSearch(e.target.value)}
            placeholder="Search links, commands, domains, notes..."
            aria-label="Search vault clips"
            className="cb-input w-full py-1.5 pl-9 pr-8 text-xs"
          />
          {draftSearch && (
            <button
              type="button"
              onClick={() => {
                setDraftSearch('');
                onSearchChange('');
              }}
              aria-label="Clear search"
              className="absolute right-2.5 top-1/2 -translate-y-1/2 rounded p-0.5 text-[var(--cb-text-faint)] hover:text-[var(--cb-text)] cursor-pointer"
            >
              <X className="h-3.5 w-3.5" />
            </button>
          )}
        </div>

        {countLabel && (
          <p className="font-mono text-[11px] tabular-nums text-[var(--cb-text-muted)]">
            {countLabel}
          </p>
        )}
      </div>
    </section>
  );
}
