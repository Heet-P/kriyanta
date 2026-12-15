/* Read helpers over the engine-owned world store. They normalise list/record
   shapes so UI components stay simple. */
import type {
  ChatMessage, CatalogItem, Sheet, Invoice, Draft, CalendarEvent, Workflow, Run, DemoTrace,
} from './api';

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type AnyWorld = any;

export function asList<T>(v: unknown): T[] {
  if (!v) return [];
  if (Array.isArray(v)) return v as T[];
  if (typeof v === 'object') return Object.values(v as Record<string, T>);
  return [];
}

export const sel = {
  chats: (w: AnyWorld): ChatMessage[] => asList<ChatMessage>(w.chats),
  catalog: (w: AnyWorld): CatalogItem[] => asList<CatalogItem>(w.catalog),
  sheets: (w: AnyWorld): Sheet[] => asList<Sheet>(w.sheets),
  invoices: (w: AnyWorld): Invoice[] => asList<Invoice>(w.invoices),
  drafts: (w: AnyWorld): Draft[] => asList<Draft>(w.drafts),
  calendar: (w: AnyWorld): CalendarEvent[] => asList<CalendarEvent>(w.calendar),
  workflows: (w: AnyWorld): Workflow[] => asList<Workflow>(w.workflows),
  runs: (w: AnyWorld): Run[] => asList<Run>(w.runs),
  traces: (w: AnyWorld): DemoTrace[] => asList<DemoTrace>(w.traces),
  offline: (w: AnyWorld): boolean => Boolean(w.settings?.offline),
};

/** Latest version of each workflow id. */
export function latestWorkflows(list: Workflow[]): Workflow[] {
  const by = new Map<string, Workflow>();
  for (const wf of list) {
    const cur = by.get(wf.id);
    if (!cur || wf.version > cur.version) by.set(wf.id, wf);
  }
  return [...by.values()].sort((a, b) => b.createdAt - a.createdAt);
}

/** PDF blob URL for an invoice, wherever the engine keeps it. */
export function invoicePdf(inv: Invoice | undefined): string | undefined {
  if (!inv) return undefined;
  const r = inv as unknown as Record<string, unknown>;
  for (const k of ['pdfUrl', 'pdf_url', 'pdf_ref', 'pdf', 'url', 'blobUrl']) {
    if (typeof r[k] === 'string' && (r[k] as string).length > 0) return r[k] as string;
  }
  return undefined;
}

export const MINUTES_PER_RUN: Record<string, number> = { orders: 4, expenses: 3, events: 2 };

export const rupee = (n: number | string | undefined) => {
  const v = typeof n === 'string' ? Number(n) : n;
  if (v === undefined || Number.isNaN(v)) return String(n ?? '');
  return '₹' + v.toLocaleString('en-IN');
};

export function timeAgo(at: number): string {
  const s = Math.max(0, Math.round((Date.now() - at) / 1000));
  if (s < 45) return 'just now';
  const m = Math.round(s / 60);
  if (m < 60) return `${m} min ago`;
  const h = Math.round(m / 60);
  if (h < 24) return `${h} h ago`;
  return new Date(at).toLocaleDateString('en-IN', { day: 'numeric', month: 'short' });
}

export function clockTime(at: number): string {
  return new Date(at).toLocaleTimeString('en-IN', { hour: '2-digit', minute: '2-digit', hour12: false });
}
