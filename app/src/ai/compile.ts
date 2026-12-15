import { parseAmount } from '../engine/fields';
import { ACTIONS } from '../engine/registry';
import { dependencies, topoLevels } from '../engine/schedule';
import { hasErrors, validateWorkflow } from '../engine/validate';
import type {
  ActionId, Clarification, DemoTrace, InputValue, ScenarioId, Step, ValidationIssue, VariableKind, VariableSpec, Workflow,
} from '../engine/types';
import { useWorld } from '../store/world';
import { callAI } from './client';
import { compileLocal, type CompileFacts } from './local-compiler';
import type { ActionBrief, CompileInput, CompileNarrationInput, CompileOutput } from './protocol';
import { compileVoiceLocal, detectScenario } from './voice-compiler';

/**
 * Teach → Workflow.
 *
 *   The AI proposes   (Gemini with the action registry, or the on-device generalizer)
 *   the compiler verifies (validateWorkflow: allowlist, references, types, cycles, approvals)
 *   the engine executes   (startRun, deterministic)
 *
 * A Gemini proposal that fails verification gets exactly one repair round-trip
 * with the issues; if it still fails (or Gemini is slow or unreachable), the
 * on-device compiler is used and the reason is shown in the reasoning.
 *
 * Two ways to teach, one pipeline: a demonstration (compileFromTrace) or voice
 * only (compileFromNarration).
 */

export interface CompileResult {
  workflow: Workflow;
  clarifications: Clarification[];
  source: 'gemini' | 'local';
  reasoning: string[];
  /** Validator output for the returned workflow (warnings only; errors never leave this function). */
  issues: ValidationIssue[];
  /** Gemini model used, when source = 'gemini'. */
  model?: string;
  /** How the task was taught: a demonstration in the phone apps, or voice only. */
  taughtBy: 'demonstration' | 'voice';
}

/** Gemini gets this long (including a repair) before the on-device compiler takes over. */
const GEMINI_BUDGET_MS = 25_000; // Vercel function limit is 30 s

interface Proposal {
  workflow: Workflow;
  clarifications: Clarification[];
  reasoning: string[];
  model?: string;
}

/** Teach by demonstration: compile a recorded DemoTrace. */
export async function compileFromTrace(trace: DemoTrace, opts: { offline?: boolean } = {}): Promise<CompileResult> {
  const world = useWorld.getState();
  const facts: CompileFacts = { shopName: world.shop.name, catalog: world.catalog };
  const input: CompileInput = {
    // Only what carries meaning: fewer tokens, faster answer.
    trace: {
      scenario: trace.scenario,
      narration: trace.narration,
      events: trace.events.map(({ app, type, target, value, context }) => ({ app, type, target, value, context })),
    },
    actions: actionBriefs(),
    context: worldContext(),
  };
  return compileWith(trace, 'demonstration', opts.offline, () => proposeWithGemini('compile', input, trace), () => compileLocal(trace, facts));
}

/**
 * Teach by voice only: "Jab bhi order aaye, price catalogue se lo, sheet mein daalo…".
 * The narration becomes a one-event trace (saved, so history shows it was taught by voice)
 * and goes through the same propose → verify → fallback pipeline.
 */
export async function compileFromNarration(text: string, opts: { scenario?: ScenarioId; offline?: boolean } = {}): Promise<CompileResult> {
  const narration = text.trim();
  if (!narration) throw new Error('Say what should happen, e.g. "Jab bhi order aaye, sheet mein daalo aur confirm karo".');
  const scenario = opts.scenario ?? detectScenario(narration);
  const now = Date.now();
  const trace: DemoTrace = {
    id: `trace-voice-${scenario}-${now.toString(36)}`,
    scenario,
    startedAt: now,
    narration,
    events: [{ seq: 1, at: now, app: 'chats', type: 'voice_note', target: 'teach.voice', value: narration }],
  };
  useWorld.getState().saveTrace(trace);
  const input: CompileNarrationInput = { narration, scenario, actions: actionBriefs(), context: worldContext() };
  const world = useWorld.getState();
  const facts = { shopName: world.shop.name, catalog: world.catalog, sheets: world.sheets, accountsEmail: world.shop.accountsEmail };
  return compileWith(trace, 'voice', opts.offline,
    () => proposeWithGemini('compile_narration', input, trace),
    () => compileVoiceLocal(narration, scenario, trace.id, facts));
}

async function compileWith(
  trace: DemoTrace,
  taughtBy: CompileResult['taughtBy'],
  offlineOpt: boolean | undefined,
  gemini: () => Promise<Proposal>,
  local: () => Proposal,
): Promise<CompileResult> {
  const world = useWorld.getState();
  const offline = offlineOpt ?? world.settings.offline;
  const version = (world.workflows[`wf-${trace.scenario}`]?.version ?? 0) + 1;
  const notes: string[] = [];
  if (!offline) {
    try {
      const gem = await gemini();
      return finish({ ...gem, workflow: { ...gem.workflow, version } }, 'gemini', taughtBy);
    } catch (e) {
      console.warn('Gemini compile failed, using the on-device compiler:', e);
      notes.push(`Gemini ${friendlyReason(e)}, so the on-device compiler built this workflow instead (same checks, no network needed).`);
    }
  }
  const r = local();
  return finish({ ...r, reasoning: [...notes, ...r.reasoning], workflow: { ...r.workflow, version } }, 'local', taughtBy);
}

function finish(r: Proposal, source: 'gemini' | 'local', taughtBy: CompileResult['taughtBy']): CompileResult {
  const issues = validateWorkflow(r.workflow);
  if (hasErrors(issues)) {
    throw new Error(`Compiled workflow failed verification: ${issues.map((i) => `${i.code} ${i.message}`).join('; ')}`);
  }
  const levels = topoLevels(r.workflow).length;
  const approvals = r.workflow.steps.filter((s) => s.requires_approval).length;
  const reasoning = [
    ...r.reasoning,
    `Verified: ${r.workflow.steps.length} steps in ${levels} levels, every action allowlisted, every {{reference}} resolves, no cycles, ${approvals} approval checkpoint${approvals === 1 ? '' : 's'}.`,
  ];
  return { ...r, reasoning, source, issues, taughtBy };
}

// ───────────── Gemini proposal ─────────────

function actionBriefs(): ActionBrief[] {
  return Object.values(ACTIONS).map(({ id, description, inputs, outputs, sideEffect, mustApprove }) =>
    ({ id, description, inputs, outputs, sideEffect, mustApprove }));
}

function worldContext(): CompileInput['context'] {
  const w = useWorld.getState();
  return {
    shopName: w.shop.name,
    catalog: w.catalog.map((c) => `${c.name} (₹${c.unit_price})`),
    sheets: Object.fromEntries(Object.values(w.sheets).map((s) => [s.name, s.columns])),
    accountsEmail: w.shop.accountsEmail,
    messageFormat: '[15/12/26, 10:41 am] Sender Name: message text (WhatsApp copy format; the sender header names the customer)',
  };
}

/**
 * Ask Gemini, verify, and allow one repair round-trip, all inside GEMINI_BUDGET_MS.
 * Throws (→ local fallback, with the reason shown) on timeout, error, or a draft that stays invalid.
 */
async function proposeWithGemini(task: 'compile' | 'compile_narration', input: CompileInput | CompileNarrationInput, trace: DemoTrace): Promise<Proposal> {
  const started = Date.now();
  const first = await callAI<CompileOutput>(task, input, GEMINI_BUDGET_MS);
  let proposal = fromGemini(first.result, trace);
  let issues = validateWorkflow(proposal.workflow).filter((i) => i.severity === 'error');
  const reasoning = [...proposal.reasoning];

  if (issues.length) {
    const left = GEMINI_BUDGET_MS - (Date.now() - started);
    if (left < 6_000) throw new Error(`its draft had ${issues.length} error(s) and no time was left for a repair`);
    reasoning.push(`The compiler rejected Gemini's first draft (${issues.map((i) => i.code).join(', ')}); I sent the problems back for one repair.`);
    const second = await callAI<CompileOutput>(task, {
      ...input,
      repair: { previous: first.result, issues: issues.map((i) => `${i.stepId ? `[${i.stepId}] ` : ''}${i.code}: ${i.message}`) },
    }, left);
    proposal = fromGemini(second.result, trace);
    issues = validateWorkflow(proposal.workflow).filter((i) => i.severity === 'error');
    if (issues.length) throw new Error(`its repaired draft still had ${issues.length} error(s)`);
    reasoning.push(...proposal.reasoning.filter((l) => !reasoning.includes(l)));
    reasoning.push('The repaired draft passed verification.');
  }
  return { ...proposal, reasoning, model: first.model };
}

const KINDS: VariableKind[] = ['input', 'constant', 'lookup', 'derived', 'generated', 'template'];
const TYPES: VariableSpec['type'][] = ['string', 'integer', 'number', 'date', 'email', 'phone'];

/** Convert Gemini's JSON into a Workflow. No judgement here: the validator decides. */
function fromGemini(out: CompileOutput, trace: DemoTrace): { workflow: Workflow; clarifications: Clarification[]; reasoning: string[] } {
  const steps: Step[] = (out.steps ?? []).map((s) => {
    let inputs: Record<string, InputValue> = {};
    try {
      const parsed = JSON.parse(s.inputs_json || '{}') as unknown;
      if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) inputs = parsed as Record<string, InputValue>;
    } catch {
      // left empty: the validator reports the missing inputs
    }
    const step: Step = { id: s.id, action: s.action as ActionId, title: s.title || s.id, inputs, depends_on: s.depends_on ?? [] };
    if (s.requires_approval) step.requires_approval = true;
    return step;
  });
  const constants: Record<string, string | number> = {};
  for (const c of out.constants ?? []) {
    const n = /^\d+(\.\d+)?$/.test(String(c.value).trim()) ? Number(c.value) : undefined;
    constants[c.name] = n ?? c.value;
  }
  const variables: VariableSpec[] = (out.variables ?? []).map((v) => ({
    name: v.name,
    kind: KINDS.includes(v.kind as VariableKind) ? (v.kind as VariableKind) : 'input',
    type: TYPES.includes(v.type as VariableSpec['type']) ? (v.type as VariableSpec['type']) : 'string',
    demonstratedValue: String(v.demonstratedValue ?? ''),
    source: v.source ?? '',
    confidence: Math.max(0, Math.min(1, Number(v.confidence) || 0.5)),
    rationale: v.rationale ?? '',
  }));
  const triggerType = ['shared_message', 'photo', 'manual'].includes(out.trigger?.type) ? out.trigger.type : 'shared_message';
  const workflow: Workflow = {
    id: `wf-${trace.scenario}`,
    name: out.name || 'Learned workflow',
    version: 1,
    scenario: trace.scenario,
    trigger: { type: triggerType as Workflow['trigger']['type'], description: out.trigger?.description ?? '' },
    constants,
    variables,
    steps,
    createdAt: Date.now(),
    sourceTraceId: trace.id,
  };
  const clarifications = (out.clarifications ?? []).map((c, i) => ({
    id: `clar-${c.field || i}`, question: c.question, options: c.options?.length ? c.options : undefined, field: c.field,
  }));
  return { workflow, clarifications, reasoning: out.reasoning ?? [] };
}

// ───────────── Clarifications at compile time ─────────────

/**
 * Apply the user's answer to a compile-time clarification and return the next
 * version of the workflow. For "is this price fixed or looked up?":
 *   - "catalogue" keeps the catalog.lookup step (confidence → 1)
 *   - "always ₹499" replaces it with a constant and removes the lookup step
 */
export function applyClarification(wf: Workflow, c: Clarification): Workflow {
  const next: Workflow = structuredClone(wf);
  next.version = wf.version + 1;
  next.createdAt = Date.now();
  const answer = (c.answer ?? '').trim();

  // "Which sheet should I write to?" → retarget the row step.
  if (c.field === 'sheet' && answer) {
    for (const s of next.steps) if (s.action === 'sheet.append_row') s.inputs.sheet = answer;
    return next;
  }

  const variable = next.variables.find((v) => v.name === c.field);
  if (!variable) return next;

  // A constant the user confirmed or corrected (e.g. which email gets the reimbursement draft).
  if (variable.kind === 'constant' && c.field && c.field in next.constants) {
    if (answer && !/^(yes|keep|ok|haan|theek)/i.test(answer)) {
      next.constants[c.field] = answer;
      variable.demonstratedValue = answer;
    }
    variable.confidence = 1;
    variable.rationale = `${variable.rationale} Confirmed by you.`.trim();
    return next;
  }

  const wantsConstant = /always|fixed|constant|same|hamesha/i.test(answer) && !/catalog|look ?up/i.test(answer);
  const lookup = next.steps.find((s) => s.action === 'catalog.lookup');
  if (variable.kind === 'lookup' && wantsConstant && lookup) {
    const value = parseAmount(answer) ?? parseAmount(variable.demonstratedValue) ?? 0;
    next.constants[variable.name] = value;
    const productRef = typeof lookup.inputs.product === 'string' ? lookup.inputs.product : '';
    const rewrite = (s: string) => s
      .replaceAll(`{{${lookup.id}.unit_price}}`, `{{const.${variable.name}}}`)
      .replaceAll(`{{${lookup.id}.matched_name}}`, productRef)
      .replaceAll(`{{${lookup.id}.sku}}`, '');
    removeStep(next, lookup.id, rewrite);
    Object.assign(variable, {
      kind: 'constant', source: 'fixed value (you chose)', demonstratedValue: `₹${value}`, confidence: 1,
      rationale: `You said the price is always ₹${value}, so the catalogue is not checked.`,
    });
  } else {
    variable.confidence = 1;
    variable.rationale = `${variable.rationale} Confirmed by you: "${answer}".`.trim();
  }
  return next;
}

/** Remove a step, rewriting references to it and handing its dependencies to its dependents. */
function removeStep(wf: Workflow, id: string, rewrite: (s: string) => string) {
  const removed = wf.steps.find((s) => s.id === id)!;
  const deps = dependencies(wf);
  wf.steps = wf.steps.filter((s) => s.id !== id);
  for (const step of wf.steps) {
    const dependedOnIt = deps.get(step.id)?.has(id);
    step.inputs = mapStrings(step.inputs, rewrite) as Record<string, InputValue>;
    if (dependedOnIt) {
      step.depends_on = [...new Set([...step.depends_on.filter((d) => d !== id), ...removed.depends_on])];
    }
  }
}

function mapStrings(v: InputValue, fn: (s: string) => string): InputValue {
  if (typeof v === 'string') return fn(v);
  if (Array.isArray(v)) return v.map((x) => mapStrings(x, fn));
  if (v && typeof v === 'object') return Object.fromEntries(Object.entries(v).map(([k, x]) => [k, mapStrings(x, fn)]));
  return v;
}

/** A short, human reason for the fallback note: raw API errors stay in the console, not on screen. */
function friendlyReason(e: unknown): string {
  const msg = e instanceof Error ? e.message : String(e);
  if (/timed out|DEADLINE|504|aborted/i.test(msg)) return 'took too long to answer';
  if (/GEMINI_API_KEY|NO_KEY/i.test(msg)) return 'is not set up on this server';
  if (/429|quota|RESOURCE_EXHAUSTED/i.test(msg)) return 'is over its usage limit right now';
  if (/draft/i.test(msg)) return `proposed a workflow that failed verification (${msg.replace(/^its /, '')})`;
  if (/fetch|network|Failed to/i.test(msg)) return 'could not be reached';
  return 'was unavailable';
}
