import { useMemo, useState } from 'react';
import { Check, Copy, KeyRound } from 'lucide-react';
import { useWorld, topoLevels } from '../lib/api';
import type { Run, Workflow } from '../lib/api';
import { useUI } from '../state';
import { sel, timeAgo } from '../lib/world';
import { RunStateChip, StepStateChip, stepTone } from './chips';

export function HistoryView() {
  const runsRaw = useWorld((s: any) => s.runs);
  const versions = useWorld((s: any) => s.workflowVersions) as Record<string, Workflow[]>;
  const workflows = useWorld((s: any) => s.workflows) as Record<string, Workflow>;
  const runs = useMemo(() => sel.runs({ runs: runsRaw }).sort((a, b) => b.startedAt - a.startedAt), [runsRaw]);
  const selected = useUI((s) => s.selectedHistoryRun);
  const set = useUI((s) => s.set);
  const run = runs.find((r) => r.id === selected) ?? runs[0];
  const wfOf = (r: Run) => (versions[r.workflowId] ?? []).find((v) => v.version === r.workflowVersion) ?? workflows[r.workflowId];

  if (runs.length === 0) {
    return (
      <div className="empty-view">
        <p className="view-hi dev">इतिहास</p>
        <h2>No runs yet</h2>
        <p>Every run is kept with its steps, timings and the idempotency key of each change it made, so you can see exactly what happened and that nothing was done twice.</p>
      </div>
    );
  }

  return (
    <div className="history">
      <header className="view-head">
        <div>
          <p className="view-hi dev">इतिहास</p>
          <h2>Run history</h2>
          <p className="view-sub"><span className="num">{runs.length}</span> runs · <span className="num">{runs.filter((r) => r.state === 'COMPLETED').length}</span> completed</p>
        </div>
      </header>
      <div className="history-grid">
        <ul className="hist-list">
          {runs.map((r) => {
            const wf = wfOf(r);
            return (
              <li key={r.id}>
                <button className={`hist-row${r.id === run?.id ? ' is-on' : ''}`} onClick={() => set({ selectedHistoryRun: r.id })}>
                  <span className="hist-top"><RunStateChip state={r.state} small /><span className="hist-time">{timeAgo(r.startedAt)}</span></span>
                  <span className="hist-text">{r.trigger.payload.replace(/^\[[^\]]+\]\s*/, '')}</span>
                  <span className="hist-wf">{wf?.name ?? r.workflowId} · v{r.workflowVersion}</span>
                </button>
              </li>
            );
          })}
        </ul>
        {run && <RunDetail run={run} wf={wfOf(run)} />}
      </div>
    </div>
  );
}

function RunDetail({ run, wf }: { run: Run; wf?: Workflow }) {
  const order = useMemo(() => (wf ? topoLevels(wf).flat() : Object.keys(run.steps)), [wf, run]);
  const t0 = run.startedAt;
  const end = Math.max(run.finishedAt ?? 0, ...Object.values(run.steps).map((s) => s.finishedAt ?? s.startedAt ?? 0), t0 + 1);
  const span = end - t0;
  const dur = ((end - t0) / 1000).toFixed(1);
  return (
    <section className="hist-detail">
      <div className="hd-head">
        <div>
          <h3>{wf?.name ?? 'Run'}</h3>
          <p className="hd-payload">{run.trigger.payload}</p>
        </div>
        <div className="hd-meta">
          <RunStateChip state={run.state} />
          <span className="num">{dur} s</span>
        </div>
      </div>
      <div className="timeline" role="table" aria-label="Step timeline">
        <div className="tl-axis" aria-hidden="true">
          {[0, 0.25, 0.5, 0.75, 1].map((f) => <span key={f} style={{ left: `${f * 100}%` }} className="num">{((span * f) / 1000).toFixed(1)}s</span>)}
        </div>
        {order.map((id) => {
          const sr = run.steps[id];
          const step = wf?.steps.find((s) => s.id === id);
          if (!sr) return null;
          const a = sr.startedAt ? (sr.startedAt - t0) / span : 0;
          const b = sr.finishedAt ? (sr.finishedAt - t0) / span : sr.startedAt ? Math.min(1, (Date.now() - t0) / span) : a;
          return (
            <div className="tl-row" role="row" key={id}>
              <div className="tl-name" role="cell">
                <strong>{step?.title ?? id}</strong>
                <StepStateChip state={sr.state} />
              </div>
              <div className="tl-track" role="cell">
                {sr.startedAt ? (
                  <span className={`tl-bar tone--${stepTone(sr.state)}`} style={{ left: `${a * 100}%`, width: `${Math.max(0.8, (b - a) * 100)}%` }} title={sr.finishedAt && sr.startedAt ? `${sr.finishedAt - sr.startedAt} ms` : ''} />
                ) : <span className="tl-none">not run</span>}
              </div>
              <div className="tl-key" role="cell">{sr.idempotencyKey ? <KeyChip k={sr.idempotencyKey} /> : sr.attempts > 1 ? <span className="tl-att">{sr.attempts} tries</span> : null}</div>
            </div>
          );
        })}
      </div>
      <p className="hd-foot"><KeyRound size={13} /> Keys are SHA-256 of workflow, version, step and its exact inputs. The same order run twice gets the same key, so the second write is skipped.</p>
    </section>
  );
}

function KeyChip({ k }: { k: string }) {
  const [copied, setCopied] = useState(false);
  return (
    <button className="key-chip" onClick={() => { navigator.clipboard?.writeText(k); setCopied(true); window.setTimeout(() => setCopied(false), 1200); }} title={k}>
      <KeyRound size={12} />
      <span className="mono">{k.slice(0, 10)}…</span>
      {copied ? <Check size={12} /> : <Copy size={12} />}
    </button>
  );
}
