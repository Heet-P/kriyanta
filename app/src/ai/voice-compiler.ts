import { EVENT, EXPENSE_CATEGORIES } from '../data/world';
import type {
  CatalogItem, Clarification, InputValue, ScenarioId, Sheet, Step, VariableSpec, Workflow, WorkflowTrigger,
} from '../engine/types';
import { gateSteps } from './local-compiler';

/**
 * Teach by voice, on the device: a deterministic intent matcher for Hinglish
 * and English. It finds which steps were actually asked for ("price catalogue
 * se lo", "sheet mein daalo", "bill banao", "WhatsApp pe confirm karo") and
 * assembles only those, in dependency order. Every decision is explained by
 * quoting the words that caused it. No step is added that was not mentioned,
 * except what safety needs (extract + validate first; approval before sending).
 */

export interface VoiceFacts {
  shopName: string;
  catalog: CatalogItem[];
  sheets: Record<string, Sheet>;
  accountsEmail: string;
}

export interface VoiceCompileResult {
  workflow: Workflow;
  clarifications: Clarification[];
  reasoning: string[];
}

const SCENARIO_WORDS: Record<ScenarioId, RegExp> = {
  orders: /\border|customer|grahak|catalog|catalogue|price|daam|invoice|bill banao|t-?shirt|hoodie|maal\b/gi,
  expenses: /receipt|kharch|expense|reimburs|spent|petrol|fuel|travel|bill ki photo/gi,
  events: /registration|register|participant|\bevent|fest\b|attendee|college|calendar/gi,
};

/** Which of the three task families the sentence is about (orders on a tie). */
export function detectScenario(text: string): ScenarioId {
  let best: ScenarioId = 'orders';
  let bestScore = 0;
  for (const [scenario, re] of Object.entries(SCENARIO_WORDS) as [ScenarioId, RegExp][]) {
    const score = text.match(re)?.length ?? 0;
    if (score > bestScore) [best, bestScore] = [scenario, score];
  }
  return best;
}

const INTENT = {
  trigger: /order|aaye|aaya|aata|aate|message|msg|receipt|photo|registration|register|jab bhi|whenever|every time/i,
  price: /catalog|catalogue|price|daam|\bdam\b|rate|keemat|kimat/i,
  sheet: /sheet|excel|daalo|dalo|daal do|likho|likh do|\brecord|entry|note karo|save/i,
  invoice: /\bbill\b|invoice|challan/i,
  confirm: /confirm|whatsapp|reply|message|\bmsg\b|bhejo|bhej do|\bsend|batao|inform|e-?mail|\bmail/i,
  approval: /pooch|puch|ask me|check with me|approv|permission|mujhse|before sending/i,
  photo: /photo|receipt|scan|camera|\bpic/i,
  category: /categor|\btype\b|classify|travel|food|office|\bhead\b/i,
  email: /e-?mail|\bmail|reimburs|manager|accounts/i,
  draft: /draft/i,
  send: /bhejo|bhej do|bhejna|\bsend/i,
  duplicate: /duplicate|already|pehle se|dobara|twice|repeat|check/i,
  id: /\bid\b|registration (number|no)|reg\.? no|number do|unique/i,
  calendar: /calendar|invite|reminder/i,
} satisfies Record<string, RegExp>;

type Intent = keyof typeof INTENT;

export function compileVoiceLocal(text: string, scenario: ScenarioId, traceId: string, facts: VoiceFacts, now = Date.now()): VoiceCompileResult {
  return new VoiceBuilder(text, scenario, traceId, facts, now).build();
}

class VoiceBuilder {
  private readonly clauses: string[];
  private readonly steps: Step[] = [];
  private readonly variables: VariableSpec[] = [];
  private readonly constants: Record<string, string | number> = {};
  private readonly clarifications: Clarification[] = [];
  private readonly reasoning: string[] = [];
  private readonly guards: string[] = [];
  private readonly text: string;
  private readonly scenario: ScenarioId;
  private readonly traceId: string;
  private readonly facts: VoiceFacts;
  private readonly now: number;

  constructor(text: string, scenario: ScenarioId, traceId: string, facts: VoiceFacts, now: number) {
    this.text = text;
    this.scenario = scenario;
    this.traceId = traceId;
    this.facts = facts;
    this.now = now;
    this.clauses = text.split(/[,.;!?\n]+|\s(?:aur|and|then|phir|fir|uske baad|after that)\s/i).map((c) => c.trim()).filter(Boolean);
  }

  build(): VoiceCompileResult {
    this.say(`You said: "${this.text}"`);
    const trigger = this.scenario === 'expenses' ? this.expenses() : this.scenario === 'events' ? this.events() : this.orders();
    gateSteps(this.steps, ['validate', ...this.guards]);
    const workflow: Workflow = {
      id: `wf-${this.scenario}`,
      name: { orders: 'Process customer order', expenses: 'Log expense from receipt', events: 'Register participant' }[this.scenario],
      version: 1,
      scenario: this.scenario,
      trigger,
      constants: this.constants,
      variables: this.variables,
      steps: this.steps,
      createdAt: this.now,
      sourceTraceId: this.traceId,
    };
    return { workflow, clarifications: this.clarifications, reasoning: this.reasoning };
  }

  // ── orders ──

  private orders(): WorkflowTrigger {
    this.readMessage('order', { product: 'string', quantity: 'integer', customer: 'string', phone: 'phone' }, ['phone']);

    const invoice = this.heard('invoice');
    const priceSaid = this.heard('price');
    const priced = !!(priceSaid || invoice);
    if (priced) {
      this.step('lookup_price', 'catalog.lookup', 'Look up price in catalogue', { product: '{{extract.product}}' });
      this.step('calc_total', 'math.multiply', 'Total = quantity × unit_price', { a: '{{extract.quantity}}', b: '{{lookup_price.unit_price}}' });
      this.variable('unit_price', 'lookup', 'number', 'catalog.lookup(product)', priceSaid ? 0.9 : 0.7,
        priceSaid ? `"${priceSaid}" → the price is looked up in the catalogue every time.` : `An invoice needs a price, and you did not give one, so I take it from the catalogue.`);
      this.variable('total', 'derived', 'number', 'quantity × unit_price', 0.95, 'Total is quantity × unit price, computed each time.');
      this.say(priceSaid ? `"${priceSaid}" → catalogue lookup for the price, then total = quantity × price.` : 'A bill needs a price → I look it up in the catalogue and compute the total.');
    }
    const product = priced ? '{{lookup_price.matched_name}}' : '{{extract.product}}';

    const sheetSaid = this.heard('sheet');
    if (sheetSaid) {
      this.appendRow('Orders', sheetSaid, {
        customer: '{{extract.customer}}', product, qty: '{{extract.quantity}}', quantity: '{{extract.quantity}}',
        ...(priced ? { unit_price: '{{lookup_price.unit_price}}', price: '{{lookup_price.unit_price}}', total: '{{calc_total.result}}' } : {}),
      });
    }

    if (invoice) {
      this.step('gen_invoice_no', 'id.generate', 'New invoice number (INV-…)', { prefix: 'INV-', digits: 4, start: 1 });
      this.shopConstant();
      this.step('make_invoice', 'invoice.generate', 'Generate invoice PDF', {
        invoice_no: '{{gen_invoice_no.id}}', customer: '{{extract.customer}}',
        items: [{ name: product, qty: '{{extract.quantity}}', unit_price: '{{lookup_price.unit_price}}' }],
        total: '{{calc_total.result}}', shop: '{{const.shop_name}}',
      });
      this.variable('invoice_no', 'generated', 'string', 'id.generate("INV-")', 0.9, `"${invoice}" → every order gets the next invoice number (INV-0001, INV-0002, …).`);
      this.say(`"${invoice}" → a numbered PDF invoice for every order.`);
    }

    const confirm = this.heard('confirm');
    if (confirm) {
      this.shopConstant();
      const text = `Thank you {{extract.customer}}! Your order of {{extract.quantity}} x ${product} is confirmed.`
        + (priced ? ' Total: ₹{{calc_total.result}}.' : '')
        + (invoice ? ' Invoice {{gen_invoice_no.id}}.' : '')
        + ' - {{const.shop_name}}';
      this.message(confirm, 'whatsapp', '{{extract.phone}}', text);
    }
    return { type: 'shared_message', description: 'A WhatsApp order shared to Kriyanta' };
  }

  // ── expenses ──

  private expenses(): WorkflowTrigger {
    const photo = this.heard('photo');
    this.step('read_photo', 'ocr.read', 'Read receipt (on-device OCR)', { image_ref: '{{trigger.image_ref}}' });
    this.say(photo ? `"${photo}" → I read the receipt with on-device OCR; the photo never leaves the phone.` : 'It starts from a receipt photo or payment SMS, read on the device.');
    this.extract('{{read_photo.text}}', 'Extract receipt details', { merchant: 'string', amount: 'number', date: 'date' }, []);

    const category = this.heard('category');
    if (category) {
      this.step('classify_category', 'text.classify', 'Classify category', { text: '{{read_photo.text}}', labels: EXPENSE_CATEGORIES });
      this.variable('category', 'derived', 'string', `classify(${EXPENSE_CATEGORIES.join(' / ')})`, 0.8, `"${category}" → each receipt is classified as ${EXPENSE_CATEGORIES.join(', ')}.`);
      this.say(`"${category}" → classify each receipt as ${EXPENSE_CATEGORIES.join(' / ')}.`);
    }

    const sheetSaid = this.heard('sheet');
    if (sheetSaid) {
      this.appendRow('Expenses', sheetSaid, {
        date: '{{extract.date}}', merchant: '{{extract.merchant}}', amount: '{{extract.amount}}',
        ...(category ? { category: '{{classify_category.label}}' } : {}),
      });
    }

    const email = this.heard('email');
    if (email) {
      this.constants.recipient_email = this.facts.accountsEmail;
      this.variable('recipient_email', 'constant', 'email', 'fixed value', 0.6,
        `"${email}": I used ${this.facts.accountsEmail}. Tell me if it should go somewhere else.`, this.facts.accountsEmail);
      this.clarifications.push({
        id: 'clar-recipient_email',
        question: `Which email address should get the reimbursement ${this.heard('draft') && !this.heard('send') ? 'draft' : 'email'}?`,
        options: [this.facts.accountsEmail],
        field: 'recipient_email',
      });
      const text = 'Hi, please reimburse ₹{{extract.amount}} paid to {{extract.merchant}} on {{extract.date}}'
        + (category ? ' ({{classify_category.label}})' : '') + '. Receipt attached.';
      this.message(email, 'email', '{{const.recipient_email}}', text);
    }
    return { type: 'photo', description: 'A receipt photo (or a shared payment SMS)' };
  }

  // ── events ──

  private events(): WorkflowTrigger {
    this.readMessage('registration', { name: 'string', email: 'email', college: 'string' }, []);

    const dup = this.heard('duplicate');
    if (dup) {
      this.step('check_duplicate', 'sheet.find_duplicate', 'Already in Participants?',
        { sheet: 'Participants', column: 'Email', value: '{{extract.email}}', on_duplicate: 'stop' });
      this.guards.push('check_duplicate');
      this.say(`"${dup}" → if the email is already in Participants, I stop before adding anything.`);
    }

    const id = this.heard('id');
    if (id) {
      this.step('gen_participant_id', 'id.generate', 'New ID (KRY-EVT-…)', { prefix: 'KRY-EVT-', digits: 3, start: 1 });
      this.variable('participant_id', 'generated', 'string', 'id.generate("KRY-EVT-")', 0.85, `"${id}" → each participant gets the next ID (KRY-EVT-001, …).`);
      this.say(`"${id}" → a running participant ID.`);
    }

    const sheetSaid = this.heard('sheet');
    if (sheetSaid) {
      this.appendRow('Participants', sheetSaid, {
        ...(id ? { id: '{{gen_participant_id.id}}' } : {}), name: '{{extract.name}}', email: '{{extract.email}}', college: '{{extract.college}}',
      });
    }

    const confirm = this.heard('confirm');
    if (confirm) {
      const text = `Hi {{extract.name}}, you are registered for TechFest 2026!${id ? ' Your ID is {{gen_participant_id.id}}.' : ''} Orientation: 20 Dec 2026, ${EVENT.time}.`;
      this.message(confirm, 'email', '{{extract.email}}', text);
    }

    const calendar = this.heard('calendar');
    if (calendar) {
      this.constants.event_title = EVENT.title;
      this.constants.event_date = EVENT.date;
      this.variable('event_title', 'constant', 'string', 'fixed value', 0.7, `The event you run: ${EVENT.title}.`, EVENT.title);
      this.step('create_event', 'calendar.create_event', 'Add to calendar',
        { title: '{{const.event_title}}', date: '{{const.event_date}}', attendee: '{{extract.email}}' });
      this.say(`"${calendar}" → a calendar invite for every participant.`);
    }
    return { type: 'shared_message', description: 'A registration message shared to Kriyanta' };
  }

  // ── shared pieces ──

  private readMessage(what: string, schema: Record<string, string>, optional: string[]) {
    const said = this.heard('trigger');
    this.say(said ? `"${said}" → it starts when a ${what} message is shared to Kriyanta.` : `It starts when a ${what} message is shared to Kriyanta.`);
    this.extract('{{trigger.message}}', 'Extract details from message', schema, optional);
  }

  private extract(text: string, title: string, schema: Record<string, string>, optional: string[]) {
    this.step('extract', 'ai.extract', title, { text, schema });
    const fields: Record<string, InputValue> = {};
    for (const [name, type] of Object.entries(schema)) {
      this.variable(name, 'input', type as VariableSpec['type'], 'incoming message', 0.85,
        `Every ${this.scenario === 'expenses' ? 'receipt' : 'message'} has its own ${name.replace(/_/g, ' ')}, so it is read fresh each time.`);
      if (!optional.includes(name)) fields[name] = `{{extract.${name}}}`;
    }
    this.step('validate', 'validate.required', 'Check nothing is missing', { fields }, ['extract']);
    this.say(`I read ${Object.keys(schema).join(', ')}; if ${Object.keys(fields).join(', ')} is missing I ask you instead of guessing.`);
  }

  /** Row for a sheet: the sheet's real columns, each filled from the value whose name matches it. */
  private appendRow(defaultSheet: string, said: string, values: Record<string, string>) {
    const named = Object.keys(this.facts.sheets).find((n) => new RegExp(`\\b${n}\\b`, 'i').test(this.text));
    const sheet = named ?? defaultSheet;
    const columns = this.facts.sheets[sheet]?.columns ?? Object.keys(values);
    const row: Record<string, InputValue> = {};
    for (const col of columns) {
      const key = col.toLowerCase().replace(/[^a-z]+/g, '_').replace(/^_|_$/g, '');
      if (values[key]) row[col] = values[key];
    }
    this.step(`append_${sheet.toLowerCase()}`, 'sheet.append_row', `Add row to ${sheet} sheet`, { sheet, row });
    this.say(`"${said}" → each run adds a row to ${sheet}: ${Object.keys(row).join(', ')}.`);
    if (!named) {
      this.clarifications.push({
        id: 'clar-sheet',
        question: `You said "${said}". Which sheet should I add each one to?`,
        options: [sheet, ...Object.keys(this.facts.sheets).filter((n) => n !== sheet)],
        field: 'sheet',
      });
    }
  }

  private message(said: string, channel: 'whatsapp' | 'email', to: string, text: string) {
    this.step('prepare_message', 'message.prepare', `Draft ${channel === 'email' ? 'email' : 'WhatsApp'} message`, { to, text, channel });
    this.variable('reply', 'template', 'string', 'template', 0.8, `"${said}" → a message built from this run's values.`, text);
    const draftOnly = this.heard('draft') && !this.heard('send');
    if (draftOnly) {
      this.say(`"${said}" → I only draft it; nothing is sent.`);
      return;
    }
    const writes = this.steps.filter((s) => s.action === 'sheet.append_row' || s.action === 'invoice.generate').map((s) => s.id);
    this.step('send_message', 'message.send', channel === 'email' ? 'Send email' : 'Send confirmation', { draft_ref: '{{prepare_message.draft_ref}}' }, writes, true);
    const ask = this.heard('approval');
    this.say(ask
      ? `"${ask}" → I wait for your approval before sending (I always do for anything that leaves the phone).`
      : `"${said}" → sending leaves the phone, so I always ask for your approval first.`);
  }

  private shopConstant() {
    if ('shop_name' in this.constants) return;
    this.constants.shop_name = this.facts.shopName;
    this.variable('shop_name', 'constant', 'string', 'fixed value', 0.95, 'Your shop name, the same every time.', this.facts.shopName);
  }

  private step(id: string, action: Step['action'], title: string, inputs: Record<string, InputValue>, depends_on: string[] = [], approval = false) {
    const step: Step = { id, action, title, inputs, depends_on: [...depends_on] };
    if (approval) step.requires_approval = true;
    this.steps.push(step);
  }

  private variable(name: string, kind: VariableSpec['kind'], type: VariableSpec['type'], source: string, confidence: number, rationale: string, demonstratedValue = '') {
    this.variables.push({ name, kind, type, demonstratedValue, source, confidence, rationale });
  }

  /** The spoken clause that expressed an intent, quoted back in the reasoning. */
  private heard(intent: Intent): string | undefined {
    return this.clauses.find((c) => INTENT[intent].test(c));
  }

  private say(line: string) {
    this.reasoning.push(line);
  }
}
