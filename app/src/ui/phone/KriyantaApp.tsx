import { useMemo, useState } from 'react';
import { motion } from 'motion/react';
import {
  ArrowRight, ChevronRight, CircleCheck, Cpu, Database, Eye, LoaderCircle, Lock, Mic, Play, RotateCcw, ShieldCheck, Sparkles, Camera as CameraIcon, Hand,
} from 'lucide-react';
import { useTeach, useWorld, resetWorld, SAMPLE_INPUTS } from '../lib/api';
import type { ScenarioId, Workflow } from '../lib/api';
import { useUI, SCENARIOS } from '../state';
import type { KScreen } from '../state';
import { sel, latestWorkflows, MINUTES_PER_RUN, timeAgo } from '../lib/world';
import { Mark } from '../lib/meta';
import { launchRun, setOffline, startTeaching, scenarioFirstApp } from '../lib/actions';
import { playSample } from '../fx/ghost';
import { RunStateChip } from '../brain/chips';
import { VoiceTeach } from './VoiceTeach';
import { runSampleNow } from '../brain/RunView';

const TABS: { id: KScreen; label: string }[] = [
  { id: 'home', label: 'Home' },
  { id: 'teach', label: 'Teach' },
  { id: 'history', label: 'History' },
  { id: 'settings', label: 'Privacy' },
];

export function KriyantaApp() {
  const k = useUI((s) => s.kScreen);
  const set = useUI((s) => s.set);
  const tab = k === 'learning' || k === 'voice' ? 'teach' : k;
  return (
    <div className="kapp">
      <header className="k-head">
        <div className="k-brand">
          <Mark size={30} />
          <div>
            <div className="k-name">Kriyanta <span className="dev k-dev">क्रियान्त</span></div>
            <div className="k-shop">Sharma Fashion House</div>
          </div>
        </div>
      </header>
      <div className="k-tabs" role="tablist">
        {TABS.map((t) => (
          <button key={t.id} role="tab" aria-selected={tab === t.id} className={`k-tab${tab === t.id ? ' is-on' : ''}`} onClick={() => set({ kScreen: t.id })} data-ghost={`k.tab:${t.id}`}>
            {t.label}
          </button>
        ))}
      </div>
      <div className="k-body">
        {k === 'home' && <Home />}
        {k === 'teach' && <Teach />}
        {k === 'voice' && <VoiceTeach />}
        {k === 'learning' && <Learning />}
        {k === 'history' && <KHistory />}
        {k === 'settings' && <Settings />}
      </div>
    </div>
  );
}

function useWorkflowsAndRuns() {
  const wfsRaw = useWorld((s: any) => s.workflows);
  const runsRaw = useWorld((s: any) => s.runs);
  const workflows = useMemo(() => latestWorkflows(sel.workflows({ workflows: wfsRaw })), [wfsRaw]);
  const runs = useMemo(() => sel.runs({ runs: runsRaw }).sort((a, b) => b.startedAt - a.startedAt), [runsRaw]);
  return { workflows, runs };
}

function Home() {
  const { workflows, runs } = useWorkflowsAndRuns();
  const set = useUI((s) => s.set);
  const byId = new Map(workflows.map((w) => [w.id, w]));
  const done = runs.filter((r) => r.state === 'COMPLETED' || r.state === 'PARTIALLY_COMPLETED');
  const minutes = done.reduce((m, r) => m + (MINUTES_PER_RUN[byId.get(r.workflowId)?.scenario ?? 'orders'] ?? 3), 0);

  return (
    <div className="k-scroll">
      <section className="k-saved" aria-label="Time saved">
        <div>
          <div className="k-saved-num num">{minutes}<span> min</span></div>
          <div className="k-saved-cap">saved so far (est. {MINUTES_PER_RUN.orders} min per order)</div>
        </div>
        <div className="k-saved-runs">
          <span className="num">{done.length}</span> {done.length === 1 ? 'run' : 'runs'}<br />
          <span className="num">{workflows.length}</span> learned
        </div>
      </section>

      <button className="k-cta" onClick={() => set({ kScreen: 'teach' })} data-ghost="k.teach">
        <span className="k-cta-icon"><Hand size={20} strokeWidth={2.2} /></span>
        <span>
          <strong>Teach a new task</strong>
          <small>Do it once. Kriyanta learns the steps.</small>
        </span>
        <ArrowRight size={18} />
      </button>

      <h3 className="k-h">Learned workflows</h3>
      {workflows.length === 0 ? (
        <p className="k-empty">Nothing learned yet. Teach a task once, or watch the sample demonstration, and it appears here ready to run.</p>
      ) : (
        <ul className="k-wfs">
          {workflows.map((wf) => <WorkflowCard key={wf.id} wf={wf} runs={runs.filter((r) => r.workflowId === wf.id).length} />)}
        </ul>
      )}

      <h3 className="k-h">Recent runs</h3>
      {runs.length === 0 ? (
        <p className="k-empty">Runs show up here with their status.</p>
      ) : (
        <ul className="k-runs">
          {runs.slice(0, 5).map((r) => (
            <li key={r.id}>
              <button className="k-run" onClick={() => set({ brainTab: 'history', selectedHistoryRun: r.id, mobileView: 'brain' })}>
                <span className="k-run-text">{r.trigger.payload.replace(/^\[[^\]]+\]\s*/, '')}</span>
                <span className="k-run-meta"><RunStateChip state={r.state} small /> <span>{timeAgo(r.startedAt)}</span></span>
              </button>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}

function WorkflowCard({ wf, runs }: { wf: Workflow; runs: number }) {
  const set = useUI((s) => s.set);
  const approvals = wf.steps.filter((s) => s.requires_approval).length;
  const sample = SAMPLE_INPUTS[wf.scenario]?.[0];
  return (
    <li className="k-wf">
      <div className="k-wf-top">
        <span className="k-wf-hi dev">{SCENARIOS[wf.scenario]?.hi}</span>
        <span className="k-ver num">v{wf.version}</span>
      </div>
      <div className="k-wf-name">{wf.name}</div>
      <div className="k-wf-meta">
        <span>{wf.steps.length} steps</span>
        <span><Lock size={11} strokeWidth={2.6} /> {approvals} approval{approvals === 1 ? '' : 's'}</span>
        <span>{runs} run{runs === 1 ? '' : 's'}</span>
      </div>
      <div className="k-wf-actions">
        <button className="btn btn--ghost-dark" onClick={() => set({ activeWorkflowId: wf.id, brainTab: 'route', mobileView: 'brain' })}>Route</button>
        <button
          className="btn btn--yellow"
          onClick={() => { if (sample) launchRun(wf, sample.payload); set({ mobileView: 'phone' }); }}
          disabled={!sample}
        >
          <Play size={14} fill="currentColor" /> Test run
        </button>
      </div>
    </li>
  );
}

function Teach() {
  const recording = useTeach((s: any) => s.recording) as boolean;
  const scenario = useTeach((s: any) => s.scenario) as ScenarioId | undefined;
  const ghost = useUI((s) => s.ghost);
  const go = useUI((s) => s.go);
  const [pick, setPick] = useState<ScenarioId>('orders');

  if (recording && scenario) {
    const sc = SCENARIOS[scenario];
    return (
      <div className="k-scroll">
        <div className="k-recording">
          <div className="k-rec-title"><span className="rec-dot" /> Recording: {sc.title}</div>
          <p>Do the task the way you always do. Open the apps below, tap the values you use, and say out loud what you are doing.</p>
          <ol className="k-howto">
            <li><span className="num">1</span> Open the message and tap the customer, quantity and item.</li>
            <li><span className="num">2</span> Look up the price, fill the sheet, make the bill.</li>
            <li><span className="num">3</span> Write the reply, then tap <strong>Done</strong>.</li>
          </ol>
          {!ghost && (
            <div className="k-rec-actions">
              <button className="btn btn--yellow btn--lg" onClick={() => go(scenarioFirstApp(scenario))}>
                Start in {scenarioFirstApp(scenario) === 'camera' ? 'Camera' : 'Chats'} <ArrowRight size={16} />
              </button>
            </div>
          )}
          {ghost && <p className="k-rec-note"><Eye size={14} /> Sample demonstration is playing. Watch the finger.</p>}
        </div>
      </div>
    );
  }

  return (
    <div className="k-scroll">
      <button className="k-voice-card" onClick={() => go('kriyanta', { kScreen: 'voice' })} data-testid="voice-open">
        <span className="k-voice-mic"><Mic size={22} strokeWidth={2.4} /></span>
        <span className="k-voice-text">
          <span className="dev">बस बोलो</span>
          <strong>Just tell me</strong>
          <small>Say the task in one sentence, Hindi or English. No demonstration needed.</small>
        </span>
        <ChevronRight size={18} />
      </button>
      <h3 className="k-h">Or show it once</h3>
      <div className="k-scenarios" role="radiogroup">
        {(Object.keys(SCENARIOS) as ScenarioId[]).map((id) => {
          const s = SCENARIOS[id];
          return (
            <button key={id} role="radio" aria-checked={pick === id} className={`k-scen${pick === id ? ' is-on' : ''}`} onClick={() => setPick(id)} data-ghost={`k.scenario:${id}`}>
              <span className="k-scen-icon">{id === 'expenses' ? <CameraIcon size={18} /> : id === 'events' ? <Sparkles size={18} /> : <Hand size={18} />}</span>
              <span className="k-scen-text">
                <span className="dev k-scen-hi">{s.hi}</span>
                <strong>{s.title}</strong>
                <small>{s.blurb}</small>
              </span>
              <span className="k-radio" aria-hidden="true" />
            </button>
          );
        })}
      </div>
      <div className="k-teach-actions">
        <button className="btn btn--yellow btn--lg btn--block" onClick={() => playSample(pick)} data-ghost="k.sample">
          <Play size={16} fill="currentColor" /> Watch sample demonstration
        </button>
        <button className="btn btn--outline btn--lg btn--block" onClick={() => { startTeaching(pick); }}>
          <Mic size={16} /> Teach it myself
        </button>
      </div>
      <p className="k-fine"><ShieldCheck size={13} /> Recording covers only this session and these apps. Nothing is shared until you approve it.</p>
    </div>
  );
}

function Learning() {
  const a = useUI((s) => s.analysis);
  const set = useUI((s) => s.set);
  const vars = a.workflow?.variables.length ?? 0;
  const steps = a.workflow?.steps.length ?? 0;
  const open = a.clarifications.filter((c) => !c.answer).length;
  return (
    <div className="k-scroll k-learning">
      {a.status === 'compiling' && (
        <div className="k-learn-card">
          <LoaderCircle className="spin" size={28} />
          <h3>{a.taughtBy === 'voice' ? 'Understanding what you said…' : 'Understanding what you did…'}</h3>
          <p>{a.taughtBy === 'voice' ? `“${a.narration}”` : `Reading ${a.trace?.events.length ?? 0} steps and your narration.`}</p>
        </div>
      )}
      {a.status === 'done' && (
        <motion.div className="k-learn-card" initial={{ opacity: 0, y: 10 }} animate={{ opacity: 1, y: 0 }}>
          <CircleCheck size={30} className="k-ok" />
          {a.taughtBy === 'voice' && <span className="voice-badge"><Mic size={12} strokeWidth={2.6} /> Taught by voice</span>}
          <h3>Learned {steps} steps, {vars} values</h3>
          <p>{open > 0 ? `${open} question${open > 1 ? 's' : ''} before it is ready.` : 'Ready to review.'}</p>
          <button className="btn btn--yellow btn--lg btn--block" onClick={() => set({ brainTab: open > 0 ? 'analysis' : 'route', mobileView: 'brain' })}>
            Review what it learned <ChevronRight size={16} />
          </button>
          {a.taughtBy === 'voice' && a.workflow?.scenario === 'orders' && open === 0 && (
            <button className="btn btn--outline btn--lg btn--block" onClick={() => a.workflow && runSampleNow(a.workflow)} data-testid="voice-run-priya-phone">
              <Play size={15} fill="currentColor" /> Run Priya's order now
            </button>
          )}
        </motion.div>
      )}
      {a.status === 'error' && (
        <div className="k-learn-card">
          <h3>Could not compile that {a.taughtBy === 'voice' ? 'sentence' : 'demonstration'}</h3>
          <p>{a.error}</p>
          <button className="btn btn--outline" onClick={() => set({ kScreen: a.taughtBy === 'voice' ? 'voice' : 'teach' })}>Try again</button>
        </div>
      )}
      {a.status === 'idle' && (
        <div className="k-learn-card"><p>No demonstration yet.</p></div>
      )}
    </div>
  );
}

function KHistory() {
  const { runs } = useWorkflowsAndRuns();
  const set = useUI((s) => s.set);
  if (runs.length === 0) return <div className="k-scroll"><p className="k-empty">No runs yet. Every run is kept here with each step and its idempotency key.</p></div>;
  return (
    <div className="k-scroll">
      <ul className="k-runs">
        {runs.map((r) => (
          <li key={r.id}>
            <button className="k-run" onClick={() => set({ brainTab: 'history', selectedHistoryRun: r.id, mobileView: 'brain' })}>
              <span className="k-run-text">{r.trigger.payload.replace(/^\[[^\]]+\]\s*/, '')}</span>
              <span className="k-run-meta"><RunStateChip state={r.state} small /> <span>{timeAgo(r.startedAt)}</span></span>
            </button>
          </li>
        ))}
      </ul>
    </div>
  );
}

function Settings() {
  const offline = useWorld((s: any) => Boolean(s.settings?.offline));
  const [confirm, setConfirm] = useState(false);
  const set = useUI((s) => s.set);
  return (
    <div className="k-scroll">
      <div className="k-set">
        <div className="k-set-row">
          <span className="k-set-icon"><Cpu size={18} /></span>
          <span className="k-set-text">
            <strong>Offline compiler only</strong>
            <small>Learn and run without the cloud model. Uses the on-phone rules compiler.</small>
          </span>
          <button role="switch" aria-checked={offline} className={`switch${offline ? ' is-on' : ''}`} onClick={() => setOffline(!offline)} aria-label="Offline compiler only">
            <span />
          </button>
        </div>
        <div className="k-set-row">
          <span className="k-set-icon"><Database size={18} /></span>
          <span className="k-set-text">
            <strong>What is stored</strong>
            <small>Workflows, run history and this demo shop's data, on this phone only (browser storage). Demonstrations keep the steps you took, not screen recordings.</small>
          </span>
        </div>
        <div className="k-set-row">
          <span className="k-set-icon"><ShieldCheck size={18} /></span>
          <span className="k-set-text">
            <strong>Permissions</strong>
            <small>Microphone for narration, only while recording. Camera for receipts, only when you open it. Messages reach Kriyanta only when you share them.</small>
          </span>
        </div>
        <div className="k-set-row">
          <span className="k-set-icon"><Lock size={18} /></span>
          <span className="k-set-text">
            <strong>Approvals</strong>
            <small>Anything that leaves the phone (sending a message) always waits for your tap.</small>
          </span>
        </div>
      </div>
      {!confirm ? (
        <button className="btn btn--outline btn--block" onClick={() => setConfirm(true)}><RotateCcw size={15} /> Reset demo shop</button>
      ) : (
        <div className="k-confirm">
          <p>Clear learned workflows, runs, invoices and sheet rows?</p>
          <div>
            <button className="btn btn--outline" onClick={() => setConfirm(false)}>Keep</button>
            <button className="btn btn--danger" onClick={() => { resetWorld(); set({ analysis: { status: 'idle', clarifications: [], reasoning: [] }, activeRunId: null, activeWorkflowId: null, highlight: null, brainTab: 'trace', selectedHistoryRun: null }); setConfirm(false); }}>Reset</button>
          </div>
        </div>
      )}
    </div>
  );
}
