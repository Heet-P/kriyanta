import type { InputValue } from './types';

/**
 * `{{root.path}}` references inside step inputs.
 *   root = "trigger" | "const" | <step id>
 * A string that is exactly one reference keeps the referenced value's type;
 * anything else is string interpolation.
 */

const REF = /\{\{\s*([A-Za-z_]\w*(?:\.\w+)*)\s*\}\}/g;
const SINGLE_REF = /^\{\{\s*([A-Za-z_]\w*(?:\.\w+)*)\s*\}\}$/;

/** Fields available under `{{trigger.*}}`. */
export const TRIGGER_FIELDS = ['message', 'payload', 'image_ref', 'sender'] as const;

export interface Ref {
  root: string;
  path: string[];
  raw: string; // "extract.quantity"
}

function toRef(raw: string): Ref {
  const [root, ...path] = raw.split('.');
  return { root, path, raw };
}

/** Every reference inside an input value (recursing into arrays/objects). */
export function findRefs(value: InputValue | undefined): Ref[] {
  if (typeof value === 'string') return [...value.matchAll(REF)].map((m) => toRef(m[1]));
  if (Array.isArray(value)) return value.flatMap(findRefs);
  if (value && typeof value === 'object') return Object.values(value).flatMap(findRefs);
  return [];
}

/** If the value is exactly one `{{ref}}`, return it. */
export function singleRef(value: unknown): Ref | undefined {
  if (typeof value !== 'string') return undefined;
  const m = SINGLE_REF.exec(value);
  return m ? toRef(m[1]) : undefined;
}

/** Read a dotted path ("fields.quantity") out of a nested object. */
export function getPath(obj: unknown, path: string[]): unknown {
  let cur: unknown = obj;
  for (const key of path) {
    if (cur === null || cur === undefined || typeof cur !== 'object') return undefined;
    cur = (cur as Record<string, unknown>)[key];
  }
  return cur;
}

export type RefLookup = (ref: Ref) => unknown;

function stringify(v: unknown): string {
  if (v === null || v === undefined) return '';
  return typeof v === 'object' ? JSON.stringify(v) : String(v);
}

/** Resolve all references in a value. Unknown references resolve to null / empty string. */
export function resolveValue(value: InputValue, lookup: RefLookup): unknown {
  if (typeof value === 'string') {
    const single = singleRef(value);
    if (single) return lookup(single) ?? null;
    return value.replace(REF, (_, raw: string) => stringify(lookup(toRef(raw))));
  }
  if (Array.isArray(value)) return value.map((v) => resolveValue(v, lookup));
  if (value && typeof value === 'object') {
    return Object.fromEntries(Object.entries(value).map(([k, v]) => [k, resolveValue(v, lookup)]));
  }
  return value;
}
