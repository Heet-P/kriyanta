/**
 * Small, deterministic helpers about field names and values, shared by the
 * engine (clarification questions, answer parsing) and the local extractor.
 */

export type FieldKind =
  | 'name' | 'phone' | 'email' | 'quantity' | 'product' | 'amount' | 'date' | 'merchant' | 'college' | 'other';

export function fieldKind(field: string): FieldKind {
  const f = field.toLowerCase();
  if (/phone|mobile|whatsapp|contact_no/.test(f)) return 'phone';
  if (/e?mail/.test(f)) return 'email';
  if (/qty|quantity|count|pieces|units/.test(f)) return 'quantity';
  if (/product|item|sku/.test(f)) return 'product';
  if (/merchant|vendor|store|payee|shop_name/.test(f)) return 'merchant';
  if (/amount|price|cost|total|fare/.test(f)) return 'amount';
  if (/date|day|when/.test(f)) return 'date';
  if (/college|university|institute|school|org/.test(f)) return 'college';
  if (/name|customer|participant|attendee|sender/.test(f)) return 'name';
  return 'other';
}

const NUMBER_WORDS: Record<string, number> = {
  one: 1, two: 2, three: 3, four: 4, five: 5, six: 6, seven: 7, eight: 8, nine: 9, ten: 10,
  eleven: 11, twelve: 12, dozen: 12, couple: 2, pair: 2,
  ek: 1, do: 2, teen: 3, char: 4, chaar: 4, paanch: 5, panch: 5, chhe: 6, chhah: 6, cheh: 6,
  saat: 7, aath: 8, nau: 9, das: 10,
};

/** Parse a count from an answer or a short phrase: "2", "two", "do", "teen pieces". */
export function parseCount(text: string): number | undefined {
  const t = text.trim().toLowerCase();
  const digits = /^\D*?(\d{1,4})\b/.exec(t);
  if (digits) {
    const n = Number(digits[1]);
    return n > 0 ? n : undefined;
  }
  for (const word of t.split(/[^a-z]+/)) if (word in NUMBER_WORDS) return NUMBER_WORDS[word];
  return undefined;
}

/** The number words table (lower case), for scanning messages. */
export function numberWord(word: string): number | undefined {
  return NUMBER_WORDS[word.toLowerCase()];
}

export function parseAmount(text: string): number | undefined {
  const m = /(\d[\d,]*(?:\.\d+)?)/.exec(text);
  if (!m) return undefined;
  const n = Number(m[1].replace(/,/g, ''));
  return Number.isFinite(n) ? n : undefined;
}

export function firstName(name: unknown): string | undefined {
  if (typeof name !== 'string' || !name.trim()) return undefined;
  return name.trim().split(/\s+/)[0];
}

export function plural(noun: string): string {
  const n = noun.trim();
  if (!n) return 'items';
  return /s$/i.test(n) ? n : `${n}s`;
}

/** Coerce an answer / extracted value to a field type. Undefined when it does not fit. */
export function coerce(value: unknown, type: string): unknown {
  if (value === null || value === undefined) return undefined;
  const s = String(value).trim();
  if (!s) return undefined;
  switch (type) {
    case 'integer': {
      const n = typeof value === 'number' ? value : parseCount(s);
      return n !== undefined && Number.isInteger(n) && n > 0 ? n : undefined;
    }
    case 'number': {
      const n = typeof value === 'number' ? value : parseAmount(s);
      return n !== undefined && Number.isFinite(n) ? n : undefined;
    }
    case 'email':
      return /^[\w.+-]+@[\w-]+(\.[\w-]+)+$/.test(s) ? s : undefined;
    case 'phone':
      return s.replace(/\D/g, '').length >= 10 ? s : undefined;
    case 'boolean':
      return /^(true|yes|haan|ha)$/i.test(s) ? true : /^(false|no|nahi)$/i.test(s) ? false : undefined;
    default:
      return s;
  }
}
