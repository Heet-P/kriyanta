import type { CatalogItem } from '../engine/types';

/** The shop that owns this phone. A constant in every workflow. */
export const SHOP = {
  name: 'Sharma Fashion House',
  phone: '+91 98111 22334',
  email: 'orders@sharmafashion.in',
  accountsEmail: 'accounts@sharmafashion.in',
} as const;

export const CATALOG: CatalogItem[] = [
  { sku: 'TS-BLU', name: 'Blue T-shirt', aliases: ['blue tee', 'neeli tshirt', 'neela tshirt', 'blue tshirt'], unit_price: 499 },
  { sku: 'TS-BLK', name: 'Black T-shirt', aliases: ['black tee', 'kaali tshirt', 'kala tshirt', 'black tshirt'], unit_price: 499 },
  { sku: 'TS-WHT', name: 'White T-shirt', aliases: ['white tee', 'safed tshirt', 'white tshirt'], unit_price: 449 },
  { sku: 'HD-001', name: 'Hoodie', aliases: ['hoodies', 'hoody', 'sweatshirt'], unit_price: 899 },
  { sku: 'JK-DNM', name: 'Denim Jacket', aliases: ['jacket', 'jean jacket', 'denim'], unit_price: 1499 },
  { sku: 'CP-001', name: 'Cap', aliases: ['caps', 'topi', 'hat'], unit_price: 299 },
];

// ───────────── Product matching (shared by the catalogue connector and the local extractor) ─────────────

/** Word-level synonyms: Hinglish colours and the many spellings of "T-shirt". */
const WORD_SYNONYMS: Record<string, string> = {
  kaali: 'black', kaala: 'black', kali: 'black', kala: 'black', kaale: 'black',
  neeli: 'blue', neela: 'blue', nili: 'blue', nila: 'blue', neele: 'blue',
  safed: 'white', safaid: 'white',
  tee: 'tshirt', tees: 'tshirt', tshirt: 'tshirt', tshirts: 'tshirt', shirt: 'tshirt', shirts: 'tshirt',
  hoodies: 'hoodie', hoody: 'hoodie', sweatshirt: 'hoodie', sweatshirts: 'hoodie',
  jackets: 'jacket', caps: 'cap', topi: 'cap', hats: 'cap', hat: 'cap',
};

/** Lowercase, join "t shirt"/"t-shirt", map synonyms. Returns the canonical tokens. */
export function productTokens(text: string): string[] {
  const cleaned = text
    .toLowerCase()
    .replace(/t[\s-]?shirts?/g, 'tshirt')
    .replace(/[^a-z\p{Script=Devanagari}\s]/gu, ' ');
  return cleaned
    .split(/\s+/)
    .filter(Boolean)
    .map((w) => WORD_SYNONYMS[w] ?? w);
}

/** Tokens that name a kind of product. A match must agree on the kind. */
const KIND_TOKENS = new Set(['tshirt', 'hoodie', 'jacket', 'cap']);

export interface ProductMatch {
  item: CatalogItem;
  score: number;
}

/**
 * Fuzzy match free text against the catalogue. Returns every item whose
 * product kind appears in the text, best first. Score = share of the item's
 * name tokens present in the text (colour + kind for T-shirts).
 */
export function matchProducts(text: string, catalog: CatalogItem[]): ProductMatch[] {
  const words = new Set(productTokens(text));
  const matches: ProductMatch[] = [];
  for (const item of catalog) {
    const candidates = [item.name, ...item.aliases].map(productTokens);
    let best = 0;
    for (const tokens of candidates) {
      const kind = tokens.find((t) => KIND_TOKENS.has(t));
      if (kind && !words.has(kind)) continue;
      const hits = tokens.filter((t) => words.has(t)).length;
      best = Math.max(best, hits / tokens.length);
    }
    if (best > 0) matches.push({ item, score: best });
  }
  return matches.sort((a, b) => b.score - a.score);
}

/** The single unambiguous match, or undefined if none / several equally good. */
export function matchProduct(text: string, catalog: CatalogItem[]): CatalogItem | undefined {
  const [first, second] = matchProducts(text, catalog);
  if (!first || first.score < 0.99) return undefined;
  if (second && second.score >= first.score) return undefined;
  return first.item;
}
