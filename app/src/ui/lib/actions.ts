/* UI-side orchestration over the engine API: recording, compiling, running. */
import {
  useTeach, useWorld, compileFromTrace, compileFromNarration, applyClarification, startRun, SAMPLE_TRACES, getRunController, resumeRun,
} from './api';
import type { Clarification, DemoEvent, DemoTrace, RunController, ScenarioId, Workflow } from './api';
import { useUI, SCENARIOS } from '../state';
import { sel } from './world';

type NewEvent = Omit<DemoEvent, 'seq' | 'at'>;

// eslint-disable-next-line @typescript-eslint/no-explicit-any
const teach = () => useTeach.getState() as any;
// eslint-disable-next-line @typescript-eslint/no-explicit-any
const world = () => useWorld.getState() as any;

export const isRecording = () => Boolean(teach().recording);

/** Record a user interaction while teaching. Ghost replay records its own events. */
export function recordEvent(e: NewEvent, note?: string) {
  if (!isRecording() || useUI.getState().ghost) return;
  teach().record(e);
  if (note) useUI.getState().showToast(note);
}

/** Used by the ghost replay: records the sample event verbatim. */
export function recordRaw(e: NewEvent) {
  if (!isRecording()) return;
  teach().record(e);
}

export function addNarration(text: string) {
  if (!isRecording() || !text.trim()) return;
  teach().addNarration(text.trim());
}

export function startTeaching(scenario: ScenarioId) {
  const ui = useUI.getState();
  teach().start(scenario);
  ui.resetDraft();
  ui.set({
    scenario,
    teachStartedAt: Date.now(),
    brainTab: 'trace',
    kScreen: 'teach',
    analysis: { status: 'idle', clarifications: [], reasoning: [] },
    highlight: null,
    sheetName: sheetForScenario(scenario),
  });
}

export function cancelTeaching() {
  if (isRecording()) teach().discard();
  useUI.getState().resetDraft();
  useUI.getState().set({ teachStartedAt: null, ghost: false, caption: null, kScreen: 'home', app: 'kriyanta' });
}

export async function stopTeaching(fallbackScenario?: ScenarioId) {
  const ui = useUI.getState();
  let trace: DemoTrace | undefined = isRecording() ? teach().stop() : undefined;
  const scenario = trace?.scenario ?? fallbackScenario ?? ui.scenario;
  if (!trace || trace.events.length === 0) trace = SAMPLE_TRACES[scenario];
  ui.set({ teachStartedAt: null, ghost: false, caption: null, app: 'kriyanta', kScreen: 'learning' });
  await compile(trace);
}

export async function compile(trace: DemoTrace) {
  const ui = useUI.getState();
  ui.set({
    brainTab: 'analysis',
    analysis: { status: 'compiling', trace, clarifications: [], reasoning: [] },
  });
  try {
    const res = await compileFromTrace(trace, { offline: sel.offline(world()) });
    useUI.getState().set({
      analysis: {
        status: 'done',
        trace,
        workflow: res.workflow,
        clarifications: res.clarifications ?? [],
        source: res.source,
        reasoning: res.reasoning ?? [],
        taughtBy: 'demonstration',
      },
    });
  } catch (err) {
    useUI.getState().set({
      analysis: { status: 'error', trace, clarifications: [], reasoning: [], error: String(err) },
    });
  }
}

/** Teach by voice only: the sentence goes through the same propose → verify pipeline. */
export async function compileVoice(text: string) {
  const ui = useUI.getState();
  const narration = text.trim();
  if (!narration) return;
  ui.set({
    brainTab: 'analysis',
    kScreen: 'learning',
    app: 'kriyanta',
    voiceFocus: null,
    analysis: { status: 'compiling', clarifications: [], reasoning: [], taughtBy: 'voice', narration },
  });
  try {
    const res = await compileFromNarration(narration, { offline: sel.offline(world()) });
    useUI.getState().set({
      scenario: res.workflow.scenario,
      analysis: {
        status: 'done',
        workflow: res.workflow,
        clarifications: res.clarifications ?? [],
        source: res.source,
        reasoning: res.reasoning ?? [],
        taughtBy: 'voice',
        narration,
      },
    });
  } catch (err) {
    useUI.getState().set({
      analysis: { status: 'error', clarifications: [], reasoning: [], error: err instanceof Error ? err.message : String(err), taughtBy: 'voice', narration },
    });
  }
}

export function answerCompileClarification(c: Clarification, answer: string) {
  const ui = useUI.getState();
  const a = ui.analysis;
  if (!a.workflow) return;
  const answered = { ...c, answer };
  const wf = applyClarification(a.workflow, answered);
  ui.set({
    analysis: {
      ...a,
      workflow: wf,
      clarifications: a.clarifications.map((x) => (x.id === c.id ? answered : x)),
    },
  });
}

/** Persist the compiled workflow into the world so it can run. */
export function saveWorkflow(wf: Workflow) {
  const w = world();
  for (const k of ['saveWorkflow', 'addWorkflow', 'upsertWorkflow', 'putWorkflow']) {
    if (typeof w[k] === 'function') { w[k](wf); return finishSave(wf); }
  }
  useWorld.setState((s: any) => {
    const cur = s.workflows;
    if (Array.isArray(cur)) return { workflows: [...cur.filter((x: Workflow) => !(x.id === wf.id && x.version === wf.version)), wf] };
    return { workflows: { ...(cur ?? {}), [wf.id]: wf } };
  });
  finishSave(wf);
}

function finishSave(wf: Workflow) {
  const ui = useUI.getState();
  ui.set({ activeWorkflowId: wf.id, analysis: { ...ui.analysis, saved: true }, kScreen: 'home' });
}

const controllers = new Map<string, RunController>();
export const controllerFor = (runId: string | null | undefined): RunController | undefined =>
  runId ? controllers.get(runId) ?? getRunController(runId) ?? resumeRun(runId) : undefined;

export function launchRun(wf: Workflow, payload: string) {
  const ui = useUI.getState();
  const ctrl = startRun(wf, payload, { offline: sel.offline(world()) });
  controllers.set(ctrl.runId, ctrl);
  ui.set({ activeRunId: ctrl.runId, activeWorkflowId: wf.id, brainTab: 'run', incoming: null, highlight: null });
  return ctrl;
}

export function setOffline(offline: boolean) {
  const w = world();
  for (const k of ['setOffline', 'setSettings', 'updateSettings']) {
    if (typeof w[k] === 'function') {
      if (k === 'setOffline') w[k](offline); else w[k]({ offline });
      return;
    }
  }
  useWorld.setState((s: any) => ({ settings: { ...(s.settings ?? {}), offline } }));
}

export function sheetForScenario(s: ScenarioId): string {
  return s === 'orders' ? 'Orders' : s === 'expenses' ? 'Expenses' : 'Participants';
}

export function scenarioFirstApp(s: ScenarioId) {
  return SCENARIOS[s].firstApp;
}
