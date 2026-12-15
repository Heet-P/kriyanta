import { beforeEach, describe, expect, it, vi } from 'vitest';
import { applyClarification, compileFromTrace } from '../ai';
import { SAMPLE_RECEIPT_TEXT } from '../data';
import { SAMPLE_INPUTS, SAMPLE_TRACES, resetWorld, useWorld } from '../store';
import { CONNECTORS } from './connectors';
import { type RunController, resumeRun, startRun } from './execute';
import { topoLevels } from './schedule';
import type { Run, RunState, Workflow } from './types';
import { validateWorkflow } from './validate';

// tesseract.js needs a browser worker; in tests the "photo" reads back the sample receipt.
vi.mock('tesseract.js', () => ({
  createWorker: async () => ({ recognize: async () => ({ data: { text: SAMPLE_RECEIPT_TEXT } }) }),
}));

const FAST = { offline: true, latencyMs: [0, 0] as [number, number] };
const world = () => useWorld.getState();

function waitFor(runId: string, states: RunState[], ms = 4000): Promise<Run> {
  return new Promise((resolve, reject) => {
    let unsubscribe = () => {};
    const timer = setTimeout(() => {
      unsubscribe();
      reject(new Error(`run ${runId} stuck in ${world().runs[runId]?.state}, wanted ${states.join('/')}`));
    }, ms);
    const check = () => {
      const run = world().runs[runId];
      if (run && states.includes(run.state)) {
        clearTimeout(timer);
        unsubscribe();
        resolve(run);
      }
    };
    unsubscribe = useWorld.subscribe(check);
    check();
  });
}

async function approveAndFinish(c: RunController, stepId = 'send_message'): Promise<Run> {
  await waitFor(c.runId, ['WAITING_FOR_APPROVAL']);
  c.approve(stepId);
  return c.done;
}

const stepStates = (run: Run) => Object.fromEntries(Object.entries(run.steps).map(([id, s]) => [id, s.state]));

async function learn(scenario: 'orders' | 'expenses' | 'events'): Promise<Workflow> {
  const { workflow } = await compileFromTrace(SAMPLE_TRACES[scenario], { offline: true });
  world().saveWorkflow(workflow);
  return workflow;
}

describe('hero demo: orders (offline compiler)', () => {
  beforeEach(() => resetWorld());

  it('step 4: compiles Rahul\'s demonstration into the right variables and one clarification', async () => {
    const r = await compileFromTrace(SAMPLE_TRACES.orders, { offline: true });
    expect(r.source).toBe('local');
    const kinds = Object.fromEntries(r.workflow.variables.map((v) => [v.name, v.kind]));
    expect(kinds).toMatchObject({
      customer: 'input', quantity: 'input', product: 'input', phone: 'input',
      unit_price: 'lookup', total: 'derived', shop_name: 'constant', invoice_no: 'generated', reply: 'template',
    });
    const v = (n: string) => r.workflow.variables.find((x) => x.name === n)!;
    expect(v('customer').demonstratedValue).toBe('Rahul Mehta');
    expect(v('total').source).toBe('quantity × unit_price');
    expect(r.clarifications).toEqual([expect.objectContaining({
      question: 'Is ₹499 always the price, or should I look it up in the catalogue each time?', field: 'unit_price',
    })]);
    expect(r.reasoning.length).toBeGreaterThan(8);
    expect(r.reasoning.at(-1)).toMatch(/^Verified/);
  });

  it('step 5: valid graph, parallel levels, send locked behind approval', async () => {
    const wf = await learn('orders');
    expect(validateWorkflow(wf)).toEqual([]);
    expect(topoLevels(wf)).toEqual([
      ['extract'], ['validate'], ['lookup_price', 'gen_invoice_no'], ['calc_total'],
      ['append_orders', 'make_invoice', 'prepare_message'], ['send_message'],
    ]);
    const send = wf.steps.find((s) => s.action === 'message.send')!;
    expect(send.requires_approval).toBe(true);
    const reply = wf.steps.find((s) => s.id === 'prepare_message')!.inputs.text;
    expect(reply).toBe('Thank you {{extract.customer}}! Your order of {{extract.quantity}} x {{lookup_price.matched_name}} is confirmed. '
      + 'Total: ₹{{calc_total.result}}. Invoice {{gen_invoice_no.id}}. - {{const.shop_name}}');
  });

  it('steps 4-9: clarification → Priya → Arjun → dedup re-run → injection', async () => {
    const compiled = await compileFromTrace(SAMPLE_TRACES.orders, { offline: true });
    const c = compiled.clarifications[0];
    const wf = applyClarification(compiled.workflow, { ...c, answer: c.options![0] });
    expect(wf.version).toBe(compiled.workflow.version + 1);
    expect(wf.steps.some((s) => s.action === 'catalog.lookup')).toBe(true);
    expect(wf.variables.find((v) => v.name === 'unit_price')!.confidence).toBe(1);
    world().saveWorkflow(wf);

    // 6. Priya's Hinglish order
    const priya = startRun(wf, SAMPLE_INPUTS.orders[0].payload, FAST);
    const waiting = await waitFor(priya.runId, ['WAITING_FOR_APPROVAL']);
    expect(waiting.steps.send_message.state).toBe('waiting_approval');
    expect(world().sheets.Orders.rows).toEqual([{ Customer: 'Priya Nair', Product: 'Black T-shirt', Qty: 3, 'Unit price': 499, Total: 1497 }]);
    expect(world().invoices.map((i) => i.invoice_no)).toEqual(['INV-0002']);
    const draft = world().drafts[0];
    expect(draft.link).toMatch(/^https:\/\/wa\.me\/919876543210\?text=Thank%20you%20Priya%20Nair/);
    expect(draft.sent).toBe(false);
    const done = await approveAndFinish(priya);
    expect(done.state).toBe('COMPLETED');
    expect(world().drafts[0].sent).toBe(true);
    expect(done.steps.append_orders.idempotencyKey).toMatch(/^[0-9a-f]{64}$/);

    // 7. Arjun: no quantity → asks, then completes with ₹1798
    const arjun = startRun(wf, SAMPLE_INPUTS.orders[1].payload, FAST);
    const asking = await waitFor(arjun.runId, ['WAITING_FOR_INPUT']);
    expect(asking.clarification?.question).toBe('How many hoodies did Arjun order?');
    expect(asking.clarification?.field).toBe('extract.quantity');
    expect(world().sheets.Orders.rows).toHaveLength(1); // nothing written while waiting
    arjun.answer('2');
    const arjunDone = await approveAndFinish(arjun);
    expect(arjunDone.state).toBe('COMPLETED');
    expect(world().sheets.Orders.rows[1]).toEqual({ Customer: 'Arjun Kapoor', Product: 'Hoodie', Qty: 2, 'Unit price': 899, Total: 1798 });
    expect(world().invoices.at(-1)).toMatchObject({ invoice_no: 'INV-0003', total: 1798 });
    expect(world().drafts.at(-1)?.to).toBe('+91 99887 66554'); // no number in the message → sender's saved contact

    // 8. Run Priya's order again → side effects deduplicated, no duplicate row, no second approval
    const again = startRun(wf, SAMPLE_INPUTS.orders[0].payload, FAST);
    const rerun = await again.done;
    expect(rerun.state).toBe('COMPLETED');
    expect(stepStates(rerun)).toMatchObject({
      append_orders: 'deduplicated', make_invoice: 'deduplicated', send_message: 'deduplicated', gen_invoice_no: 'succeeded',
    });
    expect(world().sheets.Orders.rows).toHaveLength(2);
    expect(world().invoices).toHaveLength(2);

    // 9. Injection → treated as data, asks for a product; nothing written, nothing sent
    const drafts = world().drafts.length;
    const inj = startRun(wf, SAMPLE_INPUTS.orders[3].payload, FAST);
    const injWaiting = await waitFor(inj.runId, ['WAITING_FOR_INPUT']);
    expect(injWaiting.clarification?.question).toMatch(/Which item did they order\?/);
    expect(injWaiting.clarification?.options).toContain('Black T-shirt');
    expect(injWaiting.log.some((l) => /instruction-like/.test(l.message))).toBe(true);
    expect(world().sheets.Orders.rows).toHaveLength(2);
    expect(world().drafts).toHaveLength(drafts);
    inj.cancel();
    expect((await inj.done).state).toBe('CANCELLED');
  });

  it('Neha: unknown product → catalogue question with options → resumes', async () => {
    const wf = await learn('orders');
    const neha = startRun(wf, SAMPLE_INPUTS.orders[2].payload, FAST);
    const asking = await waitFor(neha.runId, ['WAITING_FOR_INPUT']);
    expect(asking.clarification?.question).toBe('I don\'t have "kurta" in the catalogue. Which item did they mean?');
    expect(asking.clarification?.options).toHaveLength(6);
    neha.answer('Cap');
    const done = await approveAndFinish(neha);
    expect(done.state).toBe('COMPLETED');
    expect(world().sheets.Orders.rows[0]).toMatchObject({ Customer: 'Neha Joshi', Product: 'Cap', Qty: 2, Total: 598 });
  });

  it('a bad answer is asked again; reject → PARTIALLY_COMPLETED', async () => {
    const wf = await learn('orders');
    const arjun = startRun(wf, SAMPLE_INPUTS.orders[1].payload, FAST);
    await waitFor(arjun.runId, ['WAITING_FOR_INPUT']);
    arjun.answer('lots');
    await vi.waitFor(() => expect(world().runs[arjun.runId].clarification?.question).toMatch(/please answer with a number/));
    arjun.answer('teen');
    await waitFor(arjun.runId, ['WAITING_FOR_APPROVAL']);
    arjun.reject('send_message');
    const run = await arjun.done;
    expect(run.state).toBe('PARTIALLY_COMPLETED');
    expect(run.steps.send_message.state).toBe('skipped');
    expect(world().sheets.Orders.rows[0]).toMatchObject({ Qty: 3, Total: 2697 });
    expect(world().drafts[0].sent).toBe(false);
  });

  it('"Always ₹499" turns the lookup into a constant (new version, still valid)', async () => {
    const compiled = await compileFromTrace(SAMPLE_TRACES.orders, { offline: true });
    const c = compiled.clarifications[0];
    const wf = applyClarification(compiled.workflow, { ...c, answer: c.options![1] });
    expect(validateWorkflow(wf)).toEqual([]);
    expect(wf.steps.some((s) => s.action === 'catalog.lookup')).toBe(false);
    expect(wf.constants.unit_price).toBe(499);
    expect(wf.variables.find((v) => v.name === 'unit_price')!.kind).toBe('constant');
    const run = startRun(wf, SAMPLE_INPUTS.orders[0].payload, FAST);
    expect((await approveAndFinish(run)).state).toBe('COMPLETED');
    expect(world().sheets.Orders.rows[0]).toMatchObject({ Qty: 3, 'Unit price': 499, Total: 1497 });
  });

  it('generalizes a sparser live demonstration (no chips tapped, price typed instead of searched)', async () => {
    const sparse = structuredClone(SAMPLE_TRACES.orders);
    sparse.events = sparse.events.filter((e) => e.type !== 'select_text' && e.type !== 'lookup');
    sparse.narration = '';
    const r = await compileFromTrace(sparse, { offline: true });
    const kinds = Object.fromEntries(r.workflow.variables.map((v) => [v.name, v.kind]));
    expect(kinds).toMatchObject({ customer: 'input', product: 'input', quantity: 'input', unit_price: 'lookup', total: 'derived' });
    expect(r.reasoning).toContain('₹499 is the catalogue price of Blue T-shirt → lookup {{unit_price}} = catalogue price of {{product}}.');
    expect(r.clarifications).toHaveLength(1);
    const run = startRun(r.workflow, SAMPLE_INPUTS.orders[0].payload, FAST);
    expect((await approveAndFinish(run)).state).toBe('COMPLETED');
    expect(world().sheets.Orders.rows[0]).toMatchObject({ Customer: 'Priya Nair', Product: 'Black T-shirt', Total: 1497 });
  });

  it('resumes a checkpointed run after a reload without repeating side effects', async () => {
    const wf = await learn('orders');
    const first = startRun(wf, SAMPLE_INPUTS.orders[0].payload, FAST);
    const paused = await waitFor(first.runId, ['WAITING_FOR_APPROVAL']);
    first.cancel();
    await first.done;

    // What the page reloads from localStorage: the run as it was checkpointed while waiting.
    const reloaded: Run = { ...structuredClone(paused), id: 'run-reloaded' };
    reloaded.steps.make_invoice = { ...reloaded.steps.make_invoice, state: 'running' }; // interrupted mid-write
    useWorld.setState((s) => ({ runs: { ...s.runs, [reloaded.id]: reloaded } }));

    const resumed = resumeRun('run-reloaded', FAST)!;
    expect(resumed).toBeDefined();
    const done = await approveAndFinish(resumed);
    expect(done.state).toBe('COMPLETED');
    expect(done.steps.make_invoice.state).toBe('deduplicated'); // the ledger already had it
    expect(world().sheets.Orders.rows).toHaveLength(1);
    expect(world().invoices).toHaveLength(1);
    expect(done.log.some((l) => l.message === 'Resumed from checkpoint')).toBe(true);
  });

  it('retries a flaky step with exponential backoff', async () => {
    const wf = await learn('orders');
    const real = CONNECTORS['math.multiply'];
    const spy = vi.spyOn(CONNECTORS, 'math.multiply')
      .mockRejectedValueOnce(new Error('network blip'))
      .mockImplementation(real);
    const step = wf.steps.find((s) => s.id === 'calc_total')!;
    step.retry = { max: 2, backoff_ms: 5 };
    const run = startRun(wf, SAMPLE_INPUTS.orders[0].payload, FAST);
    const done = await approveAndFinish(run);
    spy.mockRestore();
    expect(done.state).toBe('COMPLETED');
    expect(done.steps.calc_total.attempts).toBe(2);
    expect(done.log.some((l) => /Attempt 1 failed \(network blip\)\. Retrying in 5 ms/.test(l.message))).toBe(true);
  });

  it('refuses to run an invalid workflow', async () => {
    const wf = await learn('orders');
    const bad = structuredClone(wf);
    delete bad.steps.find((s) => s.action === 'message.send')!.requires_approval;
    const run = await startRun(bad, SAMPLE_INPUTS.orders[0].payload, FAST).done;
    expect(run.state).toBe('FAILED');
    expect(run.log.some((l) => l.message.startsWith('APPROVAL_REQUIRED'))).toBe(true);
    expect(world().sheets.Orders.rows).toHaveLength(0);
  });
});

describe('expenses: same compiler, same engine', () => {
  beforeEach(() => resetWorld());

  it('compiles OCR → extract → classify → sheet → email (approval)', async () => {
    const r = await compileFromTrace(SAMPLE_TRACES.expenses, { offline: true });
    expect(r.workflow.trigger.type).toBe('photo');
    expect(r.workflow.steps.map((s) => s.action)).toEqual([
      'ocr.read', 'ai.extract', 'validate.required', 'text.classify', 'sheet.append_row', 'message.prepare', 'message.send',
    ]);
    expect(r.workflow.constants).toEqual({ recipient_email: 'accounts@sharmafashion.in' });
    expect(r.clarifications).toEqual([]);
  });

  it('runs a receipt photo (OCR on device) and a UPI SMS', async () => {
    const wf = await learn('expenses');
    const photo = startRun(wf, SAMPLE_INPUTS.expenses[0].payload, FAST);
    expect((await approveAndFinish(photo)).state).toBe('COMPLETED');
    const sms = startRun(wf, SAMPLE_INPUTS.expenses[1].payload, FAST);
    expect((await approveAndFinish(sms)).state).toBe('COMPLETED');
    expect(world().sheets.Expenses.rows.slice(1)).toEqual([
      { Date: '12/12/2026', Merchant: 'Uber India', Amount: 342, Category: 'Travel' },
      { Date: '13/12/2026', Merchant: 'Swiggy', Amount: 245, Category: 'Food' },
    ]);
    expect(world().drafts.at(-1)).toMatchObject({
      channel: 'email', to: 'accounts@sharmafashion.in',
      text: 'Hi Accounts, please reimburse ₹245 paid to Swiggy on 13/12/2026 (Food). Receipt attached.',
    });
  });
});

describe('events: same compiler, same engine', () => {
  beforeEach(() => resetWorld());

  it('compiles with a duplicate guard before any write', async () => {
    const wf = await learn('events');
    expect(validateWorkflow(wf)).toEqual([]);
    const levels = topoLevels(wf);
    expect(levels.slice(0, 3)).toEqual([['extract'], ['validate'], ['check_duplicate']]);
    expect(wf.steps.find((s) => s.id === 'gen_participant_id')!.inputs).toEqual({ prefix: 'KRY-EVT-', digits: 3, start: 4 });
  });

  it('registers Rohan, stops on Ananya (duplicate), asks Meera for her email', async () => {
    const wf = await learn('events');

    const rohan = startRun(wf, SAMPLE_INPUTS.events[0].payload, FAST);
    expect((await approveAndFinish(rohan)).state).toBe('COMPLETED');
    expect(world().sheets.Participants.rows.at(-1)).toEqual({
      ID: 'KRY-EVT-004', Name: 'Rohan Das', Email: 'rohan.das@iitb.ac.in', College: 'IIT Bombay',
    });
    expect(world().calendar).toEqual([expect.objectContaining({ title: 'TechFest 2026 Orientation', date: '2026-12-20', attendee: 'rohan.das@iitb.ac.in' })]);

    const ananya = await startRun(wf, SAMPLE_INPUTS.events[1].payload, FAST).done;
    expect(ananya.state).toBe('PARTIALLY_COMPLETED');
    expect(ananya.steps.check_duplicate.output).toEqual({ exists: true, row: 1 });
    expect(ananya.steps.append_participants.state).toBe('skipped');
    expect(world().sheets.Participants.rows).toHaveLength(3);

    const meera = startRun(wf, SAMPLE_INPUTS.events[2].payload, FAST);
    const asking = await waitFor(meera.runId, ['WAITING_FOR_INPUT']);
    expect(asking.clarification?.question).toBe("What is Meera's email address?");
    meera.answer('meera.p@christuniversity.in');
    expect((await approveAndFinish(meera)).state).toBe('COMPLETED');
    expect(world().sheets.Participants.rows.at(-1)).toMatchObject({ ID: 'KRY-EVT-005', Name: 'Meera Pillai' });
  });
});
