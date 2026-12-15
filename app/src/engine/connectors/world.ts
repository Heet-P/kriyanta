import { reserveId, useWorld } from '../../store/world';
import { canonicalJson, sha256 } from '../hash';
import type { SheetRow } from '../types';
import { renderInvoicePdf } from './invoice-pdf';
import { type Connector, PermanentError, done, num, str } from './types';

/** Connectors that read or write the simulated world on the phone (sheets, invoices, drafts, calendar). */

export const generateId: Connector = async (inputs, ctx) => {
  const prefix = str(inputs.prefix);
  if (!prefix) throw new PermanentError('"prefix" is required');
  const digits = Math.max(1, Math.min(8, Number(inputs.digits) || 4));
  const start = Math.max(1, Number(inputs.start) || 1);

  // Same workflow + step + trigger → same ID (so a re-run deduplicates downstream side effects).
  const key = await sha256(canonicalJson({ wf: ctx.workflow.id, step: ctx.stepId, trigger: ctx.trigger, prefix }));
  const world = useWorld.getState();
  const reserved = world.idReservations[key];
  if (reserved) {
    ctx.log(`Re-using ${reserved} already allocated to this input`);
    return done({ id: reserved });
  }

  const taken = [
    ...world.invoices.map((i) => i.invoice_no),
    ...Object.values(world.sheets).flatMap((s) => s.rows.flatMap((r) => Object.values(r).map(String))),
    ...Object.values(world.idReservations),
  ];
  const highest = taken
    .filter((v) => v.startsWith(prefix))
    .map((v) => Number(v.slice(prefix.length)))
    .filter(Number.isFinite)
    .reduce((a, b) => Math.max(a, b), 0);
  const id = `${prefix}${String(Math.max(highest + 1, start)).padStart(digits, '0')}`;
  reserveId(key, id);
  return done({ id });
};

export const findDuplicate: Connector = async (inputs, ctx) => {
  const sheetName = str(inputs.sheet);
  const column = str(inputs.column);
  const value = str(inputs.value).trim().toLowerCase();
  const sheet = useWorld.getState().sheets[sheetName];
  if (!sheet) throw new PermanentError(`No sheet named "${sheetName}"`);
  const index = sheet.rows.findIndex((r) => str(r[column]).trim().toLowerCase() === value);
  if (index < 0) {
    ctx.log(`"${inputs.value}" is not in ${sheetName}.${column}`);
    return done({ exists: false, row: 0 });
  }
  const output = { exists: true, row: index + 1 };
  if (str(inputs.on_duplicate || 'stop') === 'continue') return done(output);
  return { kind: 'halt', output, reason: `"${inputs.value}" is already in ${sheetName} (row ${index + 1}), so nothing was added again.` };
};

export const appendRow: Connector = async (inputs, ctx) => {
  const sheetName = str(inputs.sheet);
  const row = inputs.row;
  if (!row || typeof row !== 'object' || Array.isArray(row)) throw new PermanentError('"row" must be {column: value}');
  const clean: SheetRow = {};
  for (const [col, v] of Object.entries(row)) clean[col] = typeof v === 'number' ? v : str(v);
  const rowNumber = useWorld.getState().appendRow(sheetName, clean);
  ctx.log(`Added row ${rowNumber} to ${sheetName}`);
  return done({ row_number: rowNumber });
};

interface ItemInput { name?: unknown; qty?: unknown; unit_price?: unknown }

export const generateInvoice: Connector = async (inputs, ctx) => {
  const items = Array.isArray(inputs.items) ? (inputs.items as ItemInput[]) : [];
  if (!items.length) throw new PermanentError('"items" must list at least one item');
  const invoice = {
    invoice_no: str(inputs.invoice_no),
    customer: str(inputs.customer),
    shop: str(inputs.shop),
    total: num(inputs.total, 'total'),
    items: items.map((it, i) => ({ name: str(it.name), qty: num(it.qty, `items[${i}].qty`), unit_price: num(it.unit_price, `items[${i}].unit_price`) })),
    createdAt: Date.now(),
  };
  useWorld.getState().upsertInvoice(invoice);
  await renderInvoicePdf(invoice); // real PDF, cached as a blob URL for the viewer
  ctx.log(`Invoice ${invoice.invoice_no} created for ${invoice.customer} (₹${invoice.total})`);
  return done({ pdf_ref: `invoice:${invoice.invoice_no}`, invoice_no: invoice.invoice_no });
};

export const prepareMessage: Connector = async (inputs, ctx) => {
  const channel = str(inputs.channel) === 'email' ? 'email' : 'whatsapp';
  const to = str(inputs.to).trim();
  const text = str(inputs.text);
  // Deterministic draft id: preparing the same message twice gives the same draft.
  const id = `draft-${(await sha256(canonicalJson({ channel, to, text }))).slice(0, 12)}`;
  const link = channel === 'whatsapp'
    ? `https://wa.me/${to.replace(/\D/g, '').replace(/^(\d{10})$/, '91$1')}?text=${encodeURIComponent(text)}`
    : `mailto:${encodeURIComponent(to)}?subject=${encodeURIComponent('Update from ' + useWorld.getState().shop.name)}&body=${encodeURIComponent(text)}`;
  const existing = useWorld.getState().drafts.find((d) => d.id === id);
  useWorld.getState().upsertDraft({ id, to, channel, text, sent: existing?.sent ?? false, link });
  ctx.log(`Draft ${channel} message for ${to || 'a contact you pick'} (not sent)`);
  return done({ draft_ref: id, text, link });
};

export const sendMessage: Connector = async (inputs, ctx) => {
  const id = str(inputs.draft_ref);
  const draft = useWorld.getState().drafts.find((d) => d.id === id);
  if (!draft) throw new PermanentError(`No draft "${id}"`);
  useWorld.getState().markDraftSent(id);
  ctx.log(`Sent to ${draft.to || 'contact'} via ${draft.channel}`);
  return done({ sent: true });
};

export const createEvent: Connector = async (inputs, ctx) => {
  const event = {
    id: `evt-${(await sha256(canonicalJson(inputs))).slice(0, 10)}`,
    title: str(inputs.title),
    date: str(inputs.date),
    attendee: str(inputs.attendee),
  };
  useWorld.getState().addCalendarEvent(event);
  ctx.log(`Calendar: "${event.title}" on ${event.date} with ${event.attendee}`);
  return done({ event_ref: event.id });
};
