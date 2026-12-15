import { useMemo, useState } from 'react';
import { ArrowRight, Braces, CircleCheck, CircleX, Lock, Route as RouteIcon, ShieldCheck, TriangleAlert } from 'lucide-react';
import { useWorld, validateWorkflow, ACTIONS } from '../lib/api';
import type { ValidationIssue, Workflow } from '../lib/api';
import { useUI } from '../state';
import { saveWorkflow } from '../lib/actions';
import { RouteGraph } from './RouteGraph';
import { SourceBadge } from './AnalysisView';

/** The workflow the Route and Run views show: an unsaved compile first, else the active saved one. */
export function useCurrentWorkflow(): { wf?: Workflow; saved: boolean; versions: Workflow[] } {
  const a = useUI((s) => s.analysis);
  const activeId = useUI((s) => s.activeWorkflowId);
  const workflows = useWorld((s: any) => s.workflows) as Record<string, Workflow>;
  const versionsAll = useWorld((s: any) => s.workflowVersions) as Record<string, Workflow[]>;
  return useMemo(() => {
    const pending = a.workflow && !a.saved ? a.workflow : undefined;
    const wf = pending ?? (activeId ? workflows[activeId] : undefined) ?? Object.values(workflows).sort((x, y) => y.createdAt - x.createdAt)[0];
    const savedV = wf ? workflows[wf.id] : undefined;
    const saved = Boolean(wf && savedV && savedV.version === wf.version && !pending);
    return { wf, saved, versions: wf ? versionsAll[wf.id] ?? [] : [] };
  }, [a.workflow, a.saved, activeId, workflows, versionsAll]);
}

const CHECKS: { code: ValidationIssue['code'][]; label: string }[] = [
  { code: ['UNKNOWN_ACTION'], label: 'Every step is an allowed action' },
  { code: ['BAD_REFERENCE'], label: 'Every {{value}} points to a real step' },
  { code: ['CYCLE'], label: 'No loops: the route always ends' },
  { code: ['MISSING_INPUT', 'DUPLICATE_STEP_ID'], label: 'Every step has what it needs' },
  { code: ['TYPE_MISMATCH'], label: 'Numbers stay numbers, text stays text' },
  { code: ['APPROVAL_REQUIRED'], label: 'Anything sent out waits for you' },
];

export function RouteView() {
  const { wf, saved, versions } = useCurrentWorkflow();
  const a = useUI((s) => s.analysis);
  const set = useUI((s) => s.set);
  const [json, setJson] = useState(false);
  const issues = useMemo(() => (wf ? validateWorkflow(wf) : []), [wf]);

  if (!wf) {
    return (
      <div className="empty-view">
        <p className="view-hi dev">मार्ग</p>
        <h2>No workflow yet</h2>
        <p>Once Kriyanta has learned a task, its steps appear here as a route you can check before it ever runs.</p>
        <button className="btn btn--yellow" onClick={() => set({ brainTab: 'trace' })}>Teach a task <ArrowRight size={15} /></button>
      </div>
    );
  }

  const errors = issues.filter((i) => i.severity === 'error');
  const approvals = wf.steps.filter((s) => s.requires_approval);
  const sideEffects = wf.steps.filter((s) => ACTIONS[s.action]?.sideEffect);

  return (
    <div className="routeview">
      <header className="view-head">
        <div>
          <p className="view-hi dev">मार्ग</p>
          <h2>{wf.name} <span className="ver num" title={versions.length > 1 ? `Versions: ${versions.map((v) => 'v' + v.version).join(', ')}` : undefined}>v{wf.version}</span></h2>
          <p className="view-sub">Starts when: {wf.trigger.description} · <span className="num">{wf.steps.length}</span> steps · <span className="num">{approvals.length}</span> need approval</p>
        </div>
        <div className="view-actions">
          {a.workflow?.id === wf.id && <SourceBadge source={a.source} />}
          <button className={`btn btn--line${json ? ' is-on' : ''}`} onClick={() => setJson((v) => !v)} aria-pressed={json}>
            {json ? <><RouteIcon size={15} /> Route</> : <><Braces size={15} /> JSON</>}
          </button>
          {saved ? (
            <button className="btn btn--yellow" onClick={() => set({ brainTab: 'run', activeWorkflowId: wf.id })}>Try it on a new order <ArrowRight size={16} /></button>
          ) : (
            <button className="btn btn--yellow" disabled={errors.length > 0} onClick={() => { saveWorkflow(wf); }} data-testid="save-workflow">
              <ShieldCheck size={16} /> Save and turn on
            </button>
          )}
        </div>
      </header>

      <div className="route-grid">
        <div className="route-canvas">
          {json ? <JsonView wf={wf} /> : <RouteGraph wf={wf} mode="route" />}
          <div className="route-legend">
            <span><i className="lg-plate" /> step</span>
            <span><Lock size={12} /> waits for your approval</span>
            <span><i className="lg-writes">writes</i> changes your records (never twice)</span>
          </div>
        </div>
        <aside className="checks" aria-label="Checks">
          <h3 className="sec-h">Checked before it can run</h3>
          <ul>
            {CHECKS.map((c) => {
              const bad = issues.filter((i) => c.code.includes(i.code));
              const err = bad.some((i) => i.severity === 'error');
              return (
                <li key={c.label} className={err ? 'is-bad' : bad.length ? 'is-warn' : 'is-ok'}>
                  {err ? <CircleX size={17} /> : bad.length ? <TriangleAlert size={17} /> : <CircleCheck size={17} />}
                  <span>
                    {c.label}
                    {bad.map((i, k) => <small key={k}>{i.stepId ? `${i.stepId}: ` : ''}{i.message}</small>)}
                  </span>
                </li>
              );
            })}
          </ul>
          <div className="checks-foot">
            <div><strong className="num">{sideEffects.length}</strong> steps change records, each with an idempotency key so a repeat run cannot write twice.</div>
            {Object.keys(wf.constants ?? {}).length > 0 && (
              <div className="consts">
                <span>Fixed values</span>
                {Object.entries(wf.constants).map(([k, v]) => <code key={k}>{k} = {String(v)}</code>)}
              </div>
            )}
          </div>
        </aside>
      </div>
    </div>
  );
}

function JsonView({ wf }: { wf: Workflow }) {
  const text = useMemo(() => JSON.stringify({ ...wf, variables: undefined }, null, 2), [wf]);
  const html = useMemo(() => text
    .replace(/&/g, '&amp;').replace(/</g, '&lt;')
    .replace(/("(?:[^"\\]|\\.)*")(\s*:)?/g, (_m, str: string, colon?: string) => {
      const cls = colon ? 'j-key' : /\{\{/.test(str) ? 'j-ref' : 'j-str';
      return `<span class="${cls}">${str.replace(/(\{\{[^}]+\}\})/g, '<b>$1</b>')}</span>${colon ?? ''}`;
    })
    .replace(/\b(true|false|null)\b/g, '<span class="j-lit">$1</span>')
    .replace(/(:\s*)(-?\d+(?:\.\d+)?)/g, '$1<span class="j-num">$2</span>'), [text]);
  return <pre className="json" dangerouslySetInnerHTML={{ __html: html }} />;
}
