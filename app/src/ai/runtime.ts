import { useWorld } from '../store/world';
import { coerce } from '../engine/fields';
import { callAI } from './client';
import { INJECTION_NOTE, localClassify, localExtract } from './local-extract';
import type { ClassifyOutput, ExtractInput, ExtractOutput } from './protocol';

/**
 * AI calls made while a workflow runs (ai.extract, text.classify).
 * Gemini first unless offline; its answer is type-checked and gaps are filled
 * only from values the on-device parser actually found in the text. On any
 * failure the on-device result is used. Either way the engine, not the model,
 * decides what happens next.
 */

export interface ExtractResult {
  fields: Record<string, unknown>;
  missing: string[];
  notes: string[];
  source: 'gemini' | 'local';
  model?: string;
}

export async function extractFields(
  text: string,
  schema: Record<string, string>,
  opts: { offline: boolean; hint?: 'message' | 'ocr'; catalog?: string[] },
): Promise<ExtractResult> {
  const local = localExtract(text, schema, useWorld.getState().catalog);
  if (opts.offline) return { ...local, source: 'local' };
  try {
    const input: ExtractInput = { text, schema, catalog: opts.catalog };
    const { result, model } = await callAI<ExtractOutput>(opts.hint === 'ocr' ? 'ocr_struct' : 'extract', input);
    const fields: Record<string, unknown> = {};
    const missing: string[] = [];
    for (const [field, type] of Object.entries(schema)) {
      const value = coerce(result.fields?.[field], type) ?? coerce(local.fields[field], type);
      fields[field] = value ?? null;
      if (value === undefined) missing.push(field);
    }
    const notes = local.notes.length || result.injection_suspected ? [INJECTION_NOTE] : [];
    return { fields, missing, notes, source: 'gemini', model };
  } catch {
    return { ...local, source: 'local' };
  }
}

export async function classifyText(
  text: string,
  labels: string[],
  opts: { offline: boolean },
): Promise<{ label: string; source: 'gemini' | 'local' }> {
  if (!opts.offline) {
    try {
      const { result } = await callAI<ClassifyOutput>('classify', { text, labels });
      const label = labels.find((l) => l.toLowerCase() === String(result.label).toLowerCase());
      if (label) return { label, source: 'gemini' };
    } catch {
      // fall through to on-device rules
    }
  }
  return { label: localClassify(text, labels).label, source: 'local' };
}
