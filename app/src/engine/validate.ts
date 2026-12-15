import { ACTIONS, isActionId, outputTypes } from './registry';
import { dependencies, findCycle } from './schedule';
import { TRIGGER_FIELDS, findRefs, singleRef } from './template';
import type { InputValue, Step, ValidationIssue, Workflow } from './types';

/**
 * The compiler's verifier. Whatever proposed the workflow (Gemini or the local
 * generalizer), nothing runs unless this returns no errors.
 */
export function validateWorkflow(wf: Workflow): ValidationIssue[] {
  const issues: ValidationIssue[] = [];
  const err = (code: ValidationIssue['code'], message: string, stepId?: string) =>
    issues.push({ severity: 'error', code, message, stepId });

  if (!Array.isArray(wf.steps) || wf.steps.length === 0) {
    err('MISSING_INPUT', 'Workflow has no steps.');
    return issues;
  }

  // Duplicate ids
  const seen = new Set<string>();
  for (const s of wf.steps) {
    if (seen.has(s.id)) err('DUPLICATE_STEP_ID', `Step id "${s.id}" is used more than once.`, s.id);
    seen.add(s.id);
  }
  const byId = new Map(wf.steps.map((s) => [s.id, s]));

  for (const step of wf.steps) {
    // Allowlist
    if (!isActionId(step.action)) {
      err('UNKNOWN_ACTION', `"${step.action}" is not in the action registry.`, step.id);
      continue;
    }
    const spec = ACTIONS[step.action];
    const inputs = step.inputs ?? {};

    // Required inputs
    for (const [name, def] of Object.entries(spec.inputs)) {
      const v = inputs[name];
      if (def.required && (v === undefined || v === null || v === '')) {
        err('MISSING_INPUT', `${step.action} needs input "${name}".`, step.id);
      }
    }

    // Explicit edges
    for (const d of step.depends_on ?? []) {
      if (!byId.has(d)) err('BAD_REFERENCE', `depends_on "${d}" is not a step.`, step.id);
    }

    // References
    for (const ref of findRefs(inputs)) {
      const problem = checkRef(ref.root, ref.path, step, byId, wf);
      if (problem) err('BAD_REFERENCE', `{{${ref.raw}}}: ${problem}`, step.id);
    }

    // Types
    for (const [name, def] of Object.entries(spec.inputs)) {
      const v = inputs[name];
      if (v === undefined || v === null) continue;
      const actual = typeOfInput(v, byId);
      if (actual && !compatible(def.type, actual)) {
        err('TYPE_MISMATCH', `"${name}" should be ${def.type} but is ${actual}.`, step.id);
      }
    }
    if (step.action === 'ai.extract') checkExtractSchema(step, err);

    // Approval policy
    if (spec.mustApprove && !step.requires_approval) {
      err('APPROVAL_REQUIRED', `${spec.label} leaves the phone and must have requires_approval: true.`, step.id);
    }
  }

  // Cycles (DFS over depends_on ∪ references)
  const cycle = findCycle(wf);
  if (cycle) err('CYCLE', `Cycle: ${cycle.join(' → ')}.`, cycle[0]);

  // Dead ends: a pure step whose result nobody uses
  const deps = dependencies(wf);
  const used = new Set([...deps.values()].flatMap((s) => [...s]));
  for (const step of wf.steps) {
    if (!isActionId(step.action)) continue;
    const spec = ACTIONS[step.action];
    if (!spec.sideEffect && step.action !== 'message.prepare' && !used.has(step.id)) {
      issues.push({ severity: 'warning', code: 'UNUSED_STEP', stepId: step.id, message: `Nothing uses the result of "${step.title}".` });
    }
  }
  return issues;
}

export function hasErrors(issues: ValidationIssue[]): boolean {
  return issues.some((i) => i.severity === 'error');
}

function checkRef(root: string, path: string[], step: Step, byId: Map<string, Step>, wf: Workflow): string | null {
  if (root === 'trigger') {
    return path.length === 1 && (TRIGGER_FIELDS as readonly string[]).includes(path[0])
      ? null
      : `trigger has fields ${TRIGGER_FIELDS.join(', ')}`;
  }
  if (root === 'const') {
    return path.length === 1 && path[0] in (wf.constants ?? {}) ? null : `no constant "${path.join('.')}"`;
  }
  if (root === step.id) return 'a step cannot read its own output';
  const target = byId.get(root);
  if (!target) return `no step "${root}"`;
  if (!isActionId(target.action)) return null; // already reported as UNKNOWN_ACTION
  if (path.length === 0) return 'reference a field, e.g. {{step.field}}';
  const outs = outputTypes(target.action, target.inputs ?? {});
  return path[0] in outs ? null : `${target.action} has no output "${path[0]}" (has ${Object.keys(outs).join(', ')})`;
}

const EXTRACT_FIELD_TYPES = new Set(['string', 'integer', 'number', 'date', 'email', 'phone', 'boolean']);

function checkExtractSchema(step: Step, err: (c: ValidationIssue['code'], m: string, s?: string) => void) {
  const schema = step.inputs.schema;
  if (!schema || typeof schema !== 'object' || Array.isArray(schema)) return; // reported by type check
  for (const [field, type] of Object.entries(schema)) {
    if (typeof type !== 'string' || !EXTRACT_FIELD_TYPES.has(type)) {
      err('TYPE_MISMATCH', `schema field "${field}" has unsupported type ${JSON.stringify(type)}.`, step.id);
    }
  }
}

/** The type of an input as written: literal types, or the declared output type of a single reference. */
function typeOfInput(v: InputValue, byId: Map<string, Step>): string | null {
  const ref = singleRef(v);
  if (ref) {
    const target = byId.get(ref.root);
    if (!target || !isActionId(target.action) || ref.path.length !== 1) return null; // trigger/const/bad refs: unknown type
    const t = outputTypes(target.action, target.inputs ?? {})[ref.path[0]];
    return t && !t.includes(' ') ? t : null;
  }
  if (typeof v === 'string') return findRefs(v).length ? 'string' : /^-?\d+(\.\d+)?$/.test(v.trim()) ? 'numeric-string' : 'string';
  if (typeof v === 'number') return Number.isInteger(v) ? 'integer' : 'number';
  if (typeof v === 'boolean') return 'boolean';
  if (Array.isArray(v)) return 'array';
  return 'object';
}

const NUMERIC = new Set(['number', 'integer', 'numeric-string']);
const STRINGISH = new Set(['string', 'date', 'email', 'phone', 'numeric-string', 'number', 'integer', 'boolean']);

function compatible(expected: string, actual: string): boolean {
  switch (expected) {
    case 'any': return true;
    case 'string': return STRINGISH.has(actual);
    case 'number': return NUMERIC.has(actual);
    case 'integer': return actual === 'integer' || actual === 'numeric-string';
    case 'boolean': return actual === 'boolean';
    case 'object': return actual === 'object';
    case 'array': case 'string[]': case 'number[]': return actual === 'array' || actual.endsWith('[]');
    default: return true;
  }
}
