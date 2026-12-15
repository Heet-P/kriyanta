import { useMemo } from 'react';
import { motion } from 'motion/react';
import { CalendarPlus } from 'lucide-react';
import { useTeach, useWorld } from '../lib/api';
import { useUI } from '../state';
import { sel } from '../lib/world';
import { recordEvent } from '../lib/actions';
import { AppHeader } from './AppHeader';

export const CAL_FIELDS = [
  { key: 'title', label: 'Title', type: 'text' },
  { key: 'date', label: 'Date', type: 'text' },
  { key: 'attendee', label: 'Invite', type: 'text' },
] as const;

export function CalendarApp() {
  const raw = useWorld((s: any) => s.calendar);
  const events = useMemo(() => sel.calendar({ calendar: raw }).sort((a, b) => a.date.localeCompare(b.date)), [raw]);
  const recording = useTeach((s: any) => s.recording) as boolean;
  const ghost = useUI((s) => s.ghost);
  const highlight = useUI((s) => s.highlight);
  const fields = useUI((s) => s.draft.calendar) ?? {};
  const created = useUI((s) => s.draft.calendarCreated);
  const setDraft = useUI((s) => s.setDraft);

  const groups = new Map<string, typeof events>();
  for (const e of events) groups.set(e.date.slice(0, 10), [...(groups.get(e.date.slice(0, 10)) ?? []), e]);

  const commit = (k: string, v: string) => {
    if (ghost || !v.trim()) return;
    recordEvent({ app: 'calendar', type: 'fill_field', target: `calendar.field:${k}`, value: v.trim() });
  };
  const create = () => {
    if (ghost || !fields.title) return;
    setDraft((d) => ({ ...d, calendarCreated: true }));
    recordEvent({ app: 'calendar', type: 'create_document', target: 'calendar.event', value: fields.title }, 'Event created');
  };

  return (
    <div className="app calendar">
      <AppHeader app="calendar" sub={new Date().toLocaleDateString('en-IN', { month: 'long', year: 'numeric' })} />
      <div className="cal-scroll">
        {recording && (
          <form className="cal-new" onSubmit={(e) => { e.preventDefault(); create(); }}>
            <strong>New event</strong>
            {CAL_FIELDS.map((f) => (
              <label key={f.key} className="field">
                <span>{f.label}</span>
                <input
                  value={fields[f.key] ?? ''}
                  onChange={(e) => setDraft((d) => ({ ...d, calendar: { ...(d.calendar ?? {}), [f.key]: e.target.value } }))}
                  onBlur={(e) => commit(f.key, e.target.value)}
                  data-ghost={`calendar.field:${f.key}`}
                />
              </label>
            ))}
            <button className={`btn btn--block ${created ? 'btn--done' : 'btn--yellow'}`} type="submit" disabled={Boolean(created)} data-ghost="calendar.create">
              <CalendarPlus size={15} /> {created ? 'Event created' : 'Create event'}
            </button>
          </form>
        )}
        {events.length === 0 && !recording && <p className="app-empty">No events yet. The events workflow adds one for each registration.</p>}
        {[...groups.entries()].map(([day, list]) => {
          const d = new Date(day);
          const valid = !Number.isNaN(d.getTime());
          return (
            <section key={day} className="cal-day">
              <div className="cal-date">
                <span className="cal-dow">{valid ? d.toLocaleDateString('en-IN', { weekday: 'short' }) : ''}</span>
                <span className="cal-dnum num">{valid ? d.getDate() : day}</span>
              </div>
              <ul>
                {list.map((e) => (
                  <motion.li
                    key={e.id}
                    className={`cal-ev${highlight?.eventId === e.id ? ' is-new' : ''}`}
                    initial={highlight?.eventId === e.id ? { opacity: 0, x: 20 } : false}
                    animate={{ opacity: 1, x: 0 }}
                  >
                    <strong>{e.title}</strong>
                    <small>{e.attendee}{e.date.length > 10 ? ` · ${e.date.slice(11, 16)}` : ''}</small>
                  </motion.li>
                ))}
              </ul>
            </section>
          );
        })}
      </div>
    </div>
  );
}
