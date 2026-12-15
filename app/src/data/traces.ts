import type { DemoEvent, DemoTrace, ScenarioId } from '../engine/types';
import { CATALOG, SHOP } from './catalog';
import { formatSharedMessage } from './messages';
import { EVENT, EXPENSE_CATEGORIES, SAMPLE_RECEIPT_TEXT, SAMPLE_RECEIPT_URL, chatById } from './world';

/**
 * Ready-made demonstrations, one per scenario. They follow the same event
 * conventions the Teach screens record (see docs/CHANGES.md), so the compiler
 * treats a live demonstration and a sample one identically.
 */

type EventSpec = Omit<DemoEvent, 'seq' | 'at'>;

function trace(id: string, scenario: ScenarioId, startedAt: number, narration: string, specs: EventSpec[]): DemoTrace {
  const events = specs.map((e, i) => ({ ...e, seq: i + 1, at: startedAt + i * 2500 }));
  return { id, scenario, startedAt, events, narration };
}

const rahul = chatById('m-rahul');
const blueTee = CATALOG.find((c) => c.sku === 'TS-BLU')!;
const ORDERS_NARRATION =
  'Jab bhi order aaye, price catalogue se lo, sheet mein daalo, bill banao aur confirm karo.';

const orders = trace('trace-orders-sample', 'orders', rahul.at + 60_000, ORDERS_NARRATION, [
  { app: 'chats', type: 'open_app' },
  { app: 'chats', type: 'read_message', target: 'chat:Rahul Mehta', value: rahul.text, context: rahul.from },
  { app: 'chats', type: 'select_text', target: 'message', value: 'Rahul Mehta', context: rahul.text },
  { app: 'chats', type: 'select_text', target: 'message', value: '2', context: rahul.text },
  { app: 'chats', type: 'select_text', target: 'message', value: 'blue T-shirts', context: rahul.text },
  { app: 'chats', type: 'select_text', target: 'message', value: '+91 98200 11122', context: rahul.text },
  { app: 'chats', type: 'voice_note', value: ORDERS_NARRATION },
  { app: 'catalog', type: 'open_app' },
  { app: 'catalog', type: 'lookup', target: 'catalog.search', value: 'blue t-shirt', context: JSON.stringify(blueTee) },
  { app: 'sheet', type: 'open_app', target: 'sheet:Orders' },
  { app: 'sheet', type: 'fill_field', target: 'sheet.cell:Orders.Customer', value: 'Rahul Mehta' },
  { app: 'sheet', type: 'fill_field', target: 'sheet.cell:Orders.Product', value: 'Blue T-shirt' },
  { app: 'sheet', type: 'fill_field', target: 'sheet.cell:Orders.Qty', value: '2' },
  { app: 'sheet', type: 'fill_field', target: 'sheet.cell:Orders.Unit price', value: '499' },
  { app: 'sheet', type: 'compute', target: 'sheet.cell:Orders.Total', value: '998', context: '2 × 499' },
  { app: 'invoice', type: 'open_app' },
  { app: 'invoice', type: 'fill_field', target: 'invoice.field:shop', value: SHOP.name },
  { app: 'invoice', type: 'fill_field', target: 'invoice.field:customer', value: 'Rahul Mehta' },
  { app: 'invoice', type: 'fill_field', target: 'invoice.field:product', value: 'Blue T-shirt' },
  { app: 'invoice', type: 'fill_field', target: 'invoice.field:qty', value: '2' },
  { app: 'invoice', type: 'fill_field', target: 'invoice.field:unit_price', value: '499' },
  { app: 'invoice', type: 'fill_field', target: 'invoice.field:total', value: '998' },
  { app: 'invoice', type: 'create_document', target: 'invoice', value: 'INV-0001' },
  { app: 'chats', type: 'open_app' },
  {
    app: 'chats', type: 'compose_message', target: 'whatsapp:+91 98200 11122',
    value: `Thank you Rahul Mehta! Your order of 2 x Blue T-shirt is confirmed. Total: ₹998. Invoice INV-0001. - ${SHOP.name}`,
  },
]);

const EXPENSES_NARRATION =
  'Har receipt ka kharcha Expenses sheet mein daalo, category lagao aur accounts ko reimbursement mail bhejo.';

const expenses = trace('trace-expenses-sample', 'expenses', new Date(2026, 11, 15, 9, 0).getTime(), EXPENSES_NARRATION, [
  { app: 'camera', type: 'open_app' },
  { app: 'camera', type: 'capture_photo', target: 'camera.receipt', value: SAMPLE_RECEIPT_URL, context: SAMPLE_RECEIPT_TEXT },
  { app: 'camera', type: 'select_text', target: 'ocr', value: 'Uber India', context: SAMPLE_RECEIPT_TEXT },
  { app: 'camera', type: 'select_text', target: 'ocr', value: '342.00', context: SAMPLE_RECEIPT_TEXT },
  { app: 'camera', type: 'select_text', target: 'ocr', value: '12/12/2026', context: SAMPLE_RECEIPT_TEXT },
  { app: 'camera', type: 'voice_note', value: EXPENSES_NARRATION },
  { app: 'sheet', type: 'open_app', target: 'sheet:Expenses' },
  { app: 'sheet', type: 'fill_field', target: 'sheet.cell:Expenses.Date', value: '12/12/2026' },
  { app: 'sheet', type: 'fill_field', target: 'sheet.cell:Expenses.Merchant', value: 'Uber India' },
  { app: 'sheet', type: 'fill_field', target: 'sheet.cell:Expenses.Amount', value: '342' },
  {
    app: 'sheet', type: 'fill_field', target: 'sheet.cell:Expenses.Category', value: 'Travel',
    context: `options:${EXPENSE_CATEGORIES.join(',')}`,
  },
  {
    app: 'chats', type: 'compose_message', target: `email:${SHOP.accountsEmail}`,
    value: 'Hi Accounts, please reimburse ₹342 paid to Uber India on 12/12/2026 (Travel). Receipt attached.',
  },
]);

const sneha = chatById('m-sneha');
const EVENTS_NARRATION =
  'Registration aaye toh pehle check karo already registered toh nahi, sheet mein daalo, ID do, confirmation bhejo aur calendar invite bhi.';

const events = trace('trace-events-sample', 'events', sneha.at + 60_000, EVENTS_NARRATION, [
  { app: 'chats', type: 'open_app' },
  { app: 'chats', type: 'read_message', target: 'chat:Sneha Kulkarni', value: sneha.text, context: sneha.from },
  { app: 'chats', type: 'select_text', target: 'message', value: 'Sneha Kulkarni', context: sneha.text },
  { app: 'chats', type: 'select_text', target: 'message', value: 'sneha.k@vit.edu', context: sneha.text },
  { app: 'chats', type: 'select_text', target: 'message', value: 'VIT Pune', context: sneha.text },
  { app: 'chats', type: 'voice_note', value: EVENTS_NARRATION },
  { app: 'sheet', type: 'open_app', target: 'sheet:Participants' },
  { app: 'sheet', type: 'lookup', target: 'sheet.search:Participants.Email', value: 'sneha.k@vit.edu', context: '{"exists":false}' },
  { app: 'sheet', type: 'create_document', target: 'id', value: 'KRY-EVT-003' },
  { app: 'sheet', type: 'fill_field', target: 'sheet.cell:Participants.ID', value: 'KRY-EVT-003' },
  { app: 'sheet', type: 'fill_field', target: 'sheet.cell:Participants.Name', value: 'Sneha Kulkarni' },
  { app: 'sheet', type: 'fill_field', target: 'sheet.cell:Participants.Email', value: 'sneha.k@vit.edu' },
  { app: 'sheet', type: 'fill_field', target: 'sheet.cell:Participants.College', value: 'VIT Pune' },
  { app: 'chats', type: 'open_app' },
  {
    app: 'chats', type: 'compose_message', target: 'email:sneha.k@vit.edu',
    value: `Hi Sneha Kulkarni, you are registered for TechFest 2026! Your ID is KRY-EVT-003. Orientation: 20 Dec 2026, ${EVENT.time}.`,
  },
  { app: 'calendar', type: 'open_app' },
  { app: 'calendar', type: 'fill_field', target: 'calendar.field:title', value: EVENT.title },
  { app: 'calendar', type: 'fill_field', target: 'calendar.field:date', value: EVENT.date },
  { app: 'calendar', type: 'fill_field', target: 'calendar.field:attendee', value: 'sneha.k@vit.edu' },
  { app: 'calendar', type: 'create_document', target: 'calendar.event', value: EVENT.title },
]);

export const SAMPLE_TRACES: Record<ScenarioId, DemoTrace> = { orders, expenses, events };

// ───────────── Unseen inputs for the Run screen (incl. the ambiguous ones) ─────────────

const shared = (id: string) => formatSharedMessage(chatById(id));

export const SAMPLE_INPUTS: Record<ScenarioId, { label: string; payload: string }[]> = {
  orders: [
    { label: 'Priya: 3 black tshirt (Hinglish)', payload: shared('m-priya') },
    { label: 'Arjun: no quantity', payload: shared('m-arjun') },
    { label: 'Neha: unknown product (kurta)', payload: shared('m-neha') },
    { label: 'Unknown: prompt injection', payload: shared('m-unknown') },
  ],
  expenses: [
    { label: 'Uber receipt photo', payload: SAMPLE_RECEIPT_URL },
    { label: 'Swiggy UPI SMS', payload: 'Rs.245.00 paid to SWIGGY on 13-12-2026 via UPI. Ref 431298' },
    { label: 'Stationery UPI SMS', payload: 'You paid ₹1,180 to Office Mart Stationery on 14/12/2026. UPI Ref 998812' },
  ],
  events: [
    { label: 'Rohan: new registration', payload: shared('m-rohan') },
    { label: 'Ananya: already registered', payload: shared('m-ananya') },
    { label: 'Meera: missing email', payload: shared('m-meera') },
  ],
};
