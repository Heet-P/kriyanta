import { loadEnv } from 'vite';
import { afterAll, beforeAll, describe, expect, it, vi } from 'vitest';
import { chooseFlash, formatFrames, handleAIRequest } from '../../api/_lib/gemini.ts';
import { SAMPLE_INPUTS, SAMPLE_TRACES, resetWorld, useWorld } from '../store';
import { startRun } from '../engine/execute';
import { validateWorkflow } from '../engine/validate';
import { compileFromNarration, compileFromTrace } from './compile';

describe('/api/ai handler (no key)', () => {
  it('reports unavailable and refuses politely, so the app falls back to local', async () => {
    expect((await handleAIRequest('GET', null, {})).body).toEqual({ available: false, reason: 'GEMINI_API_KEY is not set on the server' });
    const post = await handleAIRequest('POST', { task: 'extract', input: { text: 'x', schema: {} } }, {});
    expect(post.status).toBe(503);
    expect(post.body).toMatchObject({ ok: false, code: 'NO_KEY' });
  });

  it('rejects malformed requests', async () => {
    const r = await handleAIRequest('POST', '{"task":"rm -rf"}', { GEMINI_API_KEY: 'k' });
    expect(r).toMatchObject({ status: 400, body: { ok: false, code: 'BAD_REQUEST' } });
  });

  it('picks the newest stable flash model from the list', () => {
    expect(chooseFlash(['gemini-2.0-flash', 'gemini-2.5-flash', 'gemini-2.5-flash-lite', 'gemini-2.5-pro', 'gemini-3.0-flash-preview-tts']))
      .toBe('gemini-2.5-flash');
    expect(chooseFlash(['gemini-pro', 'gemini-flash-latest'])).toBe('gemini-flash-latest');
  });

  it('formats screen-recording frames: full text when the app changes, new lines otherwise', () => {
    const out = formatFrames([
      { t: 0, app: 'com.whatsapp', text: 'Rahul\n2 white shirt chahiye', newText: 'Rahul\n2 white shirt chahiye' },
      { t: 2400, app: 'com.whatsapp', text: 'Rahul\n2 white shirt chahiye\nok', newText: 'ok' },
      { t: 5000, app: 'com.google.android.apps.docs.editors.sheets', text: 'Orders\nRahul 2', newText: 'Rahul 2' },
    ]);
    expect(out).toContain('--- frame 1 · t=0s · app=com.whatsapp\nFULL:\nRahul\n2 white shirt chahiye');
    expect(out).toContain('--- frame 2 · t=2.4s · app=com.whatsapp\nNEW:\nok');
    expect(out).toContain('app=com.google.android.apps.docs.editors.sheets\nFULL:\nOrders\nRahul 2');
  });
});

// ───────────── Live end-to-end against Gemini (runs only when app/.env.local has GEMINI_API_KEY) ─────────────

const env = loadEnv('development', process.cwd(), '');
const live = !!env.GEMINI_API_KEY;

describe.skipIf(!live)('live Gemini: compile + run through the real client path', () => {
  beforeAll(() => {
    // Route the browser client's fetch('/api/ai') to the server handler. Everything else
    // (the Gemini SDK's own HTTPS calls) must reach the real network, or it would loop back here.
    const realFetch = globalThis.fetch;
    vi.stubGlobal('window', globalThis); // the browser client checks for window; jsPDF needs a real one
    vi.stubGlobal('fetch', async (url: string | URL | Request, init?: RequestInit) => {
      if (String(url) !== '/api/ai') return realFetch(url, init);
      const out = await handleAIRequest(init?.method ?? 'GET', init?.body ?? null, env, init?.signal ?? undefined);
      init?.signal?.throwIfAborted();
      return new Response(JSON.stringify(out.body), { status: out.status, headers: { 'Content-Type': 'application/json' } });
    });
    resetWorld();
  });
  afterAll(() => vi.unstubAllGlobals());

  it('compiles the orders demonstration (Gemini, or a fast visible fallback) and runs Priya', async () => {
    const started = Date.now();
    const r = await compileFromTrace(SAMPLE_TRACES.orders, { offline: false });
    console.info(`[live] compile took ${Date.now() - started} ms`);
    expect(Date.now() - started).toBeLessThan(27_000); // 25 s budget, then local fallback
    console.info(`[live] source=${r.source} model=${r.model ?? '-'} steps=${r.workflow.steps.map((s) => s.action).join(' → ')}`);
    console.info(`[live] reasoning:\n  ${r.reasoning.join('\n  ')}`);
    expect(validateWorkflow(r.workflow).filter((i) => i.severity === 'error')).toEqual([]);
    // Gemini within the budget, or a quick on-device fallback that says why (never a hang).
    if (r.source === 'local') expect(r.reasoning[0]).toMatch(/^Gemini .*on-device compiler built this workflow instead/);
    useWorld.getState().saveWorkflow(r.workflow);

    const run = startRun(r.workflow, SAMPLE_INPUTS.orders[0].payload, { offline: false, latencyMs: [0, 0] });
    const sendId = r.workflow.steps.find((s) => s.action === 'message.send')!.id;
    await vi.waitFor(() => expect(['WAITING_FOR_APPROVAL', 'FAILED', 'PARTIALLY_COMPLETED', 'WAITING_FOR_INPUT'])
      .toContain(useWorld.getState().runs[run.runId].state), { timeout: 30_000, interval: 100 });
    const paused = useWorld.getState().runs[run.runId];
    if (paused.state !== 'WAITING_FOR_APPROVAL') {
      console.info(`[live] run ${paused.state}:\n  ${paused.log.map((l) => `${l.stepId ?? '-'}: ${l.message}`).join('\n  ')}`);
      console.info(`[live] workflow: ${JSON.stringify(r.workflow.steps)}`);
    }
    expect(paused.state).toBe('WAITING_FOR_APPROVAL');
    console.info(`[live] run reached approval after ${Date.now() - started} ms total`);
    run.approve(sendId);
    const done = await run.done;
    console.info(`[live] run ${done.state}; Orders: ${JSON.stringify(useWorld.getState().sheets.Orders.rows)}`);
    expect(done.state).toBe('COMPLETED');
    expect(useWorld.getState().sheets.Orders.rows.at(-1)).toMatchObject({ Total: 1497 });
  }, 60_000);

  it('compiles a spoken Hinglish task (teach by voice) within the budget', async () => {
    const started = Date.now();
    const r = await compileFromNarration(
      'Jab bhi order aaye, price catalogue se lo, sheet mein daalo, bill banao aur WhatsApp pe confirm karo, bhejne se pehle mujhse poochna',
      { offline: false },
    );
    console.info(`[live voice] ${Date.now() - started} ms source=${r.source} model=${r.model ?? '-'} steps=${r.workflow.steps.map((s) => s.action).join(' → ')}`);
    console.info(`[live voice] reasoning:\n  ${r.reasoning.join('\n  ')}`);
    expect(Date.now() - started).toBeLessThan(27_000);
    expect(r.taughtBy).toBe('voice');
    if (r.source === 'local') expect(r.reasoning[0]).toMatch(/^Gemini .*on-device compiler built this workflow instead/);
    expect(validateWorkflow(r.workflow).filter((i) => i.severity === 'error')).toEqual([]);
    expect(r.workflow.steps.some((s) => s.action === 'message.send' && s.requires_approval)).toBe(true);
  }, 30_000);
});
