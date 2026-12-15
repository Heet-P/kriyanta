import { matchProducts } from '../../data/catalog';
import { useWorld } from '../../store/world';
import { fieldKind, firstName, plural } from '../fields';
import { type Connector, PermanentError, done, num, str } from './types';

/** Pure, local actions: validation, catalogue, arithmetic. */

export const validateRequired: Connector = async (inputs) => {
  const fields = (inputs.fields ?? {}) as Record<string, unknown>;
  const missing = Object.entries(fields)
    .filter(([, v]) => v === null || v === undefined || (typeof v === 'string' && !v.trim()))
    .map(([k]) => k);
  if (missing.length === 0) return done({ ok: true, missing: [] });

  const field = missing[0];
  const { question, options } = questionFor(field, fields, missing.length > 1);
  return { kind: 'needs_input', input: `fields.${field}`, question, options };
};

function questionFor(field: string, fields: Record<string, unknown>, moreMissing: boolean) {
  const nameField = Object.keys(fields).find((k) => fieldKind(k) === 'name');
  const who = firstName(nameField ? fields[nameField] : undefined);
  const productField = Object.keys(fields).find((k) => fieldKind(k) === 'product');
  const product = productField ? str(fields[productField]) : '';
  switch (fieldKind(field)) {
    case 'quantity':
      return { question: `How many ${plural(product || 'item')} did ${who ?? 'they'} order?`, options: ['1', '2', '3', '5'] };
    case 'product': {
      const lead = moreMissing ? "I couldn't find an order in this message. " : '';
      return {
        question: `${lead}Which item did ${who ?? 'they'} order?`,
        options: useWorld.getState().catalog.map((c) => c.name),
      };
    }
    case 'name':
      return { question: 'Who is this from? (their name)' };
    case 'email':
      return { question: `What is ${who ? `${who}'s` : 'their'} email address?` };
    case 'phone':
      return { question: `What is ${who ? `${who}'s` : 'their'} phone number?` };
    default:
      return { question: `What is the ${field.replace(/_/g, ' ')}?` };
  }
}

export const catalogLookup: Connector = async (inputs, ctx) => {
  const query = str(inputs.product).trim();
  const catalog = useWorld.getState().catalog;
  const options = catalog.map((c) => c.name);
  if (!query) return { kind: 'needs_input', input: 'product', question: 'Which item is this order for?', options };

  const exact = catalog.find((c) => c.name.toLowerCase() === query.toLowerCase());
  const matches = exact ? [{ item: exact, score: 1 }] : matchProducts(query, catalog);
  const [best, second] = matches;
  if (best && best.score >= 0.99 && !(second && second.score >= best.score)) {
    ctx.log(`"${query}" → ${best.item.name} (${best.item.sku}) at ₹${best.item.unit_price}`);
    return done({ unit_price: best.item.unit_price, sku: best.item.sku, matched_name: best.item.name });
  }
  if (best) {
    const top = matches.filter((m) => m.score >= best.score).map((m) => m.item.name);
    return { kind: 'needs_input', input: 'product', question: `Which one did they mean by "${query}"?`, options: top };
  }
  return {
    kind: 'needs_input',
    input: 'product',
    question: `I don't have "${query}" in the catalogue. Which item did they mean?`,
    options,
  };
};

export const multiply: Connector = async (inputs) => done({ result: round2(num(inputs.a, 'a') * num(inputs.b, 'b')) });

export const add: Connector = async (inputs) => {
  if (!Array.isArray(inputs.values)) throw new PermanentError('"values" must be a list of numbers');
  return done({ result: round2(inputs.values.reduce((sum: number, v, i) => sum + num(v, `values[${i}]`), 0)) });
};

function round2(n: number): number {
  return Math.round(n * 100) / 100;
}
