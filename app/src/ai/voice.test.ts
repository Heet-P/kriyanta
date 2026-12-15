import { beforeEach, describe, expect, it } from 'vitest';
import { startRun } from '../engine/execute';
import { validateWorkflow } from '../engine/validate';
import type { Run } from '../engine/types';
import { SAMPLE_INPUTS, resetWorld, useWorld } from '../store';
import { applyClarification, compileFromNarration } from './compile';
import { detectScenario } from './voice-compiler';

const FAST = { offline: true, latencyMs: [0, 0] as [number, number] };
const world = () => useWorld.getState();
const HERO = 'Jab bhi order aaye, price catalogue se lo, sheet mein daalo, bill banao aur WhatsApp pe confirm karo, bhejne se pehle mujhse poochna';

async function untilState(runId: string, state: Run['state']) {
  for (let i = 0; i < 400; i++) {
    if (world().runs[runId]?.state === state) return world().runs[runId];
    await new Promise((r) => setTimeout(r, 5));
  }
  throw new Error(`run stuck in ${world().runs[runId]?.state}`);
}

describe('teach by voice (offline intent compiler)', () => {
  beforeEach(() => resetWorld());

  it('detects the task family', () => {
    expect(detectScenario(HERO)).toBe('orders');
    expect(detectScenario('receipt ki photo se kharcha sheet mein daalo')).toBe('expenses');
    expect(detectScenario('registration aaye toh participant sheet mein daalo')).toBe('events');
  });

  it('the Hinglish orders sentence compiles to the full order flow and runs Priya end to end', async () => {
    const r = await compileFromNarration(HERO, { offline: true });
    expect(r).toMatchObject({ source: 'local', taughtBy: 'voice' });
    expect(validateWorkflow(r.workflow).filter((i) => i.severity === 'error')).toEqual([]);
    expect(r.workflow.steps.map((s) => s.action)).toEqual([
      'ai.extract', 'validate.required', 'catalog.lookup', 'math.multiply', 'sheet.append_row',
      'id.generate', 'invoice.generate', 'message.prepare', 'message.send',
    ]);
    expect(r.workflow.steps.find((s) => s.action === 'message.send')!.requires_approval).toBe(true);
    expect(r.reasoning).toContain('"price catalogue se lo" → catalogue lookup for the price, then total = quantity × price.');
    expect(r.reasoning.some((l) => l.startsWith('"bhejne se pehle mujhse poochna" → I wait for your approval'))).toBe(true);
    expect(world().traces[r.workflow.sourceTraceId!].events[0]).toMatchObject({ type: 'voice_note', value: HERO });

    const sheetQ = r.clarifications.find((c) => c.field === 'sheet')!;
    expect(sheetQ.options![0]).toBe('Orders');
    const wf = applyClarification(r.workflow, { ...sheetQ, answer: 'Orders' });
    world().saveWorkflow(wf);

    const run = startRun(wf, SAMPLE_INPUTS.orders[0].payload, FAST);
    await untilState(run.runId, 'WAITING_FOR_APPROVAL');
    run.approve('send_message');
    expect((await run.done).state).toBe('COMPLETED');
    expect(world().sheets.Orders.rows).toEqual([{ Customer: 'Priya Nair', Product: 'Black T-shirt', Qty: 3, 'Unit price': 499, Total: 1497 }]);
    expect(world().invoices).toHaveLength(1);
    expect(world().drafts[0]).toMatchObject({ sent: true, channel: 'whatsapp' });
    expect(world().drafts[0].text).toMatch(/^Thank you Priya Nair! Your order of 3 x Black T-shirt is confirmed\. Total: ₹1497\. Invoice INV-0001\./);
  });

  it('no "bill banao" → no invoice step', async () => {
    const r = await compileFromNarration('Jab bhi order aaye, price catalogue se lo, sheet mein daalo aur WhatsApp pe confirm karo', { offline: true });
    const actions = r.workflow.steps.map((s) => s.action);
    expect(actions).not.toContain('invoice.generate');
    expect(actions).not.toContain('id.generate');
    expect(validateWorkflow(r.workflow).filter((i) => i.severity === 'error')).toEqual([]);
    const text = r.workflow.steps.find((s) => s.id === 'prepare_message')!.inputs.text as string;
    expect(text).not.toMatch(/Invoice/);
  });

  it('the expenses sentence compiles to the expenses flow (draft only, nothing sent)', async () => {
    const r = await compileFromNarration('receipt ki photo se kharcha sheet mein daalo aur manager ko email draft karo', { offline: true });
    expect(r.workflow.scenario).toBe('expenses');
    expect(r.workflow.trigger.type).toBe('photo');
    expect(r.workflow.steps.map((s) => s.action)).toEqual([
      'ocr.read', 'ai.extract', 'validate.required', 'sheet.append_row', 'message.prepare',
    ]);
    expect(r.clarifications.map((c) => c.field)).toEqual(['sheet', 'recipient_email']);
    const wf = applyClarification(r.workflow, { ...r.clarifications[1], answer: 'manager@sharmafashion.in' });
    expect(wf.constants.recipient_email).toBe('manager@sharmafashion.in');

    const run = await startRun(wf, SAMPLE_INPUTS.expenses[1].payload, FAST).done;
    expect(run.state).toBe('COMPLETED');
    expect(world().sheets.Expenses.rows.at(-1)).toEqual({ Date: '13/12/2026', Merchant: 'Swiggy', Amount: 245 });
    expect(world().drafts[0]).toMatchObject({ to: 'manager@sharmafashion.in', channel: 'email', sent: false });
  });

  it('events by voice: duplicate check, ID, sheet, confirmation, calendar', async () => {
    const r = await compileFromNarration(
      'Registration aaye toh pehle check karo already registered toh nahi, Participants sheet mein daalo, ID do, email pe confirm karo aur calendar invite bhejo',
      { offline: true });
    expect(r.workflow.steps.map((s) => s.action)).toEqual([
      'ai.extract', 'validate.required', 'sheet.find_duplicate', 'id.generate', 'sheet.append_row',
      'message.prepare', 'message.send', 'calendar.create_event',
    ]);
    expect(r.clarifications).toEqual([]); // the sheet was named
    const rohan = startRun(r.workflow, SAMPLE_INPUTS.events[0].payload, FAST);
    await untilState(rohan.runId, 'WAITING_FOR_APPROVAL');
    rohan.approve('send_message');
    expect((await rohan.done).state).toBe('COMPLETED');
    expect(world().sheets.Participants.rows.at(-1)).toEqual({ ID: 'KRY-EVT-003', Name: 'Rohan Das', Email: 'rohan.das@iitb.ac.in', College: 'IIT Bombay' });
  });
});
