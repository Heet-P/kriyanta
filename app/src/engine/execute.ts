import { parseSharedMessage } from '../data/messages';
import { patchRun, putLedger, putRun, useWorld } from '../store/world';
import { CONNECTORS } from './connectors';
import type { ConnectorContext, ConnectorResult } from './connectors';
import { coerce } from './fields';
import { idempotencyKey } from './hash';
import { ACTIONS } from './registry';
import { dependencies, descendants, topoLevels } from './schedule';
import { type Ref, getPath, resolveValue, singleRef } from './template';
import { hasErrors, validateWorkflow } from './validate';
import type { Clarification, Run, RunState, Step, StepRun, StepState, Workflow } from './types';

/**
 * Deterministic DAG executor.
 *
 *   validate → Kahn levels → run each level concurrently → per step:
 *   resolve {{refs}} → idempotency check (side effects) → approval gate →
 *   connector with retry + exponential backoff → checkpoint into the store.
 *
 * Every state change is written to `useWorld.runs[runId]`, so the UI only
 * subscribes, and an interrupted run can be resumed from its checkpoint.
 */

export interface RunOptions {
  /** Use only on-device AI (no /api/ai). Defaults to the store's settings.offline. */
  offline?: boolean;
  /** Artificial per-step latency [min, max] ms so the run animates. Default [250, 600]. */
  latencyMs?: [number, number];
}

export interface RunController {
  runId: string;
  approve(stepId: string): void;
  /** Step is skipped (and everything after it); the run ends PARTIALLY_COMPLETED. */
  reject(stepId: string): void;
  /** Answers the open clarification and resumes from WAITING_FOR_INPUT. */
  answer(clarificationAnswer: string): void;
  cancel(): void;
  /** Resolves with the final run (COMPLETED, PARTIALLY_COMPLETED, FAILED or CANCELLED). */
  done: Promise<Run>;
}

const DEFAULT_RETRY = { max: 2, backoff_ms: 400 };
const FINISHED: StepState[] = ['succeeded', 'deduplicated', 'skipped', 'failed'];
const OK: StepState[] = ['succeeded', 'deduplicated'];

const controllers = new Map<string, RunController>();

/** Live controller of a run started in this page session (e.g. to approve from another screen). */
export function getRunController(runId: string): RunController | undefined {
  return controllers.get(runId);
}

export function startRun(wf: Workflow, payload: string, opts: RunOptions = {}): RunController {
  const runId = `run-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 6)}`;
  const steps: Record<string, StepRun> = {};
  for (const s of wf.steps) steps[s.id] = { stepId: s.id, state: 'pending', attempts: 0 };
  putRun({
    id: runId,
    workflowId: wf.id,
    workflowVersion: wf.version,
    state: 'CREATED',
    trigger: { type: wf.trigger.type, payload },
    steps,
    log: [{ at: Date.now(), level: 'info', message: `Run created for "${wf.name}" v${wf.version}` }],
    startedAt: Date.now(),
  });
  return new Executor(wf, runId, opts).controller;
}

/**
 * Continue a run from its checkpoint (e.g. after a page reload). Finished steps
 * are kept; interrupted ones run again, and idempotency keys stop any side
 * effect from happening twice.
 */
export function resumeRun(runId: string, opts: RunOptions = {}): RunController | undefined {
  const live = controllers.get(runId);
  if (live) return live;
  const world = useWorld.getState();
  const run = world.runs[runId];
  if (!run || isTerminal(run.state)) return undefined;
  const wf = (world.workflowVersions[run.workflowId] ?? []).find((v) => v.version === run.workflowVersion)
    ?? (world.workflows[run.workflowId]?.version === run.workflowVersion ? world.workflows[run.workflowId] : undefined);
  if (!wf) return undefined;
  patchRun(runId, (r) => ({
    ...r,
    clarification: undefined,
    steps: Object.fromEntries(Object.entries(r.steps).map(([id, s]) =>
      [id, FINISHED.includes(s.state) ? s : { ...s, state: 'pending' as StepState }])),
    log: [...r.log, { at: Date.now(), level: 'info', message: 'Resumed from checkpoint' }],
  }));
  return new Executor(wf, runId, opts, true).controller;
}

export function isTerminal(state: RunState): boolean {
  return state === 'COMPLETED' || state === 'FAILED' || state === 'CANCELLED' || state === 'PARTIALLY_COMPLETED';
}

// ─────────────────────────────────────────────────────────────────────────────

interface PendingInput {
  stepId: string;
  resolve(answer: string | null): void;
}

class Executor {
  readonly controller: RunController;
  private readonly offline: boolean;
  private readonly latency: [number, number];
  private readonly approvals = new Map<string, (ok: boolean | null) => void>();
  private pendingInput: PendingInput | null = null;
  private readonly retrying = new Set<string>();
  private readonly halted = new Set<string>();
  private readonly overrides = new Map<string, unknown>(); // "stepId:input.path" → answered value
  private cancelled = false;
  private readonly wf: Workflow;
  private readonly runId: string;
  private readonly resumed: boolean;

  constructor(wf: Workflow, runId: string, opts: RunOptions, resumed = false) {
    this.wf = wf;
    this.runId = runId;
    this.resumed = resumed;
    this.offline = opts.offline ?? useWorld.getState().settings.offline;
    this.latency = opts.latencyMs ?? [250, 600];
    const done = this.execute().finally(() => controllers.delete(runId));
    this.controller = {
      runId,
      approve: (stepId) => this.decide(stepId, true),
      reject: (stepId) => this.decide(stepId, false),
      answer: (text) => this.answer(text),
      cancel: () => this.cancel(),
      done,
    };
    controllers.set(runId, this.controller);
  }

  // ── public commands ──

  private decide(stepId: string, ok: boolean) {
    const resolve = this.approvals.get(stepId);
    if (!resolve) return;
    this.approvals.delete(stepId);
    this.log(ok ? 'Approved by you' : 'Rejected by you', ok ? 'info' : 'warn', stepId);
    resolve(ok);
  }

  private answer(text: string) {
    const pending = this.pendingInput;
    if (!pending) return;
    this.pendingInput = null;
    pending.resolve(text);
  }

  private cancel() {
    if (this.cancelled) return;
    this.cancelled = true;
    this.log('Run cancelled', 'warn');
    for (const resolve of this.approvals.values()) resolve(null);
    this.approvals.clear();
    this.pendingInput?.resolve(null);
    this.pendingInput = null;
  }

  // ── run loop ──

  private async execute(): Promise<Run> {
    try {
      if (!this.resumed) {
        const issues = validateWorkflow(this.wf);
        if (hasErrors(issues)) {
          for (const i of issues.filter((x) => x.severity === 'error')) this.log(`${i.code}: ${i.message}`, 'error', i.stepId);
          return this.finish('FAILED');
        }
        this.setState('VALIDATED');
        this.log(`Validated: ${this.wf.steps.length} steps, allowlisted actions, no cycles`);
      }
      this.setState('RUNNING');
      for (const level of topoLevels(this.wf)) {
        if (this.cancelled) break;
        await Promise.all(level.map((id) => this.runStep(id)));
      }
      return this.finish();
    } catch (e) {
      this.log(`Engine error: ${message(e)}`, 'error');
      return this.finish('FAILED');
    }
  }

  private finish(forced?: RunState): Run {
    const run = this.run();
    let state: RunState = forced ?? 'COMPLETED';
    if (!forced) {
      const states = Object.values(run.steps).map((s) => s.state);
      if (this.cancelled) state = 'CANCELLED';
      else if (states.includes('failed')) state = 'FAILED';
      else if (states.includes('skipped')) state = 'PARTIALLY_COMPLETED';
    }
    patchRun(this.runId, (r) => ({
      ...r,
      state,
      clarification: undefined,
      finishedAt: Date.now(),
      steps: this.cancelled
        ? Object.fromEntries(Object.entries(r.steps).map(([id, s]) => [id, FINISHED.includes(s.state) ? s : { ...s, state: 'skipped' as StepState }]))
        : r.steps,
    }));
    this.log(`Run ${state.toLowerCase().replace('_', ' ')}`, state === 'FAILED' ? 'error' : 'info');
    return this.run();
  }

  private async runStep(id: string): Promise<void> {
    const step = this.wf.steps.find((s) => s.id === id)!;
    if (FINISHED.includes(this.run().steps[id].state)) return; // resumed run: already done

    const blocked = [...(dependencies(this.wf).get(id) ?? [])].find((d) => !OK.includes(this.run().steps[d].state));
    if (this.cancelled || this.halted.has(id) || blocked) {
      this.patchStep(id, { state: 'skipped', finishedAt: Date.now() });
      if (blocked && !this.halted.has(id)) this.log(`Skipped because "${blocked}" did not complete`, 'warn', id);
      return;
    }

    this.patchStep(id, { state: 'ready' });
    await this.sleep();
    for (;;) {
      if (this.cancelled) return;
      this.patchStep(id, { state: 'running', startedAt: this.run().steps[id].startedAt ?? Date.now(), error: undefined });
      const inputs = this.resolveInputs(step);
      this.patchStep(id, { resolvedInputs: inputs });

      // Idempotency: a side effect that already happened is not repeated (checked before asking for approval).
      const spec = ACTIONS[step.action];
      let key: string | undefined;
      if (spec.sideEffect) {
        key = await idempotencyKey(this.wf.id, this.wf.version, id, inputs);
        this.patchStep(id, { idempotencyKey: key });
        const prior = useWorld.getState().ledger[key];
        if (prior) {
          this.patchStep(id, { state: 'deduplicated', output: prior.output, finishedAt: Date.now() });
          this.log(`Already done in an earlier run (key ${key.slice(0, 10)}…): not repeated`, 'info', id);
          return;
        }
      }

      if (step.requires_approval) {
        const ok = await this.waitForApproval(id);
        if (ok === null) return; // cancelled
        if (!ok) {
          this.patchStep(id, { state: 'skipped', finishedAt: Date.now() });
          return;
        }
        this.patchStep(id, { state: 'running' });
      }

      let result: ConnectorResult;
      try {
        result = await this.callWithRetry(step, inputs);
      } catch (e) {
        this.patchStep(id, { state: 'failed', error: message(e), finishedAt: Date.now() });
        this.log(`Failed: ${message(e)}`, 'error', id);
        return;
      }

      if (result.kind === 'needs_input') {
        const answered = await this.askUser(step, result);
        if (!answered) return; // cancelled
        continue; // re-run the step with the answer in place
      }

      if (result.kind === 'halt') {
        descendants(this.wf, id).forEach((d) => this.halted.add(d));
        this.log(result.reason, 'warn', id);
      }
      this.patchStep(id, { state: 'succeeded', output: result.output, finishedAt: Date.now() });
      if (key) putLedger({ key, runId: this.runId, stepId: id, output: result.output, at: Date.now() });
      return;
    }
  }

  private async callWithRetry(step: Step, inputs: Record<string, unknown>): Promise<ConnectorResult> {
    const { max, backoff_ms } = { ...DEFAULT_RETRY, ...step.retry };
    const ctx: ConnectorContext = {
      runId: this.runId,
      workflow: this.wf,
      stepId: step.id,
      trigger: this.run().trigger.payload,
      offline: this.offline,
      log: (m, level = 'info') => this.log(m, level, step.id),
    };
    for (let attempt = 1; ; attempt++) {
      this.patchStep(step.id, { attempts: (this.run().steps[step.id].attempts ?? 0) + 1 });
      try {
        const result = await CONNECTORS[step.action](inputs, ctx);
        if (this.retrying.delete(step.id)) this.refreshState();
        return result;
      } catch (e) {
        const permanent = e instanceof Error && 'permanent' in e;
        if (permanent || attempt > max || this.cancelled) {
          if (this.retrying.delete(step.id)) this.refreshState();
          throw e;
        }
        const wait = backoff_ms * 2 ** (attempt - 1);
        this.retrying.add(step.id);
        this.patchStep(step.id, { state: 'retrying' });
        this.refreshState();
        this.log(`Attempt ${attempt} failed (${message(e)}). Retrying in ${wait} ms`, 'warn', step.id);
        await delay(wait);
        this.patchStep(step.id, { state: 'running' });
      }
    }
  }

  // ── pauses ──

  private waitForApproval(stepId: string): Promise<boolean | null> {
    this.patchStep(stepId, { state: 'waiting_approval' });
    this.log('Waiting for your approval', 'info', stepId);
    const decision = new Promise<boolean | null>((resolve) => this.approvals.set(stepId, resolve));
    this.refreshState();
    return decision.finally(() => this.refreshState());
  }

  /** Pause in WAITING_FOR_INPUT; when answered, write the value where the step reads it. */
  private async askUser(step: Step, need: Extract<ConnectorResult, { kind: 'needs_input' }>): Promise<boolean> {
    const raw = getPath(step.inputs, need.input.split('.'));
    const ref = singleRef(raw);
    const type = ref ? this.refType(ref) : 'string';
    let question = need.question;

    for (;;) {
      const clarification: Clarification = {
        id: `${this.runId}:${step.id}:${Date.now().toString(36)}`,
        question,
        options: need.options,
        field: ref?.raw ?? `${step.id}.${need.input}`,
      };
      this.patchStep(step.id, { state: 'waiting_input' });
      patchRun(this.runId, (r) => ({ ...r, clarification }));
      this.log(`Asked: ${question}`, 'info', step.id);
      const text = await new Promise<string | null>((resolve) => {
        this.pendingInput = { stepId: step.id, resolve };
        this.refreshState();
      });
      patchRun(this.runId, (r) => ({ ...r, clarification: undefined }));
      if (text === null) return false;

      const value = coerce(text, type);
      if (value === undefined) {
        this.log(`"${text}" is not a valid ${type}`, 'warn', step.id);
        question = `${need.question} (please answer with ${type === 'integer' ? 'a number' : `a valid ${type}`})`;
        continue;
      }
      this.log(`You answered: ${String(value)}`, 'info', step.id);
      if (ref && ref.root !== 'trigger' && ref.root !== 'const' && ref.path.length === 1) {
        this.patchOutput(ref.root, ref.path[0], value);
      } else {
        this.overrides.set(`${step.id}:${need.input}`, value);
      }
      this.refreshState();
      return true;
    }
  }

  /** The answer becomes the upstream output (checkpointed), so every later step sees it too. */
  private patchOutput(stepId: string, field: string, value: unknown) {
    patchRun(this.runId, (r) => {
      const prev = r.steps[stepId];
      const output = { ...(prev?.output ?? {}), [field]: value };
      if (Array.isArray(output.missing)) output.missing = (output.missing as string[]).filter((m) => m !== field);
      return { ...r, steps: { ...r.steps, [stepId]: { ...prev, output } } };
    });
  }

  private refType(ref: Ref): string {
    const target = this.wf.steps.find((s) => s.id === ref.root);
    if (target?.action === 'ai.extract') {
      const schema = target.inputs.schema as Record<string, unknown> | undefined;
      const t = schema?.[ref.path[0]];
      return typeof t === 'string' ? t : 'string';
    }
    if (target) {
      const t = ACTIONS[target.action].outputs[ref.path[0]];
      return t === 'integer' || t === 'number' ? t : 'string';
    }
    return 'string';
  }

  // ── data plumbing ──

  private resolveInputs(step: Step): Record<string, unknown> {
    const run = this.run();
    const parsed = parseSharedMessage(run.trigger.payload);
    const trigger: Record<string, unknown> = {
      message: run.trigger.payload,
      payload: run.trigger.payload,
      image_ref: run.trigger.payload,
      sender: parsed.sender ?? '',
    };
    const resolved = resolveValue(step.inputs, (ref) => {
      if (ref.root === 'trigger') return getPath(trigger, ref.path);
      if (ref.root === 'const') return getPath(this.wf.constants, ref.path);
      return getPath(run.steps[ref.root]?.output, ref.path);
    }) as Record<string, unknown>;
    for (const [key, value] of this.overrides) {
      const [stepId, path] = key.split(':');
      if (stepId === step.id) setPath(resolved, path.split('.'), value);
    }
    return resolved;
  }

  private run(): Run {
    return useWorld.getState().runs[this.runId];
  }

  private patchStep(stepId: string, patch: Partial<StepRun>) {
    patchRun(this.runId, (r) => ({ ...r, steps: { ...r.steps, [stepId]: { ...r.steps[stepId], ...patch } } }));
  }

  private setState(state: RunState) {
    patchRun(this.runId, (r) => (r.state === state ? r : { ...r, state }));
  }

  /** Run state follows what the run is waiting on: input > approval > retry > running. */
  private refreshState() {
    if (this.cancelled || isTerminal(this.run().state)) return;
    this.setState(
      this.pendingInput ? 'WAITING_FOR_INPUT'
        : this.approvals.size ? 'WAITING_FOR_APPROVAL'
          : this.retrying.size ? 'RETRYING'
            : 'RUNNING',
    );
  }

  private log(message: string, level: 'info' | 'warn' | 'error' = 'info', stepId?: string) {
    patchRun(this.runId, (r) => ({ ...r, log: [...r.log, { at: Date.now(), level, stepId, message }] }));
  }

  private sleep() {
    const [min, max] = this.latency;
    return delay(min + Math.random() * Math.max(0, max - min));
  }
}

function setPath(obj: Record<string, unknown>, path: string[], value: unknown) {
  let cur = obj;
  for (const key of path.slice(0, -1)) {
    if (!cur[key] || typeof cur[key] !== 'object') cur[key] = {};
    cur = cur[key] as Record<string, unknown>;
  }
  cur[path[path.length - 1]] = value;
}

function delay(ms: number): Promise<void> {
  return ms > 0 ? new Promise((r) => setTimeout(r, ms)) : Promise.resolve();
}

function message(e: unknown): string {
  return e instanceof Error ? e.message : String(e);
}
