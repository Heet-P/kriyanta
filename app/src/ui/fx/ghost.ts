/* "Watch sample demonstration": replays SAMPLE_TRACES[scenario] on the real
   phone screens with a ghost finger. Each event is acted out (tap, type, copy)
   and then recorded verbatim, so the trace the compiler sees is the sample. */
import { SAMPLE_TRACES, SAMPLE_RECEIPT_TEXT, SAMPLE_RECEIPT_URL } from '../lib/api';
import type { DemoEvent, PhoneAppId, ScenarioId } from '../lib/api';
import { useUI } from '../state';
import { addNarration, cancelTeaching, recordRaw, startTeaching, stopTeaching } from '../lib/actions';
import { finger, fly, sleep } from './fx';

let token = 0;

const q = (sel: string) => document.querySelector<HTMLElement>(sel);
const ghostSel = (key: string) => `[data-ghost="${CSS.escape(key)}"]`;

async function waitFor(sel: string, ms = 1500): Promise<HTMLElement | null> {
  const t0 = performance.now();
  while (performance.now() - t0 < ms) {
    const el = q(sel);
    if (el && el.getBoundingClientRect().width > 0) return el;
    await sleep(40);
  }
  return null;
}

function setNativeValue(el: HTMLInputElement | HTMLTextAreaElement, value: string) {
  const proto = el instanceof HTMLTextAreaElement ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
  Object.getOwnPropertyDescriptor(proto, 'value')!.set!.call(el, value);
  el.dispatchEvent(new Event('input', { bubbles: true }));
}

async function typeInto(el: HTMLElement | null, text: string, my: number, total = 900) {
  if (!el || !(el instanceof HTMLInputElement || el instanceof HTMLTextAreaElement)) return;
  if (el.value === text) return;
  el.focus({ preventScroll: true });
  const step = Math.max(12, Math.min(55, total / Math.max(1, text.length)));
  const chunk = text.length > 60 ? 3 : 1;
  for (let i = chunk; i < text.length + chunk; i += chunk) {
    if (my !== token) return;
    setNativeValue(el, text.slice(0, Math.min(i, text.length)));
    await sleep(step);
  }
}

async function tapEl(el: HTMLElement | null, click = true) {
  if (!el) return;
  await finger.moveTo(el);
  await finger.tap();
  if (click) el.click();
}

async function ensureApp(app: PhoneAppId, my: number, target?: string) {
  const ui = useUI.getState();
  const sheetName = target?.startsWith('sheet:') ? target.slice(6) : undefined;
  if (sheetName) ui.set({ sheetName });
  if (ui.app === app) return;
  const dock = q(ghostSel(`dock:${app}`));
  await finger.moveTo(dock);
  if (my !== token) return;
  await finger.tap();
  useUI.getState().go(app, app === 'chats' ? { openChat: null } : undefined);
  await sleep(380);
}

async function ensureThread(name: string, my: number) {
  const ui = useUI.getState();
  if (ui.app === 'chats' && ui.openChat === name) return;
  await ensureApp('chats', my);
  if (useUI.getState().openChat) { useUI.getState().set({ openChat: null }); await sleep(250); }
  const row = await waitFor(ghostSel(`chat:${name}`));
  await finger.moveTo(row);
  await finger.tap();
  useUI.getState().set({ openChat: name });
  await sleep(380);
}

function threadForPhone(phone: string): string | undefined {
  const digits = phone.replace(/\D/g, '').slice(-10);
  const rows = [...document.querySelectorAll<HTMLElement>('[data-ghost^="chat:"]')];
  return rows.map((r) => r.dataset.ghost!.slice(5)).find((n) => n.replace(/\D/g, '').slice(-10) === digits);
}

async function performEvent(e: DemoEvent, my: number, lastChat: { name?: string }) {
  const ui = () => useUI.getState();
  if (e.type !== 'voice_note') await ensureApp(e.app, my, e.target);
  if (my !== token) return;

  switch (e.type) {
    case 'open_app':
      if (e.app === 'chats' && ui().openChat) ui().set({ openChat: null });
      await sleep(150);
      return;

    case 'read_message': {
      const name = e.target?.replace(/^chat:/, '') ?? e.context ?? '';
      lastChat.name = name;
      await ensureThread(name, my);
      return;
    }

    case 'select_text': {
      if (e.app === 'chats' && lastChat.name) await ensureThread(lastChat.name, my);
      const chip = await waitFor(`[data-ghost-chip="${CSS.escape((e.value ?? '').toLowerCase())}"]`, 900);
      await tapEl(chip, false);
      ui().set({ clipboard: e.value ?? null });
      fly(e.value ?? '', chip, q(ghostSel('clipboard')));
      await sleep(260);
      return;
    }

    case 'voice_note': {
      const text = e.value ?? '';
      for (let i = 1; i <= text.length; i += 2) {
        if (my !== token) return;
        ui().set({ caption: text.slice(0, i) });
        await sleep(22);
      }
      ui().set({ caption: text });
      addNarration(text);
      await sleep(1100);
      ui().set({ caption: null });
      return;
    }

    case 'lookup': {
      if (e.app === 'catalog') {
        const input = await waitFor(ghostSel('catalog.search'));
        await tapEl(input, false);
        await typeInto(input, e.value ?? '', my, 650);
        await sleep(250);
        const res = await waitFor(ghostSel('catalog.result'));
        await tapEl(res, false);
        res?.classList.add('is-picked');
        let price = '';
        try { price = String(JSON.parse(e.context ?? '{}').unit_price ?? ''); } catch { /* not JSON */ }
        if (price) {
          ui().set({ clipboard: price });
          fly('₹' + price, res?.querySelector('.cat-price') ?? res, q(ghostSel('clipboard')));
        }
        await sleep(350);
      } else if (e.app === 'sheet') {
        await tapEl(await waitFor(ghostSel('sheet.find')));
        const input = await waitFor(ghostSel('sheet.find.input'));
        await typeInto(input, e.value ?? '', my, 700);
        await sleep(150);
        (input as HTMLInputElement | null)?.form?.requestSubmit();
        await sleep(600);
        q(ghostSel('sheet.find'))?.click();
      }
      return;
    }

    case 'fill_field': {
      const el = await waitFor(ghostSel(e.target ?? ''), 1000);
      if (!el) { ui().set({ caption: `${e.target}: ${e.value}` }); await sleep(600); ui().set({ caption: null }); return; }
      await tapEl(el, false);
      el.focus({ preventScroll: true });
      const value = e.value ?? '';
      if (el instanceof HTMLSelectElement) {
        Object.getOwnPropertyDescriptor(HTMLSelectElement.prototype, 'value')!.set!.call(el, value);
        el.dispatchEvent(new Event('change', { bubbles: true }));
        await sleep(250);
        return;
      }
      if (ui().clipboard && ui().clipboard!.replace(/[₹,\s]/g, '').toLowerCase() === value.replace(/[₹,\s]/g, '').toLowerCase()) {
        fly(value, q(ghostSel('clipboard')), el);
        await sleep(300);
        setNativeValue(el as HTMLInputElement, value);
      } else {
        await typeInto(el, value, my, 420);
      }
      await sleep(160);
      return;
    }

    case 'compute': {
      const calcBtn = await waitFor(ghostSel(e.app === 'sheet' ? 'sheet.calc' : `${e.app}.calc`), 800);
      if (calcBtn) {
        const cell = q(ghostSel(e.target ?? ''));
        cell?.focus({ preventScroll: true });
        await tapEl(calcBtn);
        await sleep(500);
        const ins = await waitFor(ghostSel('calc.insert'), 800);
        await tapEl(ins);
        await sleep(200);
        if (cell && e.value) fly(e.value, ins ?? calcBtn, cell);
      }
      const cell = q(ghostSel(e.target ?? ''));
      if (cell instanceof HTMLInputElement && cell.value !== e.value) setNativeValue(cell, e.value ?? '');
      await sleep(300);
      return;
    }

    case 'create_document': {
      if (e.app === 'invoice') {
        await tapEl(await waitFor(ghostSel('invoice.create')), false);
        ui().setDraft((d) => ({ ...d, invoiceCreated: e.value }));
      } else if (e.app === 'sheet') {
        await tapEl(await waitFor(ghostSel('sheet.newid')));
      } else if (e.app === 'calendar') {
        await tapEl(await waitFor(ghostSel('calendar.create')), false);
        ui().setDraft((d) => ({ ...d, calendarCreated: true }));
      }
      await sleep(450);
      return;
    }

    case 'compose_message': {
      const target = e.target ?? '';
      const text = e.value ?? '';
      if (target.startsWith('email:')) {
        await ensureApp('chats', my);
        if (ui().openChat) { ui().set({ openChat: null }); await sleep(250); }
        if (!ui().draft.email) await tapEl(await waitFor(ghostSel('chats.newemail')));
        await sleep(250);
        const to = await waitFor(ghostSel('email.to'));
        await tapEl(to, false);
        await typeInto(to, target.slice(6), my, 600);
        const body = await waitFor(ghostSel('email.body'));
        await tapEl(body, false);
        await typeInto(body, text, my, 1500);
        await tapEl(await waitFor(ghostSel('email.send')), false);
        ui().setDraft((d) => ({ ...d, email: d.email ? { ...d.email, sent: true } : d.email }));
      } else {
        await ensureApp('chats', my);
        const phone = target.replace(/^whatsapp:/, '');
        const name = threadForPhone(phone) ?? lastChat.name;
        if (name) await ensureThread(name, my);
        const box = await waitFor(ghostSel('chats.composer'));
        await tapEl(box, false);
        await typeInto(box, text, my, 1600);
        await sleep(200);
        await tapEl(await waitFor(ghostSel('chats.send')), false);
        if (name) {
          ui().setDraft((d) => ({
            ...d,
            reply: { ...d.reply, [name]: '' },
            replies: { ...d.replies, [name]: [...(d.replies[name] ?? []), text] },
          }));
        }
      }
      await sleep(400);
      return;
    }

    case 'capture_photo': {
      await tapEl(await waitFor(ghostSel('camera.sample')), false);
      ui().setDraft((d) => ({ ...d, photo: e.value?.startsWith('/') ? e.value : SAMPLE_RECEIPT_URL, ocr: e.context ?? SAMPLE_RECEIPT_TEXT }));
      await sleep(700);
      return;
    }
  }
}

export async function playSample(scenario: ScenarioId) {
  const my = ++token;
  const trace = SAMPLE_TRACES[scenario];
  startTeaching(scenario);
  useUI.getState().set({ ghost: true, mobileView: 'phone', app: 'kriyanta', kScreen: 'teach' });
  await sleep(900);
  const lastChat: { name?: string } = {};
  for (const ev of trace.events) {
    if (my !== token) return;
    await performEvent(ev, my, lastChat);
    if (my !== token) return;
    if (ev.type !== 'voice_note') {
      const { seq: _s, at: _a, ...rest } = ev;
      void _s; void _a;
      recordRaw(rest);
    }
    await sleep(120);
  }
  finger.hide();
  if (my !== token) return;
  await sleep(500);
  await stopTeaching(scenario);
}

export function stopSample() {
  token++;
  finger.hide();
  cancelTeaching();
}

export const isSamplePlaying = () => useUI.getState().ghost;
