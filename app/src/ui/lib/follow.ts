/* Follows the active run and shows each artifact in the phone as it is made:
   the sheet row, the invoice, the WhatsApp draft, the calendar entry. */
import { useEffect } from 'react';
import { useWorld } from './api';
import type { Run, StepState, Workflow } from './api';
import { useUI } from '../state';
import { fly } from '../fx/fx';
import { sel } from './world';

const digits = (s: unknown) => String(s ?? '').replace(/\D/g, '').slice(-10);

export function useRunFollower() {
  useEffect(() => {
    let seen: Record<string, StepState> = {};
    let runId: string | null = null;
    const unsub = useWorld.subscribe((w: any) => {
      const ui = useUI.getState();
      if (!ui.activeRunId) return;
      if (ui.activeRunId !== runId) { runId = ui.activeRunId; seen = {}; }
      const run = w.runs[runId] as Run | undefined;
      if (!run) return;
      const wf = ((w.workflowVersions?.[run.workflowId] ?? []) as Workflow[]).find((v) => v.version === run.workflowVersion) ?? (w.workflows?.[run.workflowId] as Workflow | undefined);
      if (!wf) return;
      // Approval: show the draft that is about to leave the phone.
      if (run.state === 'WAITING_FOR_APPROVAL' && seen.__approval !== 'waiting_approval' && ui.followRun) {
        const prep = wf.steps.find((st) => st.action === 'message.prepare');
        const ri = (prep ? run.steps[prep.id]?.resolvedInputs : undefined) as Record<string, unknown> | undefined;
        const chats = sel.chats(w);
        const customer = Object.values(run.steps).map((sr) => { const o = (sr.output ?? {}) as Record<string, unknown>; return o.customer ?? o.customer_name ?? o.name; }).find((x) => typeof x === 'string' && x.trim() !== '');
        const match = ri && String(ri.channel ?? 'whatsapp') === 'whatsapp'
          ? chats.find((c) => digits(c.phone) && digits(c.phone) === digits(ri.to)) ?? chats.find((c) => c.from === customer)
          : undefined;
        ui.go('chats', { openChat: match?.from ?? null });
      }
      seen.__approval = run.state === 'WAITING_FOR_APPROVAL' ? 'waiting_approval' : 'pending';
      // A question about a message: show that sender's chat behind the question.
      if (run.state === 'WAITING_FOR_INPUT' && seen.__input !== 'waiting_input' && ui.followRun) {
        const sender = /^\[[^\]]+\]\s*([^:]+):/.exec(run.trigger.payload)?.[1]?.trim();
        const chat = sender ? sel.chats(w).find((c) => c.from === sender || (digits(c.phone) && digits(c.phone) === digits(sender))) : undefined;
        if (chat) ui.go('chats', { openChat: chat.from });
      }
      seen.__input = run.state === 'WAITING_FOR_INPUT' ? 'waiting_input' : 'pending';
      for (const step of wf.steps) {
        const sr = run.steps[step.id];
        if (!sr || seen[step.id] === sr.state) continue;
        seen[step.id] = sr.state;
        if (!ui.followRun) continue;
        const out = (sr.output ?? {}) as Record<string, unknown>;
        const ri = (sr.resolvedInputs ?? {}) as Record<string, unknown>;
        if (sr.state === 'deduplicated') {
          ui.showToast(`Already done earlier: “${step.title}” skipped, nothing written twice`);
          continue;
        }
        if (sr.state !== 'succeeded') continue;
        const at = Date.now();
        switch (step.action) {
          case 'sheet.append_row': {
            const sheet = String(ri.sheet ?? 'Orders');
            const rows = (w.sheets?.[sheet]?.rows?.length ?? 1) as number;
            const n = Number(out.row_number);
            const rowIdx = Number.isFinite(n) && n > 0 ? n - 1 : rows - 1;
            ui.go('sheet', { sheetName: sheet, highlight: { sheet, sheetRow: rowIdx, at } });
            window.setTimeout(() => flyRow(), 260);
            break;
          }
          case 'invoice.generate':
            ui.go('invoice', { highlight: { invoiceNo: String(out.invoice_no ?? ''), at } });
            break;
          case 'message.prepare': {
            const to = ri.to;
            const channel = String(ri.channel ?? 'whatsapp');
            const chats = sel.chats(w);
            const match = channel === 'whatsapp'
              ? chats.find((c) => digits(c.phone) && digits(c.phone) === digits(to)) ?? chats.find((c) => String(to ?? '').toLowerCase().includes(c.from.toLowerCase()))
              : undefined;
            ui.go('chats', { openChat: match?.from ?? null, highlight: { draftId: String(out.draft_ref ?? ''), at } });
            break;
          }
          case 'calendar.create_event':
            ui.go('calendar', { highlight: { eventId: String(out.event_ref ?? ''), at } });
            break;
        }
      }
    });
    return unsub;
  }, []);
}

/** Values fly from the brain panel's extracted-values card into the new sheet row. */
function flyRow() {
  const cells = document.querySelectorAll<HTMLElement>('tr.is-new [data-cell-value]');
  const sources = [...document.querySelectorAll<HTMLElement>('[data-fly-value]')];
  cells.forEach((cell, i) => {
    const v = (cell.dataset.cellValue ?? '').trim();
    if (!v) return;
    const src = sources.find((s) => (s.dataset.flyValue ?? '').trim().toLowerCase() === v.toLowerCase())
      ?? document.querySelector('[data-fly-src="message"]')
      ?? document.querySelector('.run-pill');
    if (!src) return;
    window.setTimeout(() => fly(v, src, cell, 'yellow'), i * 90);
  });
}
