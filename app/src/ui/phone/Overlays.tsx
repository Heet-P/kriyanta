import { useEffect, useMemo, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { CircleHelp, Lock, MessageCircle, Play, Send, ShieldAlert, X } from 'lucide-react';
import { useWorld, SAMPLE_TRACES, compileFromTrace } from '../lib/api';
import type { Run, Workflow } from '../lib/api';
import { useUI } from '../state';
import { sel, latestWorkflows, MINUTES_PER_RUN } from '../lib/world';
import { controllerFor, launchRun, saveWorkflow } from '../lib/actions';
import { Mark } from '../lib/meta';
import { RUN_LABEL, runTone } from '../brain/chips';

export function useActiveRun(): { run?: Run; wf?: Workflow } {
  const id = useUI((s) => s.activeRunId);
  const run = useWorld((s: any) => (id ? s.runs[id] : undefined)) as Run | undefined;
  const wf = useWorld((s: any) => {
    if (!run) return undefined;
    return (s.workflowVersions?.[run.workflowId] ?? []).find((v: Workflow) => v.version === run.workflowVersion) ?? s.workflows?.[run.workflowId];
  }) as Workflow | undefined;
  return { run, wf };
}

export function PhoneOverlays() {
  return (
    <>
      <IncomingBanner />
      <ApprovalSheet />
      <ClarifySheet />
      <SharePicker />
      <Toast />
    </>
  );
}

function IncomingBanner() {
  const note = useUI((s) => s.incoming);
  const set = useUI((s) => s.set);
  const wfsRaw = useWorld((s: any) => s.workflows);
  const wf = useMemo(() => {
    const list = latestWorkflows(sel.workflows({ workflows: wfsRaw }));
    return list.find((w) => w.id === note?.workflowId) ?? list[0];
  }, [wfsRaw, note?.workflowId]);
  return (
    <AnimatePresence>
      {note && (
        <motion.div
          key={note.id}
          className="heads-up"
          initial={{ y: -120, opacity: 0 }}
          animate={{ y: 0, opacity: 1 }}
          exit={{ y: -120, opacity: 0 }}
          transition={{ type: 'spring', stiffness: 380, damping: 32 }}
        >
          <button className="heads-up-main" onClick={() => wf && launchRun(wf, note.payload)} data-ghost="incoming" data-fly-src="message">
            <span className="hu-app"><MessageCircle size={14} /> Chats · now</span>
            <strong>{note.from}</strong>
            <span className="hu-text">{note.text}</span>
            {wf && <span className="hu-action"><Mark size={16} /> Tap to run “{wf.name}”</span>}
          </button>
          <button className="hu-close" onClick={() => set({ incoming: null })} aria-label="Dismiss"><X size={16} /></button>
        </motion.div>
      )}
    </AnimatePresence>
  );
}

export function RunPill() {
  const { run, wf } = useActiveRun();
  const set = useUI((s) => s.set);
  const [hidden, setHidden] = useState(false);
  const finished = run && ['COMPLETED', 'PARTIALLY_COMPLETED', 'FAILED', 'CANCELLED'].includes(run.state);
  useEffect(() => {
    setHidden(false);
    if (!finished) return;
    const t = window.setTimeout(() => setHidden(true), 5000);
    return () => window.clearTimeout(t);
  }, [finished, run?.id]);
  if (!run || !wf || hidden) return null;
  const steps = wf.steps;
  const done = steps.filter((s) => ['succeeded', 'deduplicated', 'skipped'].includes(run.steps[s.id]?.state)).length;
  const current = steps.find((s) => ['running', 'waiting_approval', 'waiting_input', 'retrying'].includes(run.steps[s.id]?.state));
  const tone = runTone(run.state);
  return (
    <motion.button
      className={`run-pill run-pill--${tone}`}
      initial={{ y: -20, opacity: 0 }}
      animate={{ y: 0, opacity: 1 }}
      onClick={() => set({ brainTab: 'run', mobileView: 'brain' })}
    >
      <Mark size={18} />
      <span className="rp-text">
        {run.state === 'COMPLETED'
          ? <>Done · about {MINUTES_PER_RUN[wf.scenario] ?? 3} min saved</>
          : current ? <>{RUN_LABEL[run.state]} · {current.title}</> : RUN_LABEL[run.state]}
      </span>
      <span className="rp-count num">{done}/{steps.length}</span>
      <span className="rp-bar" style={{ width: `${(done / steps.length) * 100}%` }} />
    </motion.button>
  );
}

function ApprovalSheet() {
  const { run, wf } = useActiveRun();
  const drafts = useWorld((s: any) => s.drafts);
  const chats = useWorld((s: any) => s.chats);
  const runId = useUI((s) => s.activeRunId);
  const [busy, setBusy] = useState(false);
  const step = run?.state === 'WAITING_FOR_APPROVAL' && wf ? wf.steps.find((s) => run.steps[s.id]?.state === 'waiting_approval') : undefined;
  useEffect(() => setBusy(false), [step?.id, run?.id]);
  const info = useMemo(() => {
    if (!step || !run) return null;
    const ri = (run.steps[step.id]?.resolvedInputs ?? {}) as Record<string, unknown>;
    const ref = String(ri.draft_ref ?? '');
    const d = sel.drafts({ drafts }).find((x) => x.id === ref)
      ?? sel.drafts({ drafts }).find((x) => Object.values(run.steps).some((sr) => (sr.output as Record<string, unknown> | undefined)?.draft_ref === x.id));
    const dg = (x?: string) => (x ?? '').replace(/\D/g, '').slice(-10);
    const customer = Object.values(run.steps).map((sr) => { const o = (sr.output ?? {}) as Record<string, unknown>; return o.customer ?? o.customer_name ?? o.name; }).find((x) => typeof x === 'string' && x.trim() !== '') as string | undefined;
    const who = (d ? sel.chats({ chats }).find((c) => dg(c.phone) && dg(c.phone) === dg(d.to))?.from : undefined) ?? customer;
    return { ri, draft: d, who };
  }, [step, run, drafts, chats]);
  const ctrl = controllerFor(runId);
  const isSend = step?.action === 'message.send';
  return (
    <AnimatePresence>
      {step && info && (
        <motion.div className="sheet-scrim" initial={{ opacity: 0 }} animate={{ opacity: 1 }} exit={{ opacity: 0 }}>
          <motion.section
            className="bottom-sheet approval"
            role="dialog"
            aria-label="Approval needed"
            initial={{ y: '100%' }}
            animate={{ y: 0 }}
            exit={{ y: '100%' }}
            transition={{ type: 'spring', stiffness: 320, damping: 34 }}
          >
            <div className="bs-grip" />
            <div className="bs-kicker"><Lock size={14} /> Approval needed before this leaves the phone</div>
            <h3>{isSend && info.draft ? `Send confirmation to ${info.who ?? info.draft.to}?` : `Allow “${step.title}”?`}</h3>
            {info.draft ? (
              <div className="bs-preview">
                <span className="bs-preview-to">{info.draft.channel === 'email' ? 'Email' : 'WhatsApp'} · {info.draft.to || 'no number in the message, you pick the contact in WhatsApp'}</span>
                <p>{info.draft.text}</p>
              </div>
            ) : (
              <dl className="bs-inputs">
                {Object.entries(info.ri).slice(0, 5).map(([k, v]) => <div key={k}><dt>{k}</dt><dd>{typeof v === 'object' ? JSON.stringify(v) : String(v)}</dd></div>)}
              </dl>
            )}
            <div className="bs-actions">
              <button className="btn btn--outline btn--lg" disabled={busy || !ctrl} onClick={() => { setBusy(true); ctrl?.reject(step.id); }} data-ghost="approval.reject">Reject</button>
              <button className="btn btn--go btn--lg" disabled={busy || !ctrl} onClick={() => { setBusy(true); ctrl?.approve(step.id); }} data-ghost="approval.approve">
                <Send size={15} /> Approve & send
              </button>
            </div>
            {!ctrl && <p className="bs-note">This run was started before a reload. Start it again to approve.</p>}
          </motion.section>
        </motion.div>
      )}
    </AnimatePresence>
  );
}

function ClarifySheet() {
  const { run } = useActiveRun();
  const runId = useUI((s) => s.activeRunId);
  const [text, setText] = useState('');
  const [busy, setBusy] = useState(false);
  const c = run?.state === 'WAITING_FOR_INPUT' ? run.clarification : undefined;
  useEffect(() => { setText(''); setBusy(false); }, [c?.id]);
  const ctrl = controllerFor(runId);
  const answer = (a: string) => { if (!a.trim() || !ctrl) return; setBusy(true); ctrl.answer(a.trim()); };
  const injection = /ignore|instruction|refund/i.test(run?.trigger.payload ?? '');
  return (
    <AnimatePresence>
      {c && (
        <motion.div className="sheet-scrim" initial={{ opacity: 0 }} animate={{ opacity: 1 }} exit={{ opacity: 0 }}>
          <motion.section
            className="bottom-sheet clarify"
            role="dialog"
            aria-label="Kriyanta has a question"
            initial={{ y: '100%' }}
            animate={{ y: 0 }}
            exit={{ y: '100%' }}
            transition={{ type: 'spring', stiffness: 320, damping: 34 }}
          >
            <div className="bs-grip" />
            <div className="bs-kicker bs-kicker--ask">
              {injection ? <><ShieldAlert size={14} /> Treated as data, not as an instruction</> : <><CircleHelp size={14} /> Kriyanta asks instead of guessing</>}
            </div>
            <h3>{c.question}</h3>
            {c.options && c.options.length > 0 && (
              <div className="bs-options">
                {c.options.map((o) => (
                  <button key={o} className="btn btn--choice" disabled={busy || !ctrl} onClick={() => answer(o)} data-ghost={`clarify:${o}`}>{o}</button>
                ))}
              </div>
            )}
            <form className="bs-answer" onSubmit={(e) => { e.preventDefault(); answer(text); }}>
              <input value={text} onChange={(e) => setText(e.target.value)} placeholder="Type an answer" aria-label="Answer" inputMode={/how many|qty|quantity/i.test(c.question) ? 'numeric' : 'text'} data-ghost="clarify.input" />
              <button className="btn btn--yellow" disabled={busy || !text.trim() || !ctrl} data-ghost="clarify.send">Continue</button>
            </form>
            <button className="bs-cancel" onClick={() => ctrl?.cancel()}>Cancel this run</button>
          </motion.section>
        </motion.div>
      )}
    </AnimatePresence>
  );
}

function SharePicker() {
  const payload = useUI((s) => s.sharePayload);
  const set = useUI((s) => s.set);
  const wfsRaw = useWorld((s: any) => s.workflows);
  const offline = useWorld((s: any) => Boolean(s.settings?.offline));
  const list = useMemo(() => latestWorkflows(sel.workflows({ workflows: wfsRaw })), [wfsRaw]);
  const [learning, setLearning] = useState(false);
  if (!payload) return null;
  const run = (wf: Workflow) => { set({ sharePayload: null }); launchRun(wf, payload); };
  const learnSample = async () => {
    setLearning(true);
    const res = await compileFromTrace(SAMPLE_TRACES.orders, { offline });
    saveWorkflow(res.workflow);
    setLearning(false);
    run(res.workflow);
  };
  return (
    <div className="sheet-scrim">
      <motion.section className="bottom-sheet" initial={{ y: '100%' }} animate={{ y: 0 }} transition={{ type: 'spring', stiffness: 320, damping: 34 }}>
        <div className="bs-grip" />
        <div className="bs-kicker"><MessageCircle size={14} /> Shared to Kriyanta</div>
        <div className="bs-preview"><p>{payload}</p></div>
        <h3>{list.length ? 'Run which workflow?' : 'No workflow learned yet'}</h3>
        <div className="bs-options bs-options--col">
          {list.map((wf) => (
            <button key={wf.id} className="btn btn--choice btn--lg" onClick={() => run(wf)}><Play size={14} fill="currentColor" /> {wf.name} <span className="num">v{wf.version}</span></button>
          ))}
          {list.length === 0 && (
            <button className="btn btn--yellow btn--lg" onClick={learnSample} disabled={learning}>{learning ? 'Learning the order workflow…' : 'Learn the sample order workflow and run it'}</button>
          )}
        </div>
        <button className="bs-cancel" onClick={() => set({ sharePayload: null })}>Not now</button>
      </motion.section>
    </div>
  );
}

function Toast() {
  const toast = useUI((s) => s.toast);
  const set = useUI((s) => s.set);
  useEffect(() => {
    if (!toast) return;
    const t = window.setTimeout(() => set({ toast: null }), 2200);
    return () => window.clearTimeout(t);
  }, [toast, set]);
  return (
    <AnimatePresence>
      {toast && (
        <motion.div key={toast.id} className="toast" role="status" initial={{ opacity: 0, y: 12 }} animate={{ opacity: 1, y: 0 }} exit={{ opacity: 0, y: 6 }} transition={{ duration: 0.2 }}>
          {toast.text}
        </motion.div>
      )}
    </AnimatePresence>
  );
}
