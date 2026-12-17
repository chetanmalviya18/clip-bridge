import { useEffect, useState } from 'react';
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
        <div className="flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-rose-500/40 bg-rose-500/10 px-4 py-3 text-xs text-rose-200">
          <span>
            You have <strong>{overdueCount}</strong> unopened{' '}
            {overdueCount === 1 ? 'link' : 'links'} waiting for over 24 hours.
          </span>
          <button
            type="button"
            onClick={() => onTabChange('OVERDUE')}
            className="rounded-lg bg-rose-500/25 px-3 py-1.5 font-semibold text-rose-100 hover:bg-rose-500/35 cursor-pointer"
          >
            Review Overdue Links
          </button>
        </div>
      )}

      <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
        <div className="flex flex-wrap items-center gap-1.5">
          {TABS.map((tab) => {
            const selected = activeTab === tab.key;
            return (
              <button
                key={tab.key}
                type="button"
                onClick={() => onTabChange(tab.key)}
                className={`inline-flex items-center gap-1.5 rounded-xl px-3 py-1.5 text-xs font-medium transition cursor-pointer ${
                  selected
                    ? 'bg-sky-500 text-slate-950 font-semibold'
                    : 'border border-slate-800 bg-slate-900/70 text-slate-300 hover:bg-slate-800'
                }`}
              >
                <span>{tab.label}</span>
                {tab.key === 'OVERDUE' && overdueCount > 0 && (
                  <span
                    className={`rounded-full px-1.5 py-0.5 text-[10px] font-bold ${
                      selected
                        ? 'bg-slate-950/20 text-slate-950'
                        : 'bg-rose-500/25 text-rose-200'
                    }`}
                  >
                    {overdueCount}
                  </span>
                )}
              </button>
            );
          })}
        </div>

        <div className="relative w-full sm:w-72">
          <input
            type="search"
            value={draftSearch}
            onChange={(e) => setDraftSearch(e.target.value)}
            placeholder="Search links, titles, domains, code..."
            aria-label="Search vault clips"
            className="w-full rounded-xl border border-slate-800 bg-slate-900/80 px-3.5 py-2 pr-8 text-xs text-slate-100 placeholder-slate-500 focus:border-sky-500 focus:outline-none"
          />
          {draftSearch && (
            <button
              type="button"
              onClick={() => {
                setDraftSearch('');
                onSearchChange('');
              }}
              aria-label="Clear search"
              className="absolute right-2.5 top-1/2 -translate-y-1/2 text-xs text-slate-400 hover:text-white cursor-pointer"
            >
              ×
            </button>
          )}
        </div>
      </div>
    </section>
  );
}
