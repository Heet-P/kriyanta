import { useEffect, useMemo, useRef, useState } from 'react';
import { motion } from 'motion/react';
import { ArrowRight, BellRing, CircleAlert, Info, LoaderCircle, Repeat, Send, TriangleAlert } from 'lucide-react';
import { useWorld, SAMPLE_INPUTS, SAMPLE_TRACES, compileFromTrace, parseSharedMessage } from '../lib/api';
import type { Run, Workflow } from '../lib/api';
import { useUI } from '../state';
import { launchRun, saveWorkflow } from '../lib/actions';
import { latestWorkflows, sel, clockTime } from '../lib/world';
import { RouteGraph } from './RouteGraph';
import { RunStateChip } from './chips';
import { useActiveRun } from '../phone/Overlays';

let noteId = 0;
/** "calc_total.result" → "total", "lookup_price.unit_price" → "unit price". */
function valueLabel(k: string) {
  const [step, ...rest] = k.split('.');
  const last = rest.pop();
  if (!last) return k.replace(/_/g, ' ');
  if (['result', 'id', 'label', 'text'].includes(last)) return step.replace(/^(calc|gen|make|classify|read|lookup)_/, '').replace(/_/g, ' ');
  return last.replace(/_/g, ' ');
}
export function deliver(wf: Workflow, payload: string, label: string) {
  const isImage = /^(\/|data:image|https?:\/\/).*\.(png|jpe?g|webp)$|^data:image/i.test(payload);
  const p = parseSharedMessage(payload);
  useUI.getState().set({
    incoming: {
      id: `n${++noteId}`,
      from: isImage ? 'Receipt photo' : p.sender ?? label.split(':')[0],
      text: isImage ? 'New receipt received. Tap to file it.' : p.text,
      payload,
      label,
      workflowId: wf.id,
    },
    mobileView: 'phone',
  });
}

/** Save a freshly taught workflow and send it the first sample input (Priya's order) right away. */
export function runSampleNow(wf: Workflow) {
  saveWorkflow(wf);
  const inp = (SAMPLE_INPUTS[wf.scenario] ?? [])[0];
  useUI.getState().set({ brainTab: 'run', activeWorkflowId: wf.id });
  if (inp) deliver(wf, inp.payload, inp.label);
}

export function RunView() {
  const wfsRaw = useWorld((s: any) => s.workflows);
  const workflows = useMemo(() => latestWorkflows(sel.workflows({ workflows: wfsRaw })), [wfsRaw]);
  const activeWorkflowId = useUI((s) => s.activeWorkflowId);
  const set = useUI((s) => s.set);
  const { run, wf: runWf } = useActiveRun();
  const wf = workflows.find((w) => w.id === activeWorkflowId) ?? workflows[0];

  if (!wf) return <NoWorkflow />;
  const shownWf = run && runWf && runWf.id === wf.id ? runWf : wf;

  return (
    <div className="runview">
      <header className="view-head">
        <div>
          <p className="view-hi dev">चलाएँ</p>
          <h2>{run && runWf?.id === wf.id ? 'Running on a new message' : 'Try it on a message it has never seen'}</h2>
          <p className="view-sub">
            {workflows.length > 1 ? (
              <select className="wf-select" value={wf.id} onChange={(e) => set({ activeWorkflowId: e.target.value, activeRunId: null })} aria-label="Workflow">
                {workflows.map((w) => <option key={w.id} value={w.id}>{w.name} (v{w.version})</option>)}
              </select>
            ) : <>{wf.name} · v{wf.version}</>}
          </p>
        </div>
        <div className="view-actions">
          {run && runWf?.id === wf.id && <RunStateChip state={run.state} />}
          {run && runWf?.id === wf.id && ['COMPLETED', 'PARTIALLY_COMPLETED', 'FAILED', 'CANCELLED'].includes(run.state) && (
            <button className="btn btn--line" onClick={() => launchRun(runWf, run.trigger.payload)} data-testid="run-again">
              <Repeat size={15} /> Run the same message again
            </button>
          )}
        </div>
      </header>
      <div className="run-grid">
        <aside className="run-side">
          <Inputs wf={wf} />
          {run && runWf?.id === wf.id && <Extracted run={run} wf={runWf} />}
        </aside>
        <div className="run-main">
          <div className="run-canvas">
            <RouteGraph wf={shownWf} run={run && runWf?.id === wf.id ? run : undefined} mode="run" />
          </div>
          <RunLog run={run && runWf?.id === wf.id ? run : undefined} />
        </div>
      </div>
    </div>
  );
}

function Inputs({ wf }: { wf: Workflow }) {
  const inputs = SAMPLE_INPUTS[wf.scenario] ?? [];
  const [text, setText] = useState('');
  const incoming = useUI((s) => s.incoming);
  return (
    <section className="inputs" aria-label="New messages">
      <h3 className="sec-h"><BellRing size={14} /> Send to the phone</h3>
      <ul>
        {inputs.map((inp) => {
          const p = parseSharedMessage(inp.payload);
          const pending = incoming?.payload === inp.payload;
          return (
            <li key={inp.label}>
              <button className={`input-row${pending ? ' is-pending' : ''}`} onClick={() => deliver(wf, inp.payload, inp.label)} data-testid={`send-${inp.label.split(':')[0].toLowerCase()}`}>
                <span className="input-main">
                  <strong>{inp.label}</strong>
                  <small>{p.text.startsWith('/samples') ? 'Photo of a cab receipt' : p.text}</small>
                </span>
                <span className="input-go">{pending ? 'On the phone' : <>Send <Send size={13} /></>}</span>
              </button>
            </li>
          );
        })}
      </ul>
      <form className="input-own" onSubmit={(e) => { e.preventDefault(); if (text.trim()) { deliver(wf, text.trim(), 'You: typed message'); setText(''); } }}>
        <textarea rows={2} value={text} onChange={(e) => setText(e.target.value)} placeholder={wf.scenario === 'orders' ? 'Or type an order, e.g. “Ravi Kumar, 4 white tee, 98111 00000”' : 'Or type your own message'} aria-label="Your own message" />
        <button className="btn btn--line btn--sm" disabled={!text.trim()}>Send</button>
      </form>
    </section>
  );
}

function Extracted({ run, wf }: { run: Run; wf: Workflow }) {
  const ex = wf.steps.find((s) => s.action === 'ai.extract');
  const out = ex ? (run.steps[ex.id]?.output as Record<string, unknown> | undefined) : undefined;
  const lookups = wf.steps.filter((s) => s.action === 'catalog.lookup' || s.action.startsWith('math.') || s.action === 'id.generate' || s.action === 'text.classify');
  const extra: [string, unknown][] = [];
  for (const s of lookups) {
    const o = run.steps[s.id]?.output as Record<string, unknown> | undefined;
    if (!o) continue;
    for (const [k, v] of Object.entries(o)) if (['unit_price', 'matched_name', 'result', 'id', 'label'].includes(k)) extra.push([`${s.id}.${k}`, v]);
  }
  if (!out) return null;
  const fields = Object.entries(out).filter(([k]) => k !== 'missing');
  const missing = Array.isArray(out.missing) ? (out.missing as string[]) : [];
  return (
    <section className="extracted" aria-label="Values found">
      <h3 className="sec-h">Values found in this message</h3>
      <dl>
        {[...fields, ...extra].map(([k, v]) => (
          <motion.div key={k} initial={{ opacity: 0, y: 6 }} animate={{ opacity: 1, y: 0 }}>
            <dt className="mono" title={k}>{valueLabel(k)}</dt>
            <dd data-fly-value={v == null ? '' : String(v)} className={v == null || v === '' ? 'is-missing' : ''}>{v == null || v === '' ? 'missing' : String(v)}</dd>
          </motion.div>
        ))}
      </dl>
      {missing.length > 0 && <p className="extracted-miss"><CircleAlert size={13} /> Not in the message: {missing.join(', ')}.</p>}
    </section>
  );
}

function RunLog({ run }: { run?: Run }) {
  const ref = useRef<HTMLOListElement>(null);
  useEffect(() => { ref.current?.scrollTo({ top: ref.current.scrollHeight, behavior: 'smooth' }); }, [run?.log.length]);
  return (
    <section className="runlog" aria-label="Run log">
      <h3 className="sec-h">Log {run && <span className="mono runlog-id">{run.id}</span>}</h3>
      {!run ? (
        <p className="runlog-empty">Send a message to the phone and tap the notification. Each step lights up as it runs.</p>
      ) : (
        <ol ref={ref}>
          {run.log.map((l, i) => (
            <li key={i} className={`lg lg--${l.level}`}>
              <span className="lg-t num">{clockTime(l.at)}:{String(new Date(l.at).getSeconds()).padStart(2, '0')}</span>
              {l.level === 'error' ? <CircleAlert size={13} /> : l.level === 'warn' ? <TriangleAlert size={13} /> : <Info size={13} />}
              {l.stepId && <span className="lg-step mono">{l.stepId}</span>}
              <span className="lg-msg">{l.message}</span>
            </li>
          ))}
        </ol>
      )}
    </section>
  );
}

function NoWorkflow() {
  const offline = useWorld((s: any) => Boolean(s.settings?.offline));
  const set = useUI((s) => s.set);
  const [busy, setBusy] = useState(false);
  const learn = async () => {
    setBusy(true);
    try {
      const res = await compileFromTrace(SAMPLE_TRACES.orders, { offline });
      useUI.getState().set({ analysis: { status: 'done', trace: SAMPLE_TRACES.orders, workflow: res.workflow, clarifications: res.clarifications, source: res.source, reasoning: res.reasoning } });
      saveWorkflow(res.workflow);
      set({ brainTab: 'run' });
    } finally { setBusy(false); }
  };
  return (
    <div className="empty-view">
      <p className="view-hi dev">चलाएँ</p>
      <h2>Nothing to run yet</h2>
      <p>Kriyanta runs only workflows it has learned and checked. Teach one, or learn the order workflow from the sample demonstration in one tap.</p>
      <div className="empty-actions">
        <button className="btn btn--yellow" onClick={learn} disabled={busy}>{busy ? <><LoaderCircle size={15} className="spin" /> Learning…</> : 'Learn the sample order workflow'}</button>
        <button className="btn btn--line" onClick={() => set({ brainTab: 'trace' })}>Teach a task <ArrowRight size={15} /></button>
      </div>
    </div>
  );
}
