import { useEffect, useMemo, useState } from 'react';
import { motion } from 'motion/react';
import { ChevronRight, Download, ExternalLink, FilePlus2, FileText } from 'lucide-react';
import { useTeach, useWorld, getInvoicePdfUrl } from '../lib/api';
import type { Invoice } from '../lib/api';
import { useUI } from '../state';
import { sel, rupee, invoicePdf } from '../lib/world';
import { recordEvent } from '../lib/actions';
import { AppHeader } from './AppHeader';

export const INVOICE_FIELDS: { key: string; label: string; num?: boolean }[] = [
  { key: 'shop', label: 'Shop' },
  { key: 'customer', label: 'Customer' },
  { key: 'product', label: 'Item' },
  { key: 'qty', label: 'Qty', num: true },
  { key: 'unit_price', label: 'Rate (₹)', num: true },
  { key: 'total', label: 'Total (₹)', num: true },
];

export function InvoiceApp() {
  const raw = useWorld((s: any) => s.invoices);
  const invoices = useMemo(() => sel.invoices({ invoices: raw }).sort((a, b) => b.createdAt - a.createdAt), [raw]);
  const recording = useTeach((s: any) => s.recording) as boolean;
  const highlight = useUI((s) => s.highlight);
  const [open, setOpen] = useState<string | null>(null);

  useEffect(() => { if (highlight?.invoiceNo) setOpen(highlight.invoiceNo); }, [highlight?.invoiceNo, highlight?.at]);

  const inv = invoices.find((i) => i.invoice_no === open);
  if (inv) return <InvoiceDetail inv={inv} onBack={() => setOpen(null)} fresh={highlight?.invoiceNo === inv.invoice_no} />;

  const nextNo = `INV-${String(invoices.length + 1).padStart(4, '0')}`;
  return (
    <div className="app invoice">
      <AppHeader app="invoice" sub={`${invoices.length} bills · Sharma Fashion House`} />
      <div className="inv-scroll">
        {recording && <NewInvoice nextNo={nextNo} />}
        <h3 className="app-h">Bills</h3>
        {invoices.length === 0 ? (
          <p className="app-empty">No bills yet. Kriyanta's runs make a real PDF bill for every order.</p>
        ) : (
          <ul className="inv-list">
            {invoices.map((i) => (
              <li key={i.invoice_no}>
                <button className="inv-row" onClick={() => setOpen(i.invoice_no)}>
                  <FileText size={18} />
                  <span className="inv-row-main">
                    <strong className="num">{i.invoice_no}</strong>
                    <small>{i.customer}</small>
                  </span>
                  <span className="inv-row-total num">{rupee(i.total)}</span>
                  <ChevronRight size={16} />
                </button>
              </li>
            ))}
          </ul>
        )}
      </div>
    </div>
  );
}

function NewInvoice({ nextNo }: { nextNo: string }) {
  const draft = useUI((s) => s.draft.invoice);
  const created = useUI((s) => s.draft.invoiceCreated);
  const ghost = useUI((s) => s.ghost);
  const setDraft = useUI((s) => s.setDraft);
  const commit = (k: string, label: string, v: string) => {
    if (ghost || !v.trim()) return;
    recordEvent({ app: 'invoice', type: 'fill_field', target: `invoice.field:${k}`, value: v.trim() }, `${label} = ${v.trim()}`);
  };
  const create = () => {
    if (ghost) return;
    setDraft((d) => ({ ...d, invoiceCreated: nextNo }));
    recordEvent(
      { app: 'invoice', type: 'create_document', target: 'invoice', value: nextNo },
      `Created ${nextNo}`,
    );
  };
  return (
    <div className="inv-new">
      <div className="inv-new-head">
        <strong>New bill</strong>
        <span className="num">{created ?? nextNo}</span>
      </div>
      <div className="inv-fields">
        {INVOICE_FIELDS.map((f) => (
          <label key={f.key} className={`field${f.num ? ' field--num' : ''}`}>
            <span>{f.label}</span>
            <input
              className={f.num ? 'num' : ''}
              value={draft[f.key] ?? ''}
              onChange={(e) => setDraft((d) => ({ ...d, invoice: { ...d.invoice, [f.key]: e.target.value } }))}
              onBlur={(e) => commit(f.key, f.label, e.target.value)}
              inputMode={f.num ? 'decimal' : 'text'}
              data-ghost={`invoice.field:${f.key}`}
            />
          </label>
        ))}
      </div>
      <button className={`btn btn--lg btn--block ${created ? 'btn--done' : 'btn--yellow'}`} onClick={create} disabled={Boolean(created)} data-ghost="invoice.create">
        <FilePlus2 size={16} /> {created ? `${created} created` : 'Create bill'}
      </button>
    </div>
  );
}

function InvoiceDetail({ inv, onBack, fresh }: { inv: Invoice; onBack: () => void; fresh: boolean }) {
  const [pdf, setPdf] = useState<string | undefined>(invoicePdf(inv));
  useEffect(() => {
    let live = true;
    getInvoicePdfUrl(inv.invoice_no).then((u) => { if (live && u) setPdf(u); }).catch(() => {});
    return () => { live = false; };
  }, [inv.invoice_no]);
  const date = new Date(inv.createdAt).toLocaleDateString('en-IN', { day: 'numeric', month: 'short', year: 'numeric' });
  return (
    <div className="app invoice">
      <AppHeader app="invoice" title={inv.invoice_no} sub={inv.customer} onBack={onBack} />
      <div className="inv-scroll inv-scroll--paper">
        <motion.article
          className={`paper${fresh ? ' is-fresh' : ''}`}
          initial={fresh ? { opacity: 0, y: 30, rotate: -1.2 } : false}
          animate={{ opacity: 1, y: 0, rotate: 0 }}
          transition={{ duration: 0.5, ease: [0.16, 1, 0.3, 1] }}
        >
          <header className="paper-head">
            <div>
              <div className="paper-shop">{inv.shop}</div>
              <div className="paper-sub">Tax invoice · Cash memo</div>
            </div>
            <div className="paper-no">
              <span>Bill no.</span>
              <strong className="num">{inv.invoice_no}</strong>
              <span className="num">{date}</span>
            </div>
          </header>
          <div className="paper-to"><span>Billed to</span><strong>{inv.customer}</strong></div>
          <table className="paper-items">
            <thead><tr><th>Item</th><th className="num">Qty</th><th className="num">Rate</th><th className="num">Amount</th></tr></thead>
            <tbody>
              {inv.items.map((it, i) => (
                <tr key={i}><td>{it.name}</td><td className="num">{it.qty}</td><td className="num">{rupee(it.unit_price)}</td><td className="num">{rupee(it.qty * it.unit_price)}</td></tr>
              ))}
            </tbody>
          </table>
          <div className="paper-total"><span>Total</span><strong className="num">{rupee(inv.total)}</strong></div>
          <footer className="paper-foot">Generated by Kriyanta · thank you for shopping with us</footer>
        </motion.article>
        {pdf ? (
          <div className="paper-actions">
            <a className="btn btn--yellow btn--lg" href={pdf} target="_blank" rel="noreferrer"><ExternalLink size={15} /> Open PDF</a>
            <a className="btn btn--outline btn--lg" href={pdf} download={`${inv.invoice_no}.pdf`}><Download size={15} /> Download</a>
          </div>
        ) : (
          <p className="app-empty">Preparing the PDF…</p>
        )}
      </div>
    </div>
  );
}
