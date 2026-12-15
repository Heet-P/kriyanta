/* Splits a chat message into tappable phrases: names, phone numbers, quantities
   and product phrases become single chips, so teaching is one tap per value. */
import type { CatalogItem } from '../lib/api';

export interface Seg { text: string; chip: boolean }

const COLOURS = ['blue', 'black', 'white', 'red', 'green', 'grey', 'gray', 'kaali', 'kala', 'kaala', 'neeli', 'neela', 'safed', 'denim'];
const GREETINGS = new Set(['hi', 'hello', 'hey', 'namaste', 'please', 'thanks', 'name', 'ignore', 'need', 'i', 'my']);

export function segment(text: string, catalog: CatalogItem[], forced: string[] = []): Seg[] {
  const products = new Set<string>();
  for (const c of catalog) {
    for (const w of [c.name, ...(c.aliases ?? [])]) {
      const last = w.toLowerCase().split(/\s+/).pop();
      if (last) { products.add(last); products.add(last + 's'); products.add(last.replace(/-/g, '')); products.add(last.replace(/-/g, '') + 's'); }
    }
  }
  ['tshirt', 'tshirts', 't-shirt', 't-shirts', 'tee', 'tees', 'hoodie', 'hoodies', 'cap', 'caps', 'jacket', 'jackets', 'kurta', 'kurtas'].forEach((p) => products.add(p));

  // 1. mark forced phrases and phone numbers as protected spans
  type Span = { start: number; end: number };
  const spans: Span[] = [];
  const addSpan = (start: number, end: number) => {
    if (spans.some((s) => start < s.end && end > s.start)) return;
    spans.push({ start, end });
  };
  for (const f of [...forced].sort((a, b) => b.length - a.length)) {
    if (!f) continue;
    const i = text.toLowerCase().indexOf(f.toLowerCase());
    if (i >= 0) addSpan(i, i + f.length);
  }
  const phoneRe = /(\+91[\s-]?)?[6-9]\d{4}[\s-]?\d{5}/g;
  for (const m of text.matchAll(phoneRe)) addSpan(m.index!, m.index! + m[0].length);
  const emailRe = /[\w.+-]+@[\w-]+\.[\w.]+/g;
  for (const m of text.matchAll(emailRe)) addSpan(m.index!, m.index! + m[0].length);
  const moneyRe = /₹\s?\d[\d,]*(\.\d+)?/g;
  for (const m of text.matchAll(moneyRe)) addSpan(m.index!, m.index! + m[0].length);

  // 2. tokenise the rest
  const words: { t: string; start: number; end: number }[] = [];
  for (const m of text.matchAll(/[^\s]+/g)) {
    const start = m.index!;
    const end = start + m[0].length;
    if (spans.some((s) => start < s.end && end > s.start)) continue;
    words.push({ t: m[0], start, end });
  }
  const clean = (w: string) => w.replace(/^[^\p{L}\p{N}₹+]+|[^\p{L}\p{N}]+$/gu, '');
  for (let i = 0; i < words.length; i++) {
    const w = clean(words[i].t);
    const lw = w.toLowerCase();
    // colour + product
    if (COLOURS.includes(lw) && words[i + 1] && products.has(clean(words[i + 1].t).toLowerCase())) {
      const nxt = words[i + 1];
      const nc = clean(nxt.t);
      addSpan(words[i].start + words[i].t.indexOf(w), nxt.start + nxt.t.indexOf(nc) + nc.length);
      i++;
      continue;
    }
    if (products.has(lw)) { const off = words[i].t.indexOf(w); addSpan(words[i].start + off, words[i].start + off + w.length); continue; }
    // capitalised name run of 2+ words
    if (/^\p{Lu}\p{Ll}+$/u.test(w) && !GREETINGS.has(lw)) {
      let j = i;
      while (j + 1 < words.length && /^\p{Lu}\p{Ll}+$/u.test(clean(words[j + 1].t)) && !GREETINGS.has(clean(words[j + 1].t).toLowerCase()) && !/[,.:;!?]$/.test(words[j].t)) j++;
      if (j > i) {
        const off = words[i].t.indexOf(w);
        const lastClean = clean(words[j].t);
        addSpan(words[i].start + off, words[j].start + words[j].t.indexOf(lastClean) + lastClean.length);
        i = j;
        continue;
      }
    }
    if (/^\d+$/.test(w)) { const off = words[i].t.indexOf(w); addSpan(words[i].start + off, words[i].start + off + w.length); continue; }
    // any other word is still tappable on its own
    if (w.length > 1 && !GREETINGS.has(lw)) { const off = words[i].t.indexOf(w); addSpan(words[i].start + off, words[i].start + off + w.length); }
  }

  // 3. assemble
  spans.sort((a, b) => a.start - b.start);
  const out: Seg[] = [];
  let at = 0;
  for (const s of spans) {
    if (s.start > at) out.push({ text: text.slice(at, s.start), chip: false });
    out.push({ text: text.slice(s.start, s.end), chip: true });
    at = s.end;
  }
  if (at < text.length) out.push({ text: text.slice(at), chip: false });
  return out;
}
