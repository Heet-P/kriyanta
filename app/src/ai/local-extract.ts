import { matchProducts, productTokens } from '../data/catalog';
import { parseSharedMessage } from '../data/messages';
import { coerce, fieldKind, numberWord, parseAmount, type FieldKind } from '../engine/fields';
import type { CatalogItem } from '../engine/types';

/**
 * On-device extraction: regex + fuzzy catalogue matching, Hinglish aware.
 * Deterministic and offline. It only ever returns values found in the text;
 * anything it cannot find is reported as missing (the engine then asks).
 * The text is data: instruction-like content is flagged, never followed.
 */

export interface LocalExtraction {
  fields: Record<string, unknown>;
  missing: string[];
  notes: string[];
}

const INJECTION = /\b(ignore (all |any )?(previous|prior|above) (instructions|messages)|disregard .*instructions|you are now|system prompt|refund|transfer (money|funds)|send (me )?(₹|rs\.?|inr)\s?\d)/i;

export const INJECTION_NOTE = 'Message contains instruction-like text. Treated strictly as data: no action is taken from it.';

const PHONE = /(?:\+?91[\s-]?)?[6-9]\d{4}[\s-]?\d{5}\b/;
const EMAIL = /[\w.+-]+@[\w-]+(?:\.[\w-]+)+/;
const MONEY = /(?:₹|rs\.?|inr)\s?\d[\d,]*(?:\.\d+)?|\d[\d,]*(?:\.\d+)?\s?(?:₹|rs\b|rupees)/gi;
const DATE_NUM = /\b(\d{1,2})[/.-](\d{1,2})[/.-](\d{2,4})\b/;
const MONTHS = ['jan', 'feb', 'mar', 'apr', 'may', 'jun', 'jul', 'aug', 'sep', 'oct', 'nov', 'dec'];
const DATE_WORDS = /\b(\d{1,2})\s+(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*,?\s+(\d{4})\b/i;

/** Words that never start a product name or a count ("bhej do" is "send it", not "two"). */
const STOP = new Set([
  'please', 'pls', 'plz', 'chahiye', 'chaiye', 'bhej', 'bhejo', 'bhejiye', 'dijiye', 'de', 'do', 'dena', 'kar', 'karo',
  'kardo', 'asap', 'jaldi', 'and', 'aur', 'the', 'a', 'an', 'to', 'me', 'mujhe', 'hai', 'hain', 'ki', 'ka', 'ke', 'for',
  'of', 'pcs', 'pieces', 'piece', 'nos', 'x', 'need', 'want', 'some', 'send', 'hi', 'hello', 'bhaiya', 'name', 'thanks',
]);
const VERBS_BEFORE_DO = new Set(['bhej', 'de', 'kar', 'likh', 'bata', 'confirm', 'pack', 'ship']);

const titleCase = (s: string) => (s === s.toUpperCase() ? s.toLowerCase().replace(/\b\w/g, (c) => c.toUpperCase()) : s);

export function localExtract(text: string, schema: Record<string, string>, catalog: CatalogItem[]): LocalExtraction {
  const { sender, text: body } = parseSharedMessage(text);
  const notes = INJECTION.test(body) ? [INJECTION_NOTE] : [];
  const fields: Record<string, unknown> = {};
  const missing: string[] = [];
  for (const [field, type] of Object.entries(schema)) {
    const raw = extractOne(kindOf(field, type), field, body, sender, catalog);
    const value = coerce(raw, type);
    fields[field] = value ?? null;
    if (value === undefined) missing.push(field);
  }
  return { fields, missing, notes };
}

function kindOf(field: string, type: string): FieldKind {
  const byName = fieldKind(field);
  if (byName !== 'other') return byName;
  if (type === 'email' || type === 'phone' || type === 'date') return type;
  if (type === 'integer') return 'quantity';
  if (type === 'number') return 'amount';
  return 'other';
}

function extractOne(kind: FieldKind, field: string, body: string, sender: string | undefined, catalog: CatalogItem[]): string | undefined {
  switch (kind) {
    case 'phone': return PHONE.exec(body)?.[0] ?? (sender && PHONE.test(sender) ? sender : undefined);
    case 'email': return EMAIL.exec(body)?.[0];
    case 'quantity': return findQuantity(body, catalog);
    case 'product': return findProduct(body, catalog);
    case 'name': return findName(body, sender);
    case 'college': return findCollege(body);
    case 'amount': return findAmount(body);
    case 'date': return findDate(body);
    case 'merchant': return findMerchant(body);
    default: return labelled(body, field);
  }
}

/** "field: value" / "field - value" anywhere in the text. */
function labelled(body: string, field: string): string | undefined {
  const label = field.replace(/_/g, '[ _]?');
  return new RegExp(`\\b${label}\\s*[:=-]\\s*([^,\\n]+)`, 'i').exec(body)?.[1].trim();
}

/** Text with phone numbers, emails, money and dates blanked out, so their digits are not read as counts. */
function withoutNumbersThatAreNotCounts(body: string): string {
  return body
    .replace(new RegExp(PHONE.source, 'g'), ' ')
    .replace(new RegExp(EMAIL.source, 'g'), ' ')
    .replace(MONEY, ' ')
    .replace(new RegExp(DATE_NUM.source, 'g'), ' ')
    .replace(/\b(19|20)\d{2}\b/g, ' '); // years
}

function words(text: string): string[] {
  return text.split(/[^\p{L}\p{N}-]+/u).filter(Boolean);
}

function findQuantity(body: string, catalog: CatalogItem[]): string | undefined {
  const clean = withoutNumbersThatAreNotCounts(body);
  const digit = /(?<![\w.])(\d{1,3})(?![\d.])/.exec(clean);
  if (digit && Number(digit[1]) > 0) return digit[1];
  const ws = words(clean.toLowerCase());
  for (let i = 0; i < ws.length; i++) {
    const n = numberWord(ws[i]);
    if (n === undefined) continue;
    const next = ws[i + 1];
    if (!next || STOP.has(next) || VERBS_BEFORE_DO.has(ws[i - 1] ?? '')) continue;
    if (ws[i] === 'do' && !isProductWord(next, catalog)) continue; // English "do" vs Hindi "two"
    return String(n);
  }
  return undefined;
}

function isProductWord(word: string, catalog: CatalogItem[]): boolean {
  return matchProducts(word, catalog).length > 0 || !STOP.has(word);
}

/**
 * The product phrase as written in the message ("black tshirt", "hoodies"),
 * so questions read naturally. The catalogue step maps it to a SKU later.
 */
function findProduct(body: string, catalog: CatalogItem[]): string | undefined {
  const original = words(body);
  const matches = matchProducts(body, catalog);
  if (matches.length) {
    const tokens = new Set(matches.slice(0, 3).flatMap((m) => [m.item.name, ...m.item.aliases].flatMap(productTokens)));
    const hit = original.map((w) => productTokens(w).some((t) => tokens.has(t)));
    const first = hit.indexOf(true);
    const last = hit.lastIndexOf(true);
    if (first >= 0 && last - first < 4) return original.slice(first, last + 1).join(' ');
  }
  // Not in the catalogue: take the noun right after the count ("2 kurta chahiye" → "kurta").
  const clean = words(withoutNumbersThatAreNotCounts(body));
  for (let i = 0; i < clean.length - 1; i++) {
    const isCount = /^\d{1,3}$/.test(clean[i]) || (numberWord(clean[i]) !== undefined && clean[i].toLowerCase() !== 'do');
    if (!isCount) continue;
    const phrase: string[] = [];
    for (let j = i + 1; j < clean.length && phrase.length < 2; j++) {
      if (STOP.has(clean[j].toLowerCase()) || /^\d/.test(clean[j])) break;
      phrase.push(clean[j]);
    }
    if (phrase.length) return phrase.join(' ');
  }
  return undefined;
}

const NAME = "[A-Z][a-z]+(?:[ ][A-Z][a-z]+){0,2}";

function findName(body: string, sender: string | undefined): string | undefined {
  const patterns = [
    new RegExp(`\\b(?:[Nn]ame|[Nn]aam)\\s*(?:is|hai|:|-)?\\s*(${NAME})`),
    new RegExp(`\\b(?:[Ii] am|[Ii]'m|[Tt]his is|[Mm]ain|[Mm]era naam)\\s+(${NAME})`),
    new RegExp(`(${NAME})\\s+here\\b`),
    new RegExp(`(${NAME}),?\\s*(?:\\+?91[\\s-]?)?[6-9]\\d{4}[\\s-]?\\d{5}`),
  ];
  for (const p of patterns) {
    const m = p.exec(body);
    if (m && !/^(Hi|Hello|Hey|Please|Thanks)\b/.test(m[1])) return m[1].replace(/\s+(?:Here|From)$/, '');
  }
  if (sender && !PHONE.test(sender) && /[A-Za-z]/.test(sender)) return sender;
  return undefined;
}

function findCollege(body: string): string | undefined {
  const labelledCollege = /\b(?:college|university|institute)\s*[:-]\s*([^,.\n]+)/i.exec(body);
  if (labelledCollege) return labelledCollege[1].trim();
  const from = /\bfrom\s+([A-Z][\w&']*(?:\s[A-Z][\w&']*){0,3})/.exec(body);
  if (from) return from[1].trim();
  return /\b((?:IIT|NIT|IIIT|VIT|BITS)\s+[A-Z][a-z]+)/.exec(body)?.[1];
}

function findAmount(body: string): string | undefined {
  const total = /\b(?:grand total|total|amount|net payable)\b[^\d\n]*(\d[\d,]*(?:\.\d+)?)/i.exec(body);
  if (total) return total[1];
  const money = body.match(MONEY);
  if (money?.length) return String(parseAmount(money[0]));
  return /paid\s+(\d[\d,]*(?:\.\d+)?)/i.exec(body)?.[1];
}

function findDate(body: string): string | undefined {
  const num = DATE_NUM.exec(body);
  if (num) {
    const year = num[3].length === 2 ? `20${num[3]}` : num[3];
    return `${num[1].padStart(2, '0')}/${num[2].padStart(2, '0')}/${year}`;
  }
  const w = DATE_WORDS.exec(body);
  if (w) return `${w[1].padStart(2, '0')}/${String(MONTHS.indexOf(w[2].toLowerCase().slice(0, 3)) + 1).padStart(2, '0')}/${w[3]}`;
  return undefined;
}

const NOT_MERCHANT = /receipt|invoice|bill|tax|date|total|amount|thank|paid via|gst|order/i;

function findMerchant(body: string): string | undefined {
  // "paid to SWIGGY on …", "You paid ₹1,180 to Office Mart on …"
  const paidTo = /\b(?:paid|payment)\s+(?:\S+\s+)?to\s+([A-Za-z][\w&.' -]*?)(?=\s+(?:on|via|for|using)\b|[.,\n]|$)/i.exec(body);
  if (paidTo) return titleCase(paidTo[1].trim());
  const line = body.split('\n').map((l) => l.trim()).find((l) => /[A-Za-z]{3}/.test(l) && !NOT_MERCHANT.test(l));
  return line ? titleCase(line) : undefined;
}

// ───────────── Classification ─────────────

const LABEL_KEYWORDS: Record<string, string[]> = {
  travel: ['uber', 'ola', 'rapido', 'taxi', 'cab', 'auto', 'metro', 'train', 'irctc', 'flight', 'bus', 'fuel', 'petrol', 'diesel', 'toll', 'parking', 'trip', 'fare'],
  food: ['swiggy', 'zomato', 'restaurant', 'cafe', 'café', 'food', 'lunch', 'dinner', 'breakfast', 'chai', 'tea', 'coffee', 'snacks', 'dhaba', 'pizza', 'biryani'],
  office: ['stationery', 'office', 'printer', 'paper', 'xerox', 'print', 'pen', 'staples', 'courier', 'internet', 'software', 'supplies'],
};

export function localClassify(text: string, labels: string[]): { label: string; confidence: number } {
  const t = text.toLowerCase();
  let best = { label: labels[0], score: 0 };
  for (const label of labels) {
    const keywords = [label.toLowerCase(), ...(LABEL_KEYWORDS[label.toLowerCase()] ?? [])];
    const score = keywords.filter((k) => t.includes(k)).length;
    if (score > best.score) best = { label, score };
  }
  return { label: best.label, confidence: best.score ? Math.min(0.95, 0.6 + 0.15 * best.score) : 0.3 };
}
