import { useEffect, useMemo, useRef, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { Calculator, ClipboardPaste, Hash, Search, X } from 'lucide-react';
import { useTeach, useWorld, EXPENSE_CATEGORIES } from '../lib/api';
import type { Sheet } from '../lib/api';
import { useUI } from '../state';
import { sel } from '../lib/world';
import { recordEvent } from '../lib/actions';
import { fly } from '../fx/fx';
import { AppHeader } from './AppHeader';

/** Evaluate a tiny arithmetic expression (digits, + - * x × / and parentheses). */
export function evalExpr(src: string): number | null {
  const s = src.replace(/^=/, '').replace(/[x×]/gi, '*').replace(/₹|,|\s/g, '');
  if (!/^[\d+\-*/().]+$/.test(s)) return null;
  let i = 0;
  const num = (): number => {
    if (s[i] === '(') { i++; const v = add(); i++; return v; }
    if (s[i] === '-') { i++; return -num(); }
    const m = /^\d+(\.\d+)?/.exec(s.slice(i));
    if (!m) throw new Error('bad');
    i += m[0].length;
    return Number(m[0]);
  };
  const mul = (): number => { let v = num(); while (s[i] === '*' || s[i] === '/') { const op = s[i++]; const r = num(); v = op === '*' ? v * r : v / r; } return v; };
  const add = (): number => { let v = mul(); while (s[i] === '+' || s[i] === '-') { const op = s[i++]; const r = mul(); v = op === '+' ? v + r : v - r; } return v; };
  try { const v = add(); return i === s.length && Number.isFinite(v) ? Math.round(v * 100) / 100 : null; } catch { return null; }
}

const colLetter = (i: number) => String.fromCharCode(65 + i);
const isNumCol = (c: string) => /qty|quantity|price|total|amount|rate|₹/i.test(c);

export function SheetApp() {
  const raw = useWorld((s: any) => s.sheets);
  const sheets = useMemo(() => sel.sheets({ sheets: raw }), [raw]);
  const sheetName = useUI((s) => s.sheetName);
  const set = useUI((s) => s.set);
  const current = sheets.find((s) => s.name === sheetName) ?? sheets[0];
  if (!current) return <div className="app sheet"><AppHeader app="sheet" /><p className="app-empty">No sheets yet.</p></div>;
  return (
    <div className="app sheet">
      <AppHeader app="sheet" title={`${current.name}`} sub="Shop records" />
      <SheetGrid sheet={current} />
      <nav className="sheet-tabs" aria-label="Sheets">
        {sheets.map((s) => (
          <button key={s.name} className={s.name === current.name ? 'is-on' : ''} onClick={() => set({ sheetName: s.name })} data-ghost={`sheet.tab:${s.name}`}>
            {s.name}
          </button>
        ))}
      </nav>
    </div>
  );
}

function SheetGrid({ sheet }: { sheet: Sheet }) {
  const recording = useTeach((s: any) => s.recording) as boolean;
  const ghost = useUI((s) => s.ghost);
  const draft = useUI((s) => s.draft.sheet);
  const setDraft = useUI((s) => s.setDraft);
  const clipboard = useUI((s) => s.clipboard);
  const highlight = useUI((s) => s.highlight);
  const [active, setActive] = useState<string | null>(null);
  const [calc, setCalc] = useState(false);
  const [find, setFind] = useState<string | null>(null);
  const [found, setFound] = useState<{ q: string; exists: boolean } | null>(null);
  const committed = useRef<Record<string, string>>({});
  const wrap = useRef<HTMLDivElement>(null);
  const newRow = highlight?.sheet === sheet.name ? highlight.sheetRow ?? sheet.rows.length - 1 : -1;

  useEffect(() => {
    if (newRow < 0) return;
    const el = wrap.current?.querySelector(`[data-row="${newRow}"]`);
    el?.scrollIntoView({ block: 'center' });
    if (wrap.current) wrap.current.scrollLeft = 0;
  }, [newRow, highlight?.at]);

  useEffect(() => { committed.current = {}; }, [recording]);

  const commit = (col: string, value: string) => {
    if (!recording || ghost) return;
    const v = value.trim();
    if (!v || committed.current[col] === v) return;
    if (v.startsWith('=')) {
      const r = evalExpr(v);
      if (r === null) return;
      const out = String(r);
      setDraft((d) => ({ ...d, sheet: { ...d.sheet, [col]: out } }));
      recordEvent({ app: 'sheet', type: 'compute', target: cellT(col), value: out, context: v.slice(1).replace(/\*/g, ' × ') }, `${col} = ${out}`);
      committed.current[col] = out;
      return;
    }
    recordEvent({ app: 'sheet', type: 'fill_field', target: cellT(col), value: v }, `${col} = ${v}`);
    committed.current[col] = v;
  };

  const paste = () => {
    if (!active || !clipboard) return;
    setDraft((d) => ({ ...d, sheet: { ...d.sheet, [active]: clipboard } }));
    fly(clipboard, document.querySelector('[data-ghost="clipboard"]'), document.querySelector(`[data-ghost="${cellT(active)}"]`));
    commit(active, clipboard);
  };

  const cellT = (c: string) => `sheet.cell:${sheet.name}.${c}`;
  const idCol = sheet.columns.find((c) => /^id$/i.test(c));
  const nextId = () => {
    const nums = sheet.rows.map((r) => Number(String(r[idCol ?? 'ID'] ?? '').match(/(\d+)$/)?.[1] ?? 0));
    const n = Math.max(0, ...nums) + 1;
    const prefix = String(sheet.rows[0]?.[idCol ?? 'ID'] ?? 'KRY-EVT-000').replace(/\d+$/, '');
    return `${prefix}${String(n).padStart(3, '0')}`;
  };
  const genId = () => {
    if (!idCol) return;
    const id = nextId();
    setDraft((d) => ({ ...d, sheet: { ...d.sheet, [idCol]: id } }));
    recordEvent({ app: 'sheet', type: 'create_document', target: 'id', value: id }, `New ID ${id}`);
  };
  const runFind = (q: string) => {
    const col = (active && active !== idCol ? active : null) ?? sheet.columns.find((c) => sheet.rows.some((r) => String(r[c] ?? '').toLowerCase() === q.toLowerCase())) ?? sheet.columns.find((c) => /email|name|customer/i.test(c)) ?? sheet.columns[0];
    const exists = sheet.rows.some((r) => String(r[col] ?? '').toLowerCase() === q.trim().toLowerCase());
    setFound({ q, exists });
    recordEvent({ app: 'sheet', type: 'lookup', target: `sheet.search:${sheet.name}.${col}`, value: q.trim(), context: JSON.stringify({ exists }) }, exists ? 'Already in the sheet' : 'Not in the sheet yet');
  };

  const qtyCol = sheet.columns.find((c) => /qty|quantity/i.test(c));
  const priceCol = sheet.columns.find((c) => /price|rate/i.test(c));
  const totalCol = sheet.columns.find((c) => /total|amount/i.test(c));

  return (
    <>
      {recording && (
        <div className="sheet-bar">
          <span className="sheet-cellref num">{active ? `${colLetter(sheet.columns.indexOf(active))}${sheet.rows.length + 2}` : '—'}</span>
          <span className="sheet-bar-label">{active ?? 'Tap a cell in the new row'}</span>
          {clipboard && active && (
            <button className="sheet-paste" onClick={paste}><ClipboardPaste size={14} /> Paste “{clipboard.length > 14 ? clipboard.slice(0, 13) + '…' : clipboard}”</button>
          )}
          <button className="sheet-tool" onClick={() => setFind((v) => (v === null ? '' : null))} data-ghost="sheet.find" aria-label="Find in sheet"><Search size={15} /></button>
          {idCol && <button className="sheet-tool" onClick={genId} data-ghost="sheet.newid" aria-label="New ID"><Hash size={15} /> ID</button>}
          <button className="sheet-tool" onClick={() => setCalc((v) => !v)} data-ghost="sheet.calc" aria-label="Calculator"><Calculator size={15} /> fx</button>
        </div>
      )}
      {recording && find !== null && (
        <form className="sheet-find" onSubmit={(e) => { e.preventDefault(); if (find.trim()) runFind(find); }}>
          <Search size={14} />
          <input autoFocus value={find} onChange={(e) => { setFind(e.target.value); setFound(null); }} placeholder="Check if already in sheet…" aria-label="Find in sheet" data-ghost="sheet.find.input" />
          {found && <span className={`sheet-found ${found.exists ? 'is-dup' : 'is-new'}`}>{found.exists ? 'Already there' : 'Not found'}</span>}
        </form>
      )}
      <AnimatePresence>
        {calc && recording && (
          <CalcPad
            a={qtyCol ? draft[qtyCol] : ''}
            b={priceCol ? draft[priceCol] : ''}
            aLabel={qtyCol ?? 'A'}
            bLabel={priceCol ?? 'B'}
            onClose={() => setCalc(false)}
            onInsert={(expr, result) => {
              const col = active && isNumCol(active) ? active : totalCol ?? active;
              setCalc(false);
              if (!col) return;
              setDraft((d) => ({ ...d, sheet: { ...d.sheet, [col]: result } }));
              recordEvent({ app: 'sheet', type: 'compute', target: cellT(col), value: result, context: expr }, `${col} = ${result}`);
              committed.current[col] = result;
            }}
          />
        )}
      </AnimatePresence>
      <div className="grid-wrap" ref={wrap}>
        <table className="grid">
          <thead>
            <tr>
              <th className="grid-corner" />
              {sheet.columns.map((c, i) => <th key={c}><span className="grid-letter">{colLetter(i)}</span>{c}</th>)}
            </tr>
          </thead>
          <tbody>
            {sheet.rows.map((r, ri) => (
              <tr key={ri} data-row={ri} className={ri === newRow ? 'is-new' : ''}>
                <td className="grid-n num">{ri + 2}</td>
                {sheet.columns.map((c, ci) => (
                  <td key={c} className={isNumCol(c) ? 'num is-num' : ''}>
                    {ri === newRow ? (
                      <motion.span
                        key={`${highlight?.at}-${c}`}
                        initial={{ opacity: 0, y: -8, backgroundColor: 'rgba(246,195,0,0.0)' }}
                        animate={{ opacity: 1, y: 0 }}
                        transition={{ delay: 0.08 * ci, duration: 0.32, ease: [0.16, 1, 0.3, 1] }}
                        data-cell-value={String(r[c] ?? '')}
                      >{String(r[c] ?? '')}</motion.span>
                    ) : String(r[c] ?? '')}
                  </td>
                ))}
              </tr>
            ))}
            {recording && (
              <tr className="grid-draft">
                <td className="grid-n num">{sheet.rows.length + 2}</td>
                {sheet.columns.map((c) => (
                  <td key={c} className={`${isNumCol(c) ? 'is-num ' : ''}${active === c ? 'is-active' : ''}`}>
                    {sheet.name === 'Expenses' && /category/i.test(c) ? (
                      <select
                        value={draft[c] ?? ''}
                        onFocus={() => setActive(c)}
                        onChange={(e) => {
                          const v = e.target.value;
                          setDraft((d) => ({ ...d, sheet: { ...d.sheet, [c]: v } }));
                          if (v && recording && !ghost) recordEvent({ app: 'sheet', type: 'fill_field', target: cellT(c), value: v, context: `options:${EXPENSE_CATEGORIES.join(',')}` }, `${c} = ${v}`);
                        }}
                        aria-label={c}
                        data-ghost={cellT(c)}
                      >
                        <option value="">Pick…</option>
                        {EXPENSE_CATEGORIES.map((o) => <option key={o} value={o}>{o}</option>)}
                      </select>
                    ) : (
                    <input
                      value={draft[c] ?? ''}
                      onFocus={() => setActive(c)}
                      onChange={(e) => setDraft((d) => ({ ...d, sheet: { ...d.sheet, [c]: e.target.value } }))}
                      onBlur={(e) => commit(c, e.target.value)}
                      onKeyDown={(e) => { if (e.key === 'Enter') (e.target as HTMLInputElement).blur(); }}
                      aria-label={c}
                      data-ghost={cellT(c)}
                      className={isNumCol(c) ? 'num' : ''}
                    />
                    )}
                  </td>
                ))}
              </tr>
            )}
          </tbody>
        </table>
        {sheet.rows.length === 0 && !recording && <p className="grid-empty">No rows yet. Runs add rows here.</p>}
      </div>
    </>
  );
}

function CalcPad({ a, b, aLabel, bLabel, onInsert, onClose }: {
  a: string; b: string; aLabel: string; bLabel: string; onInsert: (expr: string, result: string) => void; onClose: () => void;
}) {
  const [x, setX] = useState(a || '');
  const [y, setY] = useState(b || '');
  const r = evalExpr(`${x || 0}*${y || 0}`);
  return (
    <motion.div className="calc" initial={{ opacity: 0, y: -6 }} animate={{ opacity: 1, y: 0 }} exit={{ opacity: 0, y: -6 }} transition={{ duration: 0.18 }}>
      <div className="calc-row">
        <label><small>{aLabel}</small><input className="num" value={x} onChange={(e) => setX(e.target.value)} inputMode="decimal" data-ghost="calc.a" /></label>
        <span className="calc-op">×</span>
        <label><small>{bLabel}</small><input className="num" value={y} onChange={(e) => setY(e.target.value)} inputMode="decimal" data-ghost="calc.b" /></label>
        <span className="calc-op">=</span>
        <output className="num calc-out" data-ghost="calc.result">{r ?? '—'}</output>
      </div>
      <div className="calc-actions">
        <button className="btn btn--outline btn--sm" onClick={onClose}><X size={14} /> Close</button>
        <button className="btn btn--yellow btn--sm" onClick={() => r !== null && onInsert(`${x} × ${y}`, String(r))} disabled={r === null} data-ghost="calc.insert">Insert result</button>
      </div>
    </motion.div>
  );
}
