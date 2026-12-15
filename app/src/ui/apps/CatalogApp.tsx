import { useMemo, useState } from 'react';
import { Search, X } from 'lucide-react';
import { useWorld } from '../lib/api';
import type { CatalogItem } from '../lib/api';
import { useUI } from '../state';
import { sel, rupee } from '../lib/world';
import { recordEvent } from '../lib/actions';
import { fly } from '../fx/fx';
import { AppHeader } from './AppHeader';

const norm = (s: string) => s.toLowerCase().replace(/[-\s]+/g, '').replace(/s$/, '');

export function matchCatalog(items: CatalogItem[], q: string) {
  const words = q.toLowerCase().split(/\s+/).filter(Boolean);
  if (!words.length) return items;
  return items.filter((it) => {
    const hay = [it.name, ...(it.aliases ?? []), it.sku].map(norm).join(' ');
    const hayWords = [it.name, ...(it.aliases ?? [])].join(' ').toLowerCase();
    return words.every((w) => hay.includes(norm(w)) || hayWords.includes(w));
  });
}

export function CatalogApp() {
  const raw = useWorld((s: any) => s.catalog);
  const items = useMemo(() => sel.catalog({ catalog: raw }), [raw]);
  const q = useUI((s) => s.draft.catalogQuery) ?? '';
  const setDraft = useUI((s) => s.setDraft);
  const set = useUI((s) => s.set);
  const [picked, setPicked] = useState<string | null>(null);
  const results = matchCatalog(items, q);

  const choose = (it: CatalogItem, el: HTMLElement) => {
    setPicked(it.sku);
    recordEvent(
      { app: 'catalog', type: 'lookup', target: 'catalog.search', value: q || it.name, context: JSON.stringify(it) },
      `Looked up ${it.name}: ${rupee(it.unit_price)}`,
    );
    set({ clipboard: String(it.unit_price) });
    fly(rupee(it.unit_price), el.querySelector('.cat-price') ?? el, document.querySelector('[data-ghost="clipboard"]'));
  };

  return (
    <div className="app catalog">
      <AppHeader app="catalog" sub="Sharma Fashion House · price list" />
      <div className="search">
        <Search size={17} />
        <input
          value={q}
          onChange={(e) => setDraft((d) => ({ ...d, catalogQuery: e.target.value }))}
          placeholder="Search items, e.g. blue t-shirt"
          aria-label="Search catalogue"
          data-ghost="catalog.search"
          inputMode="search"
        />
        {q && <button onClick={() => setDraft((d) => ({ ...d, catalogQuery: '' }))} aria-label="Clear search"><X size={16} /></button>}
      </div>
      <ul className="cat-list">
        {results.map((it, i) => (
          <li key={it.sku}>
            <button
              className={`cat-row${picked === it.sku ? ' is-picked' : ''}`}
              onClick={(e) => choose(it, e.currentTarget)}
              data-ghost={i === 0 ? 'catalog.result' : `catalog.item:${it.sku}`}
            >
              <span className="cat-swatch" style={{ background: swatch(it.name) }} aria-hidden="true" />
              <span className="cat-main">
                <strong>{it.name}</strong>
                <small>{it.sku}{it.aliases?.length ? ` · also “${it.aliases.slice(0, 2).join('”, “')}”` : ''}</small>
              </span>
              <span className="cat-price num">{rupee(it.unit_price)}</span>
            </button>
          </li>
        ))}
        {results.length === 0 && <li className="cat-empty">No item matches “{q}”. Kriyanta will ask instead of guessing when this happens in a run.</li>}
      </ul>
    </div>
  );
}

function swatch(name: string) {
  const n = name.toLowerCase();
  if (n.includes('blue')) return '#2F5FD0';
  if (n.includes('black')) return '#1B1E24';
  if (n.includes('white')) return '#EDEFF3';
  if (n.includes('hoodie')) return '#7A4E9C';
  if (n.includes('denim')) return '#41608A';
  if (n.includes('cap')) return '#C8561B';
  return '#9AA6B6';
}
