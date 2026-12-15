/* Teach by voice: split the spoken sentence into clauses and link each clause to
   the steps and values it produced, so the Analysis screen can show
   "price catalogue se lo" → catalog.lookup. Mirrors the intent words of the
   on-device voice compiler; Gemini results link through the same actions. */
import type { ActionId, Workflow } from './api';

export const SAMPLE_SENTENCE =
  'Jab bhi order aaye, price catalogue se lo, sheet mein daalo, bill banao aur WhatsApp pe confirm karo, bhejne se pehle mujhse poochna';

const INTENTS: { re: RegExp; actions: ActionId[]; kinds?: string[]; approval?: boolean }[] = [
  { re: /order|aaye|aaya|message|msg|registration|register|jab bhi|whenever|every time|ऑर्डर|जब भी/i, actions: ['ai.extract', 'validate.required'], kinds: ['input'] },
  { re: /photo|receipt|scan|camera|\bpic|फ़ोटो|रसीद/i, actions: ['ocr.read', 'ai.extract'], kinds: ['input'] },
  { re: /catalog|catalogue|price|daam|\bdam\b|rate|keemat|kimat|कैटलॉग|दाम|कीमत/i, actions: ['catalog.lookup', 'math.multiply'], kinds: ['lookup', 'derived'] },
  { re: /sheet|excel|daalo|dalo|daal do|likho|likh do|\brecord|entry|note karo|save|शीट|डालो/i, actions: ['sheet.append_row'] },
  { re: /\bbill\b|invoice|challan|बिल/i, actions: ['id.generate', 'invoice.generate'], kinds: ['generated'] },
  { re: /confirm|whatsapp|reply|\bmsg\b|bhejo|bhej do|\bsend|batao|inform|e-?mail|\bmail|व्हाट्सएप|कन्फर्म/i, actions: ['message.prepare', 'message.send'], kinds: ['template'] },
  { re: /pooch|puch|ask me|check with me|approv|permission|mujhse|before sending|पूछ|मुझसे/i, actions: [], approval: true },
  { re: /categor|\btype\b|classify/i, actions: ['text.classify'] },
  { re: /duplicate|already|pehle se|dobara|twice/i, actions: ['sheet.find_duplicate'] },
  { re: /\bid\b|unique/i, actions: ['id.generate'] },
  { re: /calendar|invite|reminder/i, actions: ['calendar.create_event'] },
];

export interface Piece { text: string; clause: boolean }

/** The sentence as clauses and the separators between them (so it renders exactly as said). */
export function splitSentence(text: string): Piece[] {
  const SEP = /[,.;!?\n]+\s*|\s(?:aur|and|then|phir|fir|uske baad|after that|और)\s/gi;
  const out: Piece[] = [];
  let last = 0;
  for (const m of text.matchAll(SEP)) {
    const i = m.index ?? 0;
    if (i > last) out.push({ text: text.slice(last, i), clause: true });
    out.push({ text: m[0], clause: false });
    last = i + m[0].length;
  }
  if (last < text.length) out.push({ text: text.slice(last), clause: true });
  return out.map((p) => (p.clause && !p.text.trim() ? { ...p, clause: false } : p));
}

/** Steps and values a spoken clause produced in this workflow. */
export function linkClause(clause: string, wf: Workflow): { steps: string[]; vars: string[] } {
  const steps = new Set<string>();
  const kinds = new Set<string>();
  for (const it of INTENTS) {
    if (!it.re.test(clause)) continue;
    for (const s of wf.steps) {
      if (it.actions.includes(s.action) || (it.approval && s.requires_approval)) steps.add(s.id);
    }
    it.kinds?.forEach((k) => kinds.add(k));
  }
  const q = `"${clause.trim()}"`.toLowerCase();
  const vars = wf.variables
    .filter((v) => v.rationale.toLowerCase().includes(q) || (steps.size > 0 && kinds.has(v.kind)))
    .map((v) => v.name);
  return { steps: [...steps], vars };
}
