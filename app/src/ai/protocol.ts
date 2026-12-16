/**
 * Wire format of POST /api/ai, shared by the browser client and the server
 * handler (app/api/_lib/gemini.ts). Types only.
 */

export type AITask = 'compile' | 'compile_narration' | 'compile_screen' | 'extract' | 'classify' | 'ocr_struct';

export interface ActionBrief {
  id: string;
  description: string;
  inputs: Record<string, { type: string; required: boolean }>;
  outputs: Record<string, string>;
  sideEffect: boolean;
  mustApprove: boolean;
}

export interface WorldContext {
  shopName: string;
  catalog: string[];
  sheets: Record<string, string[]>;
  accountsEmail?: string;
  messageFormat?: string;
}

export interface CompileInput {
  trace: unknown;                 // the DemoTrace (compact)
  actions: ActionBrief[];         // the allowlist
  context: WorldContext;
  /** Present on the repair round-trip. */
  repair?: { previous: unknown; issues: string[] };
}

/** Teach by voice: only the spoken task, no demonstration. */
export interface CompileNarrationInput {
  narration: string;
  scenario: string;
  actions: ActionBrief[];
  context: WorldContext;
  repair?: { previous: unknown; issues: string[] };
}

/** One OCR'd screen-recording frame (Android teach-by-doing). t = ms since the recording started. */
export interface ScreenFrame {
  t: number;
  /** Package name ("com.whatsapp") or best guess from the frame's content. */
  app: string;
  /** Full OCR text of the frame (status and navigation bars cropped). */
  text: string;
  /** Lines that were not on the previous frame. */
  newText: string;
}

/** Teach by doing it in real apps (Android screen recording): OCR frames, no structured events. */
export interface CompileScreenInput {
  frames: ScreenFrame[];
  narration: string;
  scenario?: string;
  actions: ActionBrief[];
  context: WorldContext;
  repair?: { previous: unknown; issues: string[] };
}

/** Gemini's compile answer. Step inputs travel as a JSON string (free-form objects are awkward in response schemas). */
export interface CompileOutput {
  name: string;
  trigger: { type: string; description: string };
  constants: { name: string; value: string }[];
  variables: {
    name: string; kind: string; type: string; demonstratedValue: string;
    source: string; confidence: number; rationale: string;
  }[];
  steps: {
    id: string; action: string; title: string; inputs_json: string;
    depends_on: string[]; requires_approval: boolean;
  }[];
  clarifications: { question: string; options: string[]; field: string }[];
  reasoning: string[];
}

export interface ExtractInput {
  text: string;
  schema: Record<string, string>;
  catalog?: string[];
}
export interface ExtractOutput {
  fields: Record<string, unknown>;
  missing: string[];
  injection_suspected?: boolean;
}

export interface ClassifyInput { text: string; labels: string[] }
export interface ClassifyOutput { label: string; confidence: number }

export interface AIRequest { task: AITask; input: unknown }

export type AIResponse<T> =
  | { ok: true; model: string; result: T }
  | { ok: false; code: 'NO_KEY' | 'BAD_REQUEST' | 'MODEL_ERROR'; error: string };

export interface AIStatus { available: boolean; model?: string; reason?: string }
