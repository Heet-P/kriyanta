import type { Workflow } from '../types';

export interface ConnectorContext {
  runId: string;
  workflow: Workflow;
  stepId: string;
  /** The raw trigger payload of this run. */
  trigger: string;
  /** Use only on-device logic (no /api/ai calls). */
  offline: boolean;
  log(message: string, level?: 'info' | 'warn' | 'error'): void;
}

/**
 * What a connector can answer:
 *  - done: the step produced its output
 *  - needs_input: the engine must ask the user before this step can finish;
 *    `input` is the path inside the step's inputs the answer fills (e.g. "product", "fields.quantity")
 *  - halt: the step succeeded but the run must stop here safely (e.g. duplicate registration)
 */
export type ConnectorResult =
  | { kind: 'done'; output: Record<string, unknown> }
  | { kind: 'needs_input'; input: string; question: string; options?: string[] }
  | { kind: 'halt'; output: Record<string, unknown>; reason: string };

export type Connector = (inputs: Record<string, unknown>, ctx: ConnectorContext) => Promise<ConnectorResult>;

/** A failure the engine should not retry (bad input rather than a flaky dependency). */
export class PermanentError extends Error {
  readonly permanent = true;
}

export const done = (output: Record<string, unknown>): ConnectorResult => ({ kind: 'done', output });

export function str(v: unknown): string {
  return v === null || v === undefined ? '' : String(v);
}

export function num(v: unknown, name: string): number {
  const n = typeof v === 'number' ? v : Number(String(v ?? '').replace(/[₹,\s]/g, ''));
  if (!Number.isFinite(n)) throw new PermanentError(`"${name}" is not a number (${JSON.stringify(v)})`);
  return n;
}
