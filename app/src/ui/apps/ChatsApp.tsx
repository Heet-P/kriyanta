import { useEffect, useMemo, useRef } from 'react';
import { motion } from 'motion/react';
import { CheckCheck, Clock, ExternalLink, Lock, Mail, SendHorizontal, X } from 'lucide-react';
import { useTeach, useWorld, SAMPLE_TRACES } from '../lib/api';
import type { ChatMessage, DemoEvent, Draft, ScenarioId } from '../lib/api';
import { useUI } from '../state';
import { sel, clockTime } from '../lib/world';
import { recordEvent } from '../lib/actions';
import { fly } from '../fx/fx';
import { AppHeader, Avatar } from './AppHeader';
import { segment } from './segment';
import { Mark } from '../lib/meta';

export interface Thread { from: string; phone?: string; messages: ChatMessage[]; last: ChatMessage }

export function threadsOf(chats: ChatMessage[]): Thread[] {
  const map = new Map<string, Thread>();
  for (const m of [...chats].sort((a, b) => a.at - b.at)) {
    const t = map.get(m.from) ?? { from: m.from, phone: m.phone, messages: [], last: m };
    t.messages.push(m);
    t.last = m;
    t.phone = t.phone ?? m.phone;
    map.set(m.from, t);
  }
  return [...map.values()].sort((a, b) => b.last.at - a.last.at);
}

const digits = (s?: string) => (s ?? '').replace(/\D/g, '').slice(-10);
export function draftMatches(d: Draft, t: Thread) {
  if (d.channel !== 'whatsapp') return false;
  const dd = digits(d.to);
  if (dd.length >= 8 && dd === digits(t.phone)) return true;
  const a = d.to.trim().toLowerCase();
  const b = t.from.toLowerCase();
  // No number in the order: the draft belongs to the chat whose name it greets.
  if (!a) return !!b && d.text.toLowerCase().includes(b);
  if (dd.length >= 8 || /\d/.test(b)) return false; // numbers only match numbers
  return a === b || a.includes(b) || b.includes(a) || b.split(' ')[0] === a.split(' ')[0];
}

export function ChatsApp() {
  const chatsRaw = useWorld((s: any) => s.chats);
  const draftsRaw = useWorld((s: any) => s.drafts);
  const openChat = useUI((s) => s.openChat);
  const set = useUI((s) => s.set);
  const threads = useMemo(() => threadsOf(sel.chats({ chats: chatsRaw })), [chatsRaw]);
  const drafts = useMemo(() => sel.drafts({ drafts: draftsRaw }), [draftsRaw]);
  const thread = threads.find((t) => t.from === openChat);

  if (thread) return <ThreadView thread={thread} drafts={drafts.filter((d) => draftMatches(d, thread))} onBack={() => set({ openChat: null })} />;

  const open = (t: Thread) => {
    set({ openChat: t.from });
    const lastIn = t.messages[t.messages.length - 1];
    recordEvent({ app: 'chats', type: 'read_message', target: `chat:${t.from}`, value: lastIn.text, context: t.from });
  };

  const emails = drafts.filter((d) => d.channel === 'email');
  return (
    <div className="app chats">
      <AppHeader app="chats" sub={`${threads.length} conversations`} right={<NewEmailButton />} />
      <EmailCompose />
      {emails.length > 0 && (
        <section className="email-drafts">
          <h3 className="app-h"><Mail size={13} /> Email drafts</h3>
          {emails.map((d) => (
            <div key={d.id} className={`email-card${d.sent ? ' is-sent' : ''}`} data-draft={d.id}>
              <div className="email-to"><span>To</span> {d.to}</div>
              <p>{d.text}</p>
              <span className="draft-foot">
                {d.sent ? <span className="draft-state draft-state--sent"><CheckCheck size={14} /> Sent</span> : <span className="draft-state"><Lock size={12} /> Waiting for your approval</span>}
                {d.link && <a className="draft-link" href={d.link} target="_blank" rel="noreferrer">Open in mail <ExternalLink size={12} /></a>}
              </span>
            </div>
          ))}
        </section>
      )}
      <ul className="chat-list">
        {threads.map((t) => {
          const hasDraft = drafts.some((d) => draftMatches(d, t) && !d.sent);
          return (
            <li key={t.from}>
              <button className="chat-row" onClick={() => open(t)} data-ghost={`chat:${t.from}`}>
                <Avatar name={t.from} />
                <span className="chat-row-main">
                  <span className="chat-row-top">
                    <strong>{t.from}</strong>
                    <span className="chat-time num">{clockTime(t.last.at)}</span>
                  </span>
                  <span className="chat-snippet">
                    {hasDraft ? <><span className="draft-tag">Draft</span> waiting for approval</> : t.last.text}
                  </span>
                </span>
              </button>
            </li>
          );
        })}
      </ul>
    </div>
  );
}

function ThreadView({ thread, drafts, onBack }: { thread: Thread; drafts: Draft[]; onBack: () => void }) {
  const recording = useTeach((s: any) => s.recording) as boolean;
  const events = useTeach((s: any) => s.events) as DemoEvent[] | undefined;
  const teachScenario = useTeach((s: any) => s.scenario) as ScenarioId | undefined;
  const catalogRaw = useWorld((s: any) => s.catalog);
  const catalog = useMemo(() => sel.catalog({ catalog: catalogRaw }), [catalogRaw]);
  const ghost = useUI((s) => s.ghost);
  const replies = useUI((s) => s.draft.replies[thread.from]) ?? [];
  const reply = useUI((s) => s.draft.reply[thread.from]) ?? '';
  const setDraft = useUI((s) => s.setDraft);
  const set = useUI((s) => s.set);
  const highlight = useUI((s) => s.highlight);
  const scroller = useRef<HTMLDivElement>(null);

  const selected = useMemo(() => new Set((events ?? []).filter((e) => e.type === 'select_text' && e.value).map((e) => e.value!.toLowerCase())), [events]);
  const forced = useMemo(() => {
    const sc = teachScenario;
    if (!sc) return [] as string[];
    return (SAMPLE_TRACES[sc]?.events ?? []).filter((e) => e.type === 'select_text' && e.value).map((e) => e.value!);
  }, [teachScenario]);

  useEffect(() => {
    const el = scroller.current;
    if (el) el.scrollTop = el.scrollHeight;
  }, [replies.length, drafts.length, thread.messages.length]);

  const tapChip = (value: string, el: HTMLElement, context: string) => {
    if (!recording || ghost) return;
    recordEvent({ app: 'chats', type: 'select_text', target: 'message', value, context });
    set({ clipboard: value });
    fly(value, el, document.querySelector('[data-ghost="clipboard"]'));
  };

  const send = () => {
    const text = reply.trim();
    if (!text) return;
    recordEvent({ app: 'chats', type: 'compose_message', target: `whatsapp:${thread.phone ?? thread.from}`, value: text });
    setDraft((d) => ({ ...d, reply: { ...d.reply, [thread.from]: '' }, replies: { ...d.replies, [thread.from]: [...(d.replies[thread.from] ?? []), text] } }));
  };

  return (
    <div className="app chats">
      <AppHeader app="chats" title={thread.from} sub={thread.phone ?? 'Customer'} onBack={onBack} avatar={<Avatar name={thread.from} size={32} />} />
      <div className="thread" ref={scroller}>
        <div className="thread-day">Today</div>
        {thread.messages.map((m) => (
          <div key={m.id} className="bubble bubble--in">
            <p>
              {recording
                ? segment(m.text, catalog, forced).map((s, i) =>
                    s.chip ? (
                      <button
                        key={i}
                        className={`chip${selected.has(s.text.toLowerCase()) ? ' is-picked' : ''}`}
                        data-ghost-chip={s.text.toLowerCase()}
                        onClick={(e) => tapChip(s.text, e.currentTarget, m.text)}
                      >{s.text}</button>
                    ) : <span key={i}>{s.text}</span>)
                : m.text}
            </p>
            <span className="bubble-time num">{clockTime(m.at)}</span>
          </div>
        ))}
        {replies.map((r, i) => (
          <motion.div key={`r${i}`} className="bubble bubble--out" initial={{ opacity: 0, y: 8 }} animate={{ opacity: 1, y: 0 }}>
            <p>{r}</p>
            <span className="bubble-time num">now <CheckCheck size={13} /></span>
          </motion.div>
        ))}
        {drafts.map((d) => (
          <motion.div
            key={d.id}
            className={`bubble bubble--out bubble--draft${d.sent ? ' is-sent' : ''}${highlight?.draftId === d.id ? ' is-new' : ''}`}
            initial={{ opacity: 0, y: 14, scale: 0.98 }}
            animate={{ opacity: 1, y: 0, scale: 1 }}
            transition={{ duration: 0.42, ease: [0.16, 1, 0.3, 1] }}
            data-draft={d.id}
          >
            <span className="draft-by"><Mark size={14} /> Prepared by Kriyanta</span>
            <p>{d.text}</p>
            <span className="draft-foot">
              {d.sent
                ? <span className="draft-state draft-state--sent"><CheckCheck size={14} /> Sent</span>
                : <span className="draft-state"><Lock size={12} /> Waiting for your approval</span>}
              {d.link && (
                <a className="draft-link" href={d.link} target="_blank" rel="noreferrer">
                  Open in WhatsApp <ExternalLink size={12} />
                </a>
              )}
            </span>
          </motion.div>
        ))}
        {drafts.length === 0 && replies.length === 0 && !recording && (
          <div className="thread-hint"><Clock size={13} /> Replies Kriyanta prepares appear here for approval.</div>
        )}
      </div>
      <form className="composer" onSubmit={(e) => { e.preventDefault(); send(); }}>
        <textarea
          rows={1}
          value={reply}
          onChange={(e) => setDraft((d) => ({ ...d, reply: { ...d.reply, [thread.from]: e.target.value } }))}
          onKeyDown={(e) => { if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); send(); } }}
          placeholder="Message"
          aria-label="Message"
          data-ghost="chats.composer"
        />
        <button type="submit" className="composer-send" aria-label="Send" data-ghost="chats.send"><SendHorizontal size={18} /></button>
      </form>
    </div>
  );
}

function NewEmailButton() {
  const recording = useTeach((s: any) => s.recording) as boolean;
  const email = useUI((s) => s.draft.email);
  const setDraft = useUI((s) => s.setDraft);
  if (!recording || email) return null;
  return (
    <button className="app-head-btn" onClick={() => setDraft((d) => ({ ...d, email: { to: '', body: '' } }))} data-ghost="chats.newemail">
      <Mail size={15} /> Email
    </button>
  );
}

function EmailCompose() {
  const email = useUI((s) => s.draft.email);
  const ghost = useUI((s) => s.ghost);
  const setDraft = useUI((s) => s.setDraft);
  if (!email) return null;
  const upd = (p: Partial<NonNullable<typeof email>>) => setDraft((d) => ({ ...d, email: { ...d.email!, ...p } }));
  const send = () => {
    if (!email.to.trim() || !email.body.trim() || ghost) return;
    recordEvent({ app: 'chats', type: 'compose_message', target: `email:${email.to.trim()}`, value: email.body.trim() }, 'Email written');
    upd({ sent: true });
  };
  return (
    <motion.form className="email-compose" initial={{ opacity: 0, y: -8 }} animate={{ opacity: 1, y: 0 }} onSubmit={(e) => { e.preventDefault(); send(); }}>
      <div className="email-compose-head">
        <strong><Mail size={14} /> New email</strong>
        <button type="button" onClick={() => setDraft((d) => ({ ...d, email: undefined }))} aria-label="Close"><X size={16} /></button>
      </div>
      <label className="field"><span>To</span><input value={email.to} onChange={(e) => upd({ to: e.target.value })} inputMode="email" data-ghost="email.to" /></label>
      <label className="field"><span>Message</span><textarea rows={3} value={email.body} onChange={(e) => upd({ body: e.target.value })} data-ghost="email.body" /></label>
      <button type="submit" className={`btn btn--block ${email.sent ? 'btn--done' : 'btn--yellow'}`} disabled={email.sent} data-ghost="email.send">
        <SendHorizontal size={15} /> {email.sent ? 'Written' : 'Done'}
      </button>
    </motion.form>
  );
}
