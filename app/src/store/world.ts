import { create } from 'zustand';
import { createJSONStorage, persist } from 'zustand/middleware';
import { CATALOG, CHATS, SHEETS, SHOP } from '../data';
import type {
  CalendarEvent, CatalogItem, ChatMessage, DemoTrace, Draft, Invoice, Run, Sheet, SheetRow, Workflow,
} from '../engine/types';

/** One entry per side effect that has happened (idempotency ledger). */
export interface LedgerEntry {
  key: string;
  runId: string;
  stepId: string;
  output: Record<string, unknown>;
  at: number;
}

export interface WorldData {
  shop: typeof SHOP;
  chats: ChatMessage[];
  catalog: CatalogItem[];
  sheets: Record<string, Sheet>;
  invoices: Invoice[];
  drafts: Draft[];
  calendar: CalendarEvent[];
  /** Latest version of each learned workflow, by id. */
  workflows: Record<string, Workflow>;
  /** Every saved version, oldest first (for the version badge / rollback). */
  workflowVersions: Record<string, Workflow[]>;
  runs: Record<string, Run>;
  traces: Record<string, DemoTrace>;
  /** SHA-256 idempotency key → what the side effect produced. */
  ledger: Record<string, LedgerEntry>;
  /** Idempotent ID allocation: hash(workflow, step, trigger) → allocated id. */
  idReservations: Record<string, string>;
  settings: { offline: boolean };
}

export interface WorldActions {
  saveWorkflow(wf: Workflow): void;
  deleteWorkflow(id: string): void;
  saveTrace(trace: DemoTrace): void;
  setOffline(offline: boolean): void;
  addChat(msg: ChatMessage): void;
  /** Appends a row (used by Teach screens and the sheet connector). Returns the 1-based row number. */
  appendRow(sheet: string, row: SheetRow): number;
  /** Adds or replaces (same invoice_no) an invoice. */
  upsertInvoice(invoice: Invoice): void;
  /** Adds or replaces (same id) a draft. */
  upsertDraft(draft: Draft): void;
  markDraftSent(id: string): void;
  addCalendarEvent(event: CalendarEvent): void;
}

export type WorldState = WorldData & WorldActions;

export function seedWorld(): WorldData {
  return structuredClone({
    shop: SHOP,
    chats: CHATS,
    catalog: CATALOG,
    sheets: SHEETS,
    invoices: [],
    drafts: [],
    calendar: [],
    workflows: {},
    workflowVersions: {},
    runs: {},
    traces: {},
    ledger: {},
    idReservations: {},
    settings: { offline: false },
  });
}

export const useWorld = create<WorldState>()(
  persist(
    (set, get) => ({
      ...seedWorld(),

      saveWorkflow: (wf) =>
        set((s) => {
          const history = (s.workflowVersions[wf.id] ?? []).filter((v) => v.version !== wf.version);
          return {
            workflows: { ...s.workflows, [wf.id]: wf },
            workflowVersions: { ...s.workflowVersions, [wf.id]: [...history, wf].sort((a, b) => a.version - b.version) },
          };
        }),
      deleteWorkflow: (id) =>
        set((s) => {
          const workflows = { ...s.workflows };
          const workflowVersions = { ...s.workflowVersions };
          delete workflows[id];
          delete workflowVersions[id];
          return { workflows, workflowVersions };
        }),
      saveTrace: (trace) => set((s) => ({ traces: { ...s.traces, [trace.id]: trace } })),
      setOffline: (offline) => set((s) => ({ settings: { ...s.settings, offline } })),
      addChat: (msg) => set((s) => ({ chats: [...s.chats.filter((c) => c.id !== msg.id), msg] })),

      appendRow: (sheetName, row) => {
        const sheet = get().sheets[sheetName] ?? { name: sheetName, columns: Object.keys(row), rows: [] };
        const columns = [...sheet.columns, ...Object.keys(row).filter((c) => !sheet.columns.includes(c))];
        const next = { ...sheet, columns, rows: [...sheet.rows, row] };
        set((s) => ({ sheets: { ...s.sheets, [sheetName]: next } }));
        return next.rows.length;
      },
      upsertInvoice: (invoice) =>
        set((s) => ({ invoices: [...s.invoices.filter((i) => i.invoice_no !== invoice.invoice_no), invoice] })),
      upsertDraft: (draft) => set((s) => ({ drafts: [...s.drafts.filter((d) => d.id !== draft.id), draft] })),
      markDraftSent: (id) => set((s) => ({ drafts: s.drafts.map((d) => (d.id === id ? { ...d, sent: true } : d)) })),
      addCalendarEvent: (event) => set((s) => ({ calendar: [...s.calendar.filter((e) => e.id !== event.id), event] })),
    }),
    {
      name: 'kriyanta-world',
      version: 1,
      storage: createJSONStorage(() => localStorage),
      partialize: (s): WorldData => ({
        shop: s.shop, chats: s.chats, catalog: s.catalog, sheets: s.sheets, invoices: s.invoices, drafts: s.drafts,
        calendar: s.calendar, workflows: s.workflows, workflowVersions: s.workflowVersions, runs: s.runs,
        traces: s.traces, ledger: s.ledger, idReservations: s.idReservations, settings: s.settings,
      }),
    },
  ),
);

/** Back to the seed world (keeps the offline setting). */
export function resetWorld(): void {
  const offline = useWorld.getState().settings.offline;
  useWorld.setState({ ...seedWorld(), settings: { offline } });
}

/** Functional update of one run: every engine state change goes through here (checkpoint). */
export function patchRun(runId: string, fn: (run: Run) => Run): void {
  useWorld.setState((s) => {
    const run = s.runs[runId];
    return run ? { runs: { ...s.runs, [runId]: fn(run) } } : {};
  });
}

export function putRun(run: Run): void {
  useWorld.setState((s) => ({ runs: { ...s.runs, [run.id]: run } }));
}

export function putLedger(entry: LedgerEntry): void {
  useWorld.setState((s) => ({ ledger: { ...s.ledger, [entry.key]: entry } }));
}

export function reserveId(key: string, id: string): void {
  useWorld.setState((s) => ({ idReservations: { ...s.idReservations, [key]: id } }));
}
