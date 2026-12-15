import { matchProduct } from '../data/catalog';
import { fieldKind } from '../engine/fields';
import { dependencies } from '../engine/schedule';
import type {
  CatalogItem, Clarification, DemoEvent, DemoTrace, InputValue, Step, VariableSpec, Workflow, WorkflowTrigger,
} from '../engine/types';

/**
 * The on-device compiler: a deterministic generalizer over one demonstration.
 *
 * It does not replay clicks. For every value the user moved around it asks
 * "where could this value have come from?" and picks the simplest explanation:
 *
 *   in the trigger message / photo         → input      (extracted each run)
 *   returned by a catalogue search         → lookup     (catalog.lookup)
 *   an ID like INV-0001                    → generated  (id.generate)
 *   a × b or a + b of known values         → derived    (math.multiply / math.add)
 *   picked from a closed set of options    → derived    (text.classify)
 *   none of the above                      → constant
 *   a composed message                     → template   (values replaced by {{refs}})
 *
 * Where one example cannot settle the question (is ₹499 fixed?) it asks.
 */

export interface CompileFacts {
  shopName: string;
  catalog: CatalogItem[];
}

export interface LocalCompileResult {
  workflow: Workflow;
  clarifications: Clarification[];
  reasoning: string[];
}

interface Slot {
  group: 'sheet' | 'invoice' | 'calendar' | 'other';
  sheet?: string;
  label: string;
  value: string;
  options?: string[];
  computedFrom?: string;
}

interface Binding {
  value: string;
  ref: string;
  name: string;
  match: 'loose' | 'exact'; // loose: numbers by value, products by catalogue item
}

const ID_LIKE = /^([A-Z][A-Z0-9]*(?:-[A-Z0-9]+)*-)(\d{2,})$/;
const EMAIL = /^[\w.+-]+@[\w-]+(\.[\w-]+)+$/;
const PHONE = /^(\+?91[\s-]?)?[6-9]\d{4}[\s-]?\d{5}$/;
const DATE = /^\d{1,2}[/.-]\d{1,2}[/.-]\d{2,4}$|^\d{4}-\d{2}-\d{2}$/;
const NUMBER = /^[₹\s]*(\d[\d,]*(?:\.\d+)?)$/;

export function compileLocal(trace: DemoTrace, facts: CompileFacts, now = Date.now()): LocalCompileResult {
  return new Generalizer(trace, facts, now).compile();
}

class Generalizer {
  private readonly reasoning: string[] = [];
  private readonly steps: Step[] = [];
  private readonly inputs: { spec: VariableSpec; ref: string }[] = [];
  private readonly others: VariableSpec[] = [];
  private readonly bindings: Binding[] = [];
  private readonly constants: Record<string, string | number> = {};
  private readonly clarifications: Clarification[] = [];
  private readonly guards: string[] = [];
  private readonly trace: DemoTrace;
  private readonly facts: CompileFacts;
  private readonly now: number;
  private triggerText = '';
  private textRef = '';

  constructor(trace: DemoTrace, facts: CompileFacts, now: number) {
    this.trace = trace;
    this.facts = facts;
    this.now = now;
  }

  compile(): LocalCompileResult {
    const events = this.trace.events;
    const narration = this.trace.narration.trim();
    if (narration) this.say(`You said: "${narration}"`);

    const trigger = this.detectTrigger(events);
    const slots = collectSlots(events);
    this.findInputs(events, slots);
    this.addExtractAndValidate();
    this.findLookups(events, slots, narration);
    this.findGenerated(events, slots);
    this.findDerived(events, slots);
    this.findClassifications(slots);
    this.findConstants(slots);
    this.buildSheetSteps(slots);
    this.buildInvoiceStep(events, slots);
    this.buildMessageSteps(events);
    this.buildCalendarStep(slots);
    this.gateAfterValidation();

    const workflow: Workflow = {
      id: `wf-${this.trace.scenario}`,
      name: this.workflowName(),
      version: 1,
      scenario: this.trace.scenario,
      trigger,
      constants: this.constants,
      variables: [...this.inputs.map((i) => i.spec), ...this.others],
      steps: this.steps,
      createdAt: this.now,
      sourceTraceId: this.trace.id,
    };
    return { workflow, clarifications: this.clarifications, reasoning: this.reasoning };
  }

  // ── 1. trigger ──

  private detectTrigger(events: DemoEvent[]): WorkflowTrigger {
    const photo = events.find((e) => e.type === 'capture_photo');
    const msg = events.find((e) => e.type === 'read_message');
    if (photo) {
      this.triggerText = photo.context ?? '';
      this.addStep('read_photo', 'ocr.read', 'Read receipt (on-device OCR)', { image_ref: '{{trigger.image_ref}}' });
      this.textRef = '{{read_photo.text}}';
      this.say('It starts from a photo. I read it with on-device OCR, so the image never leaves the phone.');
      return { type: 'photo', description: 'A receipt photo (or a shared payment SMS)' };
    }
    if (msg) {
      this.triggerText = [msg.value ?? '', msg.context ?? ''].join('\n');
      this.textRef = '{{trigger.message}}';
      this.say(`It starts from a WhatsApp message${msg.context ? ` (yours came from ${msg.context})` : ''}.`);
      return { type: 'shared_message', description: 'A WhatsApp message shared to Kriyanta' };
    }
    throw new Error('This demonstration has no message or photo to start from. Open a chat or take a photo first.');
  }

  // ── 2. inputs: values that came from the trigger ──

  private findInputs(events: DemoEvent[], slots: Slot[]) {
    const selected = events.filter((e) => e.type === 'select_text' && e.value).map((e) => e.value!.trim());
    const recipients = events.filter((e) => e.type === 'compose_message').map((e) => recipientOf(e).to);
    const candidates = [...selected, ...slots.map((s) => s.value), ...recipients, ...this.attendees(slots)];

    for (const value of candidates) {
      if (!value || ID_LIKE.test(value) || !this.inTrigger(value)) continue;
      if (this.inputs.some((i) => this.sameValue(i.spec.demonstratedValue, value))) continue;
      const wasSelected = selected.includes(value);
      const slot = slots.find((s) => this.sameValue(s.value, value));
      const name = this.uniqueName(slot ? nameFromLabel(slot.label) : nameFromShape(value, this.facts.catalog));
      const type = typeFor(value, name);
      const exact = norm(this.triggerText).includes(norm(value));
      const spec: VariableSpec = {
        name,
        kind: 'input',
        type,
        demonstratedValue: value,
        source: this.textRef === '{{read_photo.text}}' ? 'receipt text (OCR)' : 'incoming message',
        confidence: exact ? (wasSelected ? 0.97 : 0.9) : 0.85,
        rationale: `"${value}" is in the ${this.textRef.includes('photo') ? 'receipt' : 'message'}${wasSelected ? ' (you tapped it)' : ''}, so it changes every time.`,
      };
      this.inputs.push({ spec, ref: `{{extract.${name}}}` });
      this.bindings.push({ value, ref: `{{extract.${name}}}`, name, match: 'loose' });
      this.say(`"${value}" comes from the ${this.textRef.includes('photo') ? 'receipt' : 'message'} → input {{${name}}} (${type}).`);
    }
    if (!this.inputs.length) {
      throw new Error('I could not find any value from the message or photo in what you did. Tap the words you use (name, quantity…) while teaching.');
    }
  }

  private attendees(slots: Slot[]): string[] {
    return slots.filter((s) => s.group === 'calendar').map((s) => s.value);
  }

  private addExtractAndValidate() {
    const schema: Record<string, string> = {};
    for (const i of this.inputs) schema[i.spec.name] = i.spec.type;
    this.addStep('extract', 'ai.extract', this.textRef.includes('photo') ? 'Extract receipt details' : 'Extract details from message',
      { text: this.textRef, schema });

    // Ask for what is missing instead of guessing. Phone is optional: a WhatsApp draft can pick the contact.
    const priority = (n: string) => ({ product: 0, quantity: 1 } as Record<string, number>)[fieldKind(n)] ?? 2;
    const required = this.inputs
      .map((i) => i.spec.name)
      .filter((n) => fieldKind(n) !== 'phone')
      .sort((a, b) => priority(a) - priority(b));
    const fields: Record<string, InputValue> = {};
    for (const n of required) fields[n] = `{{extract.${n}}}`;
    this.addStep('validate', 'validate.required', 'Check nothing is missing', { fields }, ['extract']);
    this.say(`Before anything is written I check ${required.join(', ')} are present; if not, I ask you instead of guessing.`);
  }

  // ── 3. lookups: catalogue search, duplicate check ──

  private findLookups(events: DemoEvent[], slots: Slot[], narration: string) {
    for (const e of events.filter((x) => x.type === 'lookup' && x.value)) {
      const target = e.target ?? '';
      if (target.startsWith('sheet.search:')) {
        const [sheet, column] = target.slice('sheet.search:'.length).split('.');
        const input = this.inputs.find((i) => this.sameValue(i.spec.demonstratedValue, e.value!));
        if (!sheet || !column || !input) continue;
        this.addStep('check_duplicate', 'sheet.find_duplicate', `Already in ${sheet}?`,
          { sheet, column, value: input.ref, on_duplicate: 'stop' });
        this.guards.push('check_duplicate');
        this.say(`You searched ${sheet} for the ${input.spec.name} first → I stop if it is already there, so nothing is added twice.`);
        continue;
      }

      // Catalogue search
      if (this.steps.some((s) => s.id === 'lookup_price')) continue;
      const item = parseItem(e.context) ?? matchProduct(e.value!, this.facts.catalog);
      const input = this.inputs.find((i) => this.sameValue(i.spec.demonstratedValue, e.value!))
        ?? this.inputs.find((i) => fieldKind(i.spec.name) === 'product');
      if (item && input) this.addCatalogLookup(input, item, slots, narration, `what the catalogue returned when you searched "${e.value}"`);
    }

    // No search, but a typed price equals the catalogue price of the product in the message: same explanation.
    if (this.steps.some((s) => s.id === 'lookup_price')) return;
    for (const input of this.inputs) {
      const item = matchProduct(input.spec.demonstratedValue, this.facts.catalog);
      if (item && slots.some((s) => numberOf(s.value) === item.unit_price && !this.bound(s.value))) {
        this.addCatalogLookup(input, item, slots, narration, `the catalogue price of ${item.name}`);
        return;
      }
    }
  }

  private addCatalogLookup(input: { spec: VariableSpec; ref: string }, item: CatalogItem, slots: Slot[], narration: string, evidence: string) {
    const priceSlot = slots.find((s) => numberOf(s.value) === item.unit_price);
    const name = this.uniqueName(priceSlot ? nameFromLabel(priceSlot.label) : 'unit_price');
    const saidCatalogue = /catalog|catalogue|price list|rate list|daam|rate card/i.test(narration);
    const searched = evidence.includes('searched');
    this.addStep('lookup_price', 'catalog.lookup', 'Look up price in catalogue', { product: input.ref });
    this.bindings.push(
      { value: item.name, ref: '{{lookup_price.matched_name}}', name: input.spec.name, match: 'exact' },
      { value: String(item.unit_price), ref: `{{lookup_price.unit_price}}`, name, match: 'loose' },
    );
    this.others.push({
      name, kind: 'lookup', type: 'number', demonstratedValue: `₹${item.unit_price}`,
      source: `catalog.lookup(${input.spec.name})`,
      confidence: Math.min(0.95, (searched ? 0.8 : 0.7) + (saidCatalogue ? 0.12 : 0)),
      rationale: `₹${item.unit_price} is ${evidence}${saidCatalogue ? ', and you said to take the price from the catalogue' : ''}.`,
    });
    this.say(`₹${item.unit_price} is ${evidence} → lookup {{${name}}} = catalogue price of {{${input.spec.name}}}.`);
    if (saidCatalogue) this.say('Your narration mentions the catalogue, so I look the price up every time.');
    this.clarifications.push({
      id: `clar-${name}`,
      question: `Is ₹${item.unit_price} always the price, or should I look it up in the catalogue each time?`,
      options: ['Look it up in the catalogue', `Always ₹${item.unit_price}`],
      field: name,
    });
  }

  // ── 4. generated IDs ──

  private findGenerated(events: DemoEvent[], slots: Slot[]) {
    const docs = events.filter((e) => e.type === 'create_document' && e.value && ID_LIKE.test(e.value.trim()));
    for (const e of docs) {
      const value = e.value!.trim();
      if (this.bound(value)) continue;
      const [, prefix, digits] = ID_LIKE.exec(value)!;
      const slot = slots.find((s) => s.value === value && s.group === 'sheet');
      const name = this.uniqueName(
        e.target === 'invoice' ? 'invoice_no' : slot?.sheet ? `${singular(slot.sheet)}_id` : 'ref_id');
      const id = `gen_${name}`;
      this.addStep(id, 'id.generate', `New ${e.target === 'invoice' ? 'invoice number' : 'ID'} (${prefix}…)`,
        { prefix, digits: digits.length, start: Number(digits) + 1 });
      this.bindings.push({ value, ref: `{{${id}.id}}`, name, match: 'exact' });
      this.others.push({
        name, kind: 'generated', type: 'string', demonstratedValue: value, source: `id.generate("${prefix}")`,
        confidence: 0.9, rationale: `${value} looks like a running number, so every run gets the next one (${prefix}${String(Number(digits) + 1).padStart(digits.length, '0')}, …).`,
      });
      this.say(`${value} is a document number → generated fresh each run with prefix ${prefix}.`);
    }
  }

  // ── 5. derived: arithmetic between known numbers ──

  private findDerived(events: DemoEvent[], slots: Slot[]) {
    for (const slot of slots) {
      const target = numberOf(slot.value);
      if (target === undefined || this.bound(slot.value)) continue;
      // Operands: known numbers, plus typed numbers not explained yet (they become constants, e.g. a fixed rate).
      const typed = slots
        .filter((s) => s !== slot && numberOf(s.value) !== undefined && numberOf(s.value) !== target && !this.bound(s.value))
        .map((s): Binding & { typed?: Slot } => ({ value: s.value, ref: '', name: nameFromLabel(s.label), match: 'loose', typed: s }));
      const known: (Binding & { typed?: Slot })[] = [...this.bindings.filter((b) => numberOf(b.value) !== undefined), ...typed];
      const ok = (a: { typed?: Slot }, b: { typed?: Slot }) => !(a.typed && b.typed);
      const pair = findPair(known, (a, b) => ok(a, b) && numberOf(a.value)! * numberOf(b.value)! === target);
      const sumPair = pair ? undefined : findPair(known, (a, b) => ok(a, b) && numberOf(a.value)! + numberOf(b.value)! === target);
      const found = pair ?? sumPair;
      if (!found) continue;
      const [a, b] = found.map((x) => {
        if (!x.typed) return x;
        const ref = this.addConstant(x.value, nameFromLabel(x.typed.label));
        return this.bindings.find((bd) => bd.ref === ref)!;
      });
      const name = this.uniqueName(nameFromLabel(slot.label));
      const id = `calc_${name}`;
      const sawCalculation = events.some((e) => e.type === 'compute' && numberOf(e.value ?? '') === target);
      if (pair) this.addStep(id, 'math.multiply', `${label(name)} = ${a.name} × ${b.name}`, { a: a.ref, b: b.ref });
      else this.addStep(id, 'math.add', `${label(name)} = ${a.name} + ${b.name}`, { values: [a.ref, b.ref] });
      const op = pair ? '×' : '+';
      this.bindings.push({ value: slot.value, ref: `{{${id}.result}}`, name, match: 'loose' });
      this.others.push({
        name, kind: 'derived', type: 'number', demonstratedValue: slot.value, source: `${a.name} ${op} ${b.name}`,
        confidence: sawCalculation ? 0.97 : 0.93,
        rationale: `${slot.value} = ${a.value} ${op} ${b.value}, so it is computed, not typed.`,
      });
      this.say(`${slot.value} = ${a.value} ${op} ${b.value} → derived {{${name}}} = ${a.name} ${op} ${b.name}.`);
    }
  }

  // ── 6. a value picked from a fixed list → classification ──

  private findClassifications(slots: Slot[]) {
    for (const slot of slots) {
      if (!slot.options?.length || !slot.options.includes(slot.value) || this.bound(slot.value)) continue;
      const name = this.uniqueName(nameFromLabel(slot.label));
      const id = `classify_${name}`;
      this.addStep(id, 'text.classify', `Classify ${name.replace(/_/g, ' ')}`, { text: this.textRef, labels: slot.options });
      this.bindings.push({ value: slot.value, ref: `{{${id}.label}}`, name, match: 'exact' });
      this.others.push({
        name, kind: 'derived', type: 'string', demonstratedValue: slot.value, source: `classify(${slot.options.join(' / ')})`,
        confidence: 0.75,
        rationale: `You picked "${slot.value}" from a fixed list (${slot.options.join(', ')}) that is not in the text, so each new one gets classified into that list.`,
      });
      this.say(`"${slot.value}" was chosen from ${slot.options.join(' / ')} → I classify every new one into those categories.`);
    }
  }

  // ── 7. everything else is a constant ──

  private findConstants(slots: Slot[]) {
    for (const slot of slots) {
      if (this.bound(slot.value)) continue;
      this.addConstant(slot.value, slot.value === this.facts.shopName ? 'shop_name' : constName(slot));
    }
  }

  private addConstant(value: string, preferred: string): string {
    const existing = this.bindings.find((b) => b.ref.startsWith('{{const.') && b.value === value);
    if (existing) return existing.ref;
    const name = this.uniqueName(preferred);
    const n = numberOf(value);
    this.constants[name] = n ?? value;
    const ref = `{{const.${name}}}`;
    this.bindings.push({ value, ref, name, match: 'exact' });
    const isShop = value === this.facts.shopName;
    this.others.push({
      name, kind: 'constant', type: n === undefined ? 'string' : 'number', demonstratedValue: value, source: 'fixed value',
      confidence: isShop ? 0.95 : 0.7,
      rationale: isShop ? 'This is your shop name, the same on every order.' : `"${value}" is not in the message and not computed, so I keep it fixed. Edit it if it changes.`,
    });
    this.say(`"${value}" is not in the input and not computed → constant {{const.${name}}}.`);
    return ref;
  }

  // ── 8. outputs: sheet rows, invoice, messages, calendar ──

  private buildSheetSteps(slots: Slot[]) {
    const sheets = [...new Set(slots.filter((s) => s.group === 'sheet' && s.sheet).map((s) => s.sheet!))];
    for (const sheet of sheets) {
      const row: Record<string, InputValue> = {};
      for (const s of slots.filter((x) => x.sheet === sheet)) row[s.label] = this.refFor(s.value);
      this.addStep(`append_${snake(sheet)}`, 'sheet.append_row', `Add row to ${sheet} sheet`, { sheet, row });
      this.say(`Each run adds a row to ${sheet}: ${Object.keys(row).join(', ')}.`);
    }
  }

  private buildInvoiceStep(events: DemoEvent[], slots: Slot[]) {
    const doc = events.find((e) => e.type === 'create_document' && e.target === 'invoice');
    const fields = slots.filter((s) => s.group === 'invoice');
    if (!doc || !fields.length) return;
    const pick = (re: RegExp) => fields.find((f) => re.test(f.label));
    const ref = (s?: Slot) => (s ? this.refFor(s.value) : '');
    const inputs: Record<string, InputValue> = {
      invoice_no: doc.value ? this.refFor(doc.value.trim()) : '',
      customer: ref(pick(/customer|name|bill/i)),
      items: [{ name: ref(pick(/product|item/i)), qty: ref(pick(/qty|quantity/i)), unit_price: ref(pick(/unit|rate|price/i)) }],
      total: ref(pick(/total|amount/i)),
      shop: ref(pick(/shop|seller|from/i)) || this.addConstant(this.facts.shopName, 'shop_name'),
    };
    this.addStep('make_invoice', 'invoice.generate', 'Generate invoice PDF', inputs);
    this.say('You made an invoice → a real PDF invoice is generated every run.');
  }

  private buildMessageSteps(events: DemoEvent[]) {
    const composed = events.filter((e) => e.type === 'compose_message' && e.value);
    composed.forEach((e, i) => {
      const { channel, to } = recipientOf(e);
      const suffix = composed.length > 1 ? `_${i + 1}` : '';
      const toRef = to ? (this.boundRef(to) ?? this.addConstant(to, channel === 'email' ? 'recipient_email' : 'recipient_phone')) : '';
      const { template, used } = templatize(e.value!, this.bindings);
      const name = this.uniqueName('reply');
      this.others.push({
        name, kind: 'template', type: 'string', demonstratedValue: e.value!, source: `template(${used.join(', ')})`,
        confidence: 0.9, rationale: `Your message mixes fixed words with ${used.join(', ') || 'no variables'}; those parts are filled in fresh every run.`,
      });
      this.say(`Your ${channel === 'email' ? 'email' : 'reply'} becomes a template with ${used.map((u) => `{{${u}}}`).join(', ')}.`);
      const prepare = `prepare_message${suffix}`;
      this.addStep(prepare, 'message.prepare', `Draft ${channel === 'email' ? 'email' : 'WhatsApp'} message`,
        { to: toRef, text: template, channel });
      const writes = this.steps.filter((s) => s.action === 'sheet.append_row' || s.action === 'invoice.generate').map((s) => s.id);
      this.addStep(`send_message${suffix}`, 'message.send', channel === 'email' ? 'Send email' : 'Send confirmation',
        { draft_ref: `{{${prepare}.draft_ref}}` }, writes, true);
      this.say('Sending leaves the phone → it waits for your approval, and only after the records are written.');
    });
  }

  private buildCalendarStep(slots: Slot[]) {
    const fields = slots.filter((s) => s.group === 'calendar');
    if (!fields.length) return;
    const pick = (re: RegExp) => fields.find((f) => re.test(f.label));
    const ref = (s?: Slot) => (s ? this.refFor(s.value) : '');
    this.addStep('create_event', 'calendar.create_event', 'Add to calendar', {
      title: ref(pick(/title|name|event/i)), date: ref(pick(/date|day|when/i)), attendee: ref(pick(/attendee|guest|email|with/i)),
    });
    this.say('You added a calendar event → every run creates one for the new person.');
  }

  // ── 9. nothing with a side effect runs before validation and guards ──

  private gateAfterValidation() {
    gateSteps(this.steps, ['validate', ...this.guards]);
  }

  // ── helpers ──

  private addStep(id: string, action: Step['action'], title: string, inputs: Record<string, InputValue>, depends_on: string[] = [], requires_approval = false) {
    const step: Step = { id, action, title, inputs, depends_on: [...depends_on] };
    if (requires_approval) step.requires_approval = true;
    this.steps.push(step);
  }

  /** Reference for a demonstrated value: the binding that explains it, else the literal. */
  private refFor(value: string): InputValue {
    return this.boundRef(value) ?? value;
  }

  private boundRef(value: string): string | undefined {
    const exact = this.bindings.find((b) => b.match === 'exact' && b.value === value);
    if (exact) return exact.ref;
    return this.bindings.find((b) => this.sameValue(b.value, value))?.ref;
  }

  private bound(value: string): boolean {
    return this.boundRef(value) !== undefined;
  }

  private sameValue(a: string, b: string): boolean {
    const na = numberOf(a);
    const nb = numberOf(b);
    if (na !== undefined || nb !== undefined) return na === nb;
    if (norm(a) === norm(b)) return true;
    const pa = matchProduct(a, this.facts.catalog);
    return !!pa && pa === matchProduct(b, this.facts.catalog);
  }

  private inTrigger(value: string): boolean {
    const n = numberOf(value);
    if (n !== undefined) {
      return (this.triggerText.match(/\d[\d,]*(?:\.\d+)?/g) ?? []).some((t) => Number(t.replace(/,/g, '')) === n);
    }
    if (norm(this.triggerText).includes(norm(value))) return true;
    const p = matchProduct(value, this.facts.catalog);
    return !!p && p === matchProduct(this.triggerText, this.facts.catalog);
  }

  private uniqueName(base: string): string {
    const taken = new Set([...this.inputs.map((i) => i.spec.name), ...this.others.map((o) => o.name), ...Object.keys(this.constants)]);
    let name = base || 'value';
    for (let i = 2; taken.has(name); i++) name = `${base}_${i}`;
    return name;
  }

  private workflowName(): string {
    const has = (a: Step['action']) => this.steps.some((s) => s.action === a);
    if (has('ocr.read')) return 'Log expense from receipt';
    if (has('sheet.find_duplicate')) return 'Register participant';
    if (has('invoice.generate')) return 'Process customer order';
    return 'Process shared message';
  }

  private say(line: string) {
    this.reasoning.push(line);
  }
}

// ───────────── pure helpers ─────────────

function collectSlots(events: DemoEvent[]): Slot[] {
  const byTarget = new Map<string, Slot>();
  for (const e of events) {
    if ((e.type !== 'fill_field' && e.type !== 'compute') || !e.target || e.value === undefined) continue;
    const value = e.value.trim();
    if (!value) continue;
    const options = e.context?.startsWith('options:') ? e.context.slice(8).split(',').map((o) => o.trim()).filter(Boolean) : undefined;
    const computedFrom = e.type === 'compute' ? e.context : undefined;
    const [kind, rest = ''] = e.target.split(':');
    let slot: Slot;
    if (kind === 'sheet.cell') {
      const dot = rest.indexOf('.');
      slot = { group: 'sheet', sheet: rest.slice(0, dot), label: rest.slice(dot + 1), value, options, computedFrom };
    } else if (kind === 'invoice.field') slot = { group: 'invoice', label: rest, value, options, computedFrom };
    else if (kind === 'calendar.field') slot = { group: 'calendar', label: rest, value, options, computedFrom };
    else slot = { group: 'other', label: rest || kind, value, options, computedFrom };
    byTarget.set(e.target, slot); // the last value typed into a field wins
  }
  return [...byTarget.values()];
}

function recipientOf(e: DemoEvent): { channel: 'whatsapp' | 'email'; to: string } {
  const [kind, ...rest] = (e.target ?? '').split(':');
  const to = rest.join(':').trim();
  return { channel: kind === 'email' || EMAIL.test(to) ? 'email' : 'whatsapp', to };
}

function parseItem(context?: string): CatalogItem | undefined {
  if (!context) return undefined;
  try {
    const item = JSON.parse(context) as Partial<CatalogItem>;
    return item.name && typeof item.unit_price === 'number'
      ? { sku: item.sku ?? '', name: item.name, aliases: item.aliases ?? [], unit_price: item.unit_price }
      : undefined;
  } catch {
    return undefined;
  }
}

function numberOf(v: string): number | undefined {
  const m = NUMBER.exec(v.trim());
  return m ? Number(m[1].replace(/,/g, '')) : undefined;
}

function norm(s: string): string {
  return s.toLowerCase().replace(/[^\p{L}\p{N}@]+/gu, ' ').trim();
}

function snake(s: string): string {
  return s.toLowerCase().replace(/[^a-z0-9]+/g, '_').replace(/^_|_$/g, '');
}

function singular(s: string): string {
  return snake(s).replace(/ies$/, 'y').replace(/s$/, '');
}

const LABEL_SYNONYMS: Record<string, string> = { qty: 'quantity', amt: 'amount', price: 'unit_price', rate: 'unit_price', mobile: 'phone' };

function nameFromLabel(label: string): string {
  const s = snake(label);
  return LABEL_SYNONYMS[s] ?? s;
}

function constName(slot: Slot): string {
  const base = nameFromLabel(slot.label);
  return slot.group === 'calendar' ? `event_${base}` : base;
}

function nameFromShape(value: string, catalog: CatalogItem[]): string {
  if (EMAIL.test(value)) return 'email';
  if (PHONE.test(value)) return 'phone';
  if (DATE.test(value)) return 'date';
  if (/^\d{1,3}$/.test(value)) return 'quantity';
  if (numberOf(value) !== undefined) return 'amount';
  if (matchProduct(value, catalog)) return 'product';
  if (/^[A-Z][a-z]+( [A-Z][a-z]+)+$/.test(value)) return 'name';
  return 'text';
}

function typeFor(value: string, name: string): VariableSpec['type'] {
  if (EMAIL.test(value)) return 'email';
  if (PHONE.test(value)) return 'phone';
  if (DATE.test(value)) return 'date';
  if (fieldKind(name) === 'quantity' && /^\d+$/.test(value)) return 'integer';
  if (numberOf(value) !== undefined) return 'number';
  return 'string';
}

function label(name: string): string {
  const s = name.replace(/_/g, ' ');
  return s.charAt(0).toUpperCase() + s.slice(1);
}

function findPair<T>(items: T[], test: (a: T, b: T) => boolean): [T, T] | undefined {
  for (let i = 0; i < items.length; i++) {
    for (let j = i + 1; j < items.length; j++) if (test(items[i], items[j])) return [items[i], items[j]];
  }
  return undefined;
}

/**
 * Make every step after validation depend (directly or transitively) on the
 * validate step and on every guard before it. Latest gate first, so a step after
 * a guard gets one edge (to the guard), not a redundant one to validate as well.
 */
export function gateSteps(steps: Step[], gates: string[]): void {
  const wf: Workflow = { id: 'draft', name: '', version: 0, scenario: 'orders', trigger: { type: 'manual', description: '' },
    constants: {}, variables: [], steps, createdAt: 0 };
  for (const step of steps) {
    if (step.id === 'read_photo' || step.id === 'extract' || step.id === 'validate') continue;
    const own = gates.indexOf(step.id); // a guard is only gated by the gates before it
    const applicable = own >= 0 ? gates.slice(0, own) : gates;
    for (const gate of [...applicable].reverse()) {
      if (!ancestors(wf, step.id).has(gate)) step.depends_on.push(gate);
    }
  }
}

function ancestors(wf: Workflow, id: string): Set<string> {
  const deps = dependencies(wf);
  const out = new Set<string>();
  const stack = [...(deps.get(id) ?? [])];
  while (stack.length) {
    const d = stack.pop()!;
    if (out.has(d)) continue;
    out.add(d);
    stack.push(...(deps.get(d) ?? []));
  }
  return out;
}

/**
 * Turn a demonstrated message into a template: every known value inside it is
 * replaced by its reference. Longer text values first (so "INV-0001" or a date
 * is never split by a shorter number), then numbers by value ("₹998" → total).
 */
export function templatize(text: string, bindings: Binding[]): { template: string; used: string[] } {
  type Part = string | { ref: string };
  let parts: Part[] = [text];
  const used: string[] = [];
  const use = (b: Binding) => { if (!used.includes(b.name)) used.push(b.name); };

  const textual = bindings.filter((b) => numberOf(b.value) === undefined).sort((a, b) => b.value.length - a.value.length);
  for (const b of textual) {
    const re = new RegExp(`(?<![\\p{L}\\p{N}])${escapeRe(b.value)}(?![\\p{L}\\p{N}])`, 'giu');
    parts = parts.flatMap((p) => (typeof p === 'string' ? splitOn(p, re, () => { use(b); return { ref: b.ref }; }) : [p]));
  }
  const numeric = bindings.filter((b) => numberOf(b.value) !== undefined);
  const NUM = /(?<![\p{L}\p{N}.,/-])\d[\d,]*(?:\.\d+)?(?![\p{L}\p{N}/-]|[.,]\d)/gu;
  parts = parts.flatMap((p) => (typeof p === 'string'
    ? splitOn(p, NUM, (m) => {
      const b = numeric.find((x) => numberOf(x.value) === Number(m.replace(/,/g, '')));
      if (!b) return m;
      use(b);
      return { ref: b.ref };
    })
    : [p]));
  return { template: parts.map((p) => (typeof p === 'string' ? p : p.ref)).join(''), used };
}

function splitOn(s: string, re: RegExp, replace: (match: string) => string | { ref: string }): (string | { ref: string })[] {
  const out: (string | { ref: string })[] = [];
  let last = 0;
  for (const m of s.matchAll(re)) {
    out.push(s.slice(last, m.index));
    out.push(replace(m[0]));
    last = m.index! + m[0].length;
  }
  out.push(s.slice(last));
  return out.filter((p) => p !== '');
}

function escapeRe(s: string): string {
  return s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
}
