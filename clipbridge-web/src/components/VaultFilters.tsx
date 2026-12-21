import { useEffect, useState } from 'react';
import { ArrowRight, Clock, Search, X } from 'lucide-react';
import type { VaultTabKey } from '../types/clip';

interface VaultFiltersProps {
  activeTab: VaultTabKey;
  onTabChange: (tab: VaultTabKey) => void;
  searchQuery: string;
  onSearchChange: (q: string) => void;
  overdueCount: number;
  totalCount?: number;
}

const TABS: { key: VaultTabKey; label: string }[] = [
  { key: 'ALL', label: 'All' },
  { key: 'UNOPENED', label: 'Unopened' },
  { key: 'OVERDUE', label: 'Overdue >24h' },
  { key: 'CODE_CMD', label: 'Code & Cmd' },
  { key: 'APPLIED', label: 'Applied' },
  { key: 'ARCHIVED', label: 'Archived' },
];

export function VaultFilters({
  activeTab,
  onTabChange,
  searchQuery,
  onSearchChange,
  overdueCount,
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

  return (
    <section className="space-y-3">
      {overdueCount > 0 && activeTab !== 'OVERDUE' && (
        <div className="cb-panel flex flex-wrap items-center justify-between gap-3 border-l-[3px] !border-l-[var(--cb-warning)] bg-[var(--cb-warning-soft)] px-4 py-2.5 text-xs text-[var(--cb-warning-text)]">
          <div className="flex items-center gap-2">
            <Clock className="h-3.5 w-3.5 shrink-0" />
            <span>
              <strong className="font-semibold">{overdueCount}</strong> unopened{' '}
              {overdueCount === 1 ? 'link has' : 'links have'} been waiting over 24 hours.
            </span>
          </div>
          <button
            type="button"
            onClick={() => onTabChange('OVERDUE')}
            className="cb-btn-secondary inline-flex items-center gap-1.5 px-2.5 py-1 text-xs font-semibold cursor-pointer"
          >
            <span>Review overdue</span>
            <ArrowRight className="h-3 w-3" />
          </button>
        </div>
      )}

      {/* Mobile horizontal filter strip (hidden on desktop where sidebar holds navigation) */}
      <div
        role="tablist"
        aria-label="Clip vault filter tabs"
        className="flex items-center gap-1 overflow-x-auto border-b border-[var(--cb-border)] lg:hidden"
      >
        {TABS.map((tab) => {
          const selected = activeTab === tab.key;
          return (
            <button
              key={tab.key}
              role="tab"
              aria-selected={selected}
              type="button"
              onClick={() => onTabChange(tab.key)}
              className={`-mb-px inline-flex shrink-0 items-center gap-1.5 border-b-2 px-3 py-2 text-xs font-medium transition cursor-pointer ${
                selected
                  ? 'border-[var(--cb-accent)] text-[var(--cb-text)] font-semibold'
                  : 'border-transparent text-[var(--cb-text-muted)] hover:text-[var(--cb-text)]'
              }`}
            >
              <span>{tab.label}</span>
              {tab.key === 'OVERDUE' && overdueCount > 0 && (
                <span className="font-mono text-[10px] font-semibold text-[var(--cb-warning-text)]">
                  ({overdueCount})
                </span>
              )}
            </button>
          );
        })}
      </div>

      {/* Search + Count toolbar */}
      <div className="flex flex-col gap-2.5 sm:flex-row sm:items-center sm:justify-between">
        <div className="relative w-full sm:max-w-sm">
          <Search className="pointer-events-none absolute left-3 top-1/2 h-3.5 w-3.5 -translate-y-1/2 text-[var(--cb-text-faint)]" />
          <input
            type="search"
            value={draftSearch}
            onChange={(e) => setDraftSearch(e.target.value)}
            placeholder="Search links, titles, code..."
            aria-label="Search vault clips"
            className="cb-input w-full py-1.5 pl-8 pr-8 text-xs"
          />
          {draftSearch && (
            <button
              type="button"
              onClick={() => {
                setDraftSearch('');
                onSearchChange('');
              }}
              aria-label="Clear search"
              className="absolute right-2 top-1/2 -translate-y-1/2 rounded p-0.5 text-[var(--cb-text-faint)] hover:text-[var(--cb-text)] cursor-pointer"
            >
              <X className="h-3.5 w-3.5" />
            </button>
          )}
        </div>

        {typeof totalCount === 'number' && (
          <p className="font-mono text-[11px] text-[var(--cb-text-muted)]">
            {totalCount} {totalCount === 1 ? 'item' : 'items'}
          </p>
        )}
      </div>
    </section>
  );
}
