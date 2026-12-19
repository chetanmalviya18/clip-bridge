import { useEffect, useState } from 'react';
import { ArrowRight, Clock, Search, X } from 'lucide-react';
import type { VaultTabKey } from '../types/clip';

interface VaultFiltersProps {
  activeTab: VaultTabKey;
  onTabChange: (tab: VaultTabKey) => void;
  searchQuery: string;
  onSearchChange: (q: string) => void;
  overdueCount: number;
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
        <div className="flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-[var(--cb-warning-border)] bg-[var(--cb-warning-soft)] px-4 py-3 text-xs text-[var(--cb-warning-text)]">
          <div className="flex items-center gap-2.5">
            <Clock className="h-4 w-4 shrink-0" />
            <span>
              <strong>{overdueCount}</strong> unopened{' '}
              {overdueCount === 1 ? 'link has' : 'links have'} been waiting for over 24 hours.
            </span>
          </div>
          <button
            type="button"
            onClick={() => onTabChange('OVERDUE')}
            className="inline-flex items-center gap-1.5 rounded-lg bg-white/80 px-3 py-1.5 text-xs font-semibold text-amber-900 shadow-xs transition hover:bg-white cursor-pointer"
          >
            <span>Review Overdue</span>
            <ArrowRight className="h-3.5 w-3.5" />
          </button>
        </div>
      )}

      <div className="flex flex-col gap-3 md:flex-row md:items-center md:justify-between">
        <div
          role="tablist"
          aria-label="Clip vault filter tabs"
          className="flex items-center gap-1 overflow-x-auto rounded-xl border border-[var(--cb-border)] bg-[var(--cb-surface)] p-1 shadow-xs"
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
                className={`inline-flex shrink-0 items-center gap-1.5 rounded-lg px-3 py-1.5 text-xs font-medium transition cursor-pointer ${
                  selected
                    ? 'bg-[var(--cb-accent-soft)] text-[var(--cb-accent-text)] font-semibold'
                    : 'text-[var(--cb-text-muted)] hover:bg-[var(--cb-surface-subtle)] hover:text-[var(--cb-text)]'
                }`}
              >
                <span>{tab.label}</span>
                {tab.key === 'OVERDUE' && overdueCount > 0 && (
                  <span className="rounded-full bg-[var(--cb-danger-soft)] px-1.5 py-0.5 text-[10px] font-bold text-[var(--cb-danger-text)]">
                    {overdueCount}
                  </span>
                )}
              </button>
            );
          })}
        </div>

        <div className="relative w-full md:w-72">
          <Search className="pointer-events-none absolute left-3 top-1/2 h-3.5 w-3.5 -translate-y-1/2 text-[var(--cb-text-faint)]" />
          <input
            type="search"
            value={draftSearch}
            onChange={(e) => setDraftSearch(e.target.value)}
            placeholder="Search links, titles, code..."
            aria-label="Search vault clips"
            className="cb-input w-full rounded-xl py-2 pl-9 pr-8 text-xs"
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
      </div>
    </section>
  );
}
