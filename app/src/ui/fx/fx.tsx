/* Explanatory motion: values that fly from where they were read to where they
   are written, and the ghost finger used by "Watch sample demonstration". */
import { create } from 'zustand';
import { AnimatePresence, motion } from 'motion/react';

interface Flight { id: number; text: string; from: DOMRect; to: DOMRect; tone: 'yellow' | 'green' }
interface FxState {
  flights: Flight[];
  finger: { x: number; y: number; visible: boolean; taps: number; dur: number };
}
export const useFx = create<FxState>(() => ({
  flights: [],
  finger: { x: 0, y: 0, visible: false, taps: 0, dur: 0.6 },
}));

let fid = 0;
const rectOf = (t: Element | DOMRect | null | undefined) =>
  !t ? null : t instanceof DOMRect ? t : (t as Element).getBoundingClientRect();

export function fly(text: string, from: Element | DOMRect | null | undefined, to: Element | DOMRect | null | undefined, tone: Flight['tone'] = 'yellow') {
  const a = rectOf(from);
  const b = rectOf(to);
  if (!a || !b || !text) return;
  if (window.matchMedia('(prefers-reduced-motion: reduce)').matches) return;
  const f: Flight = { id: ++fid, text, from: a, to: b, tone };
  useFx.setState((s) => ({ flights: [...s.flights, f] }));
  window.setTimeout(() => useFx.setState((s) => ({ flights: s.flights.filter((x) => x.id !== f.id) })), 1100);
}

export const sleep = (ms: number) => new Promise<void>((r) => window.setTimeout(r, ms));

export const finger = {
  async moveTo(el: Element | null, opts: { dur?: number } = {}) {
    if (!el) return;
    el.scrollIntoView?.({ block: 'nearest', inline: 'nearest' });
    await sleep(30);
    const r = el.getBoundingClientRect();
    const cur = useFx.getState().finger;
    const x = r.left + Math.min(r.width / 2, 60);
    const y = r.top + r.height / 2;
    const dist = Math.hypot(x - cur.x, y - cur.y);
    const dur = opts.dur ?? (cur.visible ? Math.min(0.75, 0.28 + dist / 1400) : 0.01);
    useFx.setState({ finger: { ...cur, x, y, visible: true, dur } });
    await sleep(dur * 1000 + 60);
  },
  async tap() {
    const cur = useFx.getState().finger;
    useFx.setState({ finger: { ...cur, taps: cur.taps + 1 } });
    await sleep(230);
  },
  hide() {
    const cur = useFx.getState().finger;
    useFx.setState({ finger: { ...cur, visible: false } });
  },
};

export function FxLayer() {
  const flights = useFx((s) => s.flights);
  const f = useFx((s) => s.finger);
  return (
    <div className="fx-layer" aria-hidden="true">
      {flights.map((fl) => {
        const x0 = fl.from.left + fl.from.width / 2;
        const y0 = fl.from.top + fl.from.height / 2;
        const x1 = fl.to.left + fl.to.width / 2;
        const y1 = fl.to.top + fl.to.height / 2;
        const lift = Math.min(140, Math.abs(x1 - x0) * 0.25 + 50);
        return (
          <motion.div
            key={fl.id}
            className={`fx-flight fx-${fl.tone}`}
            initial={{ x: x0, y: y0, scale: 0.9, opacity: 0 }}
            animate={{
              x: [x0, (x0 + x1) / 2, x1],
              y: [y0, Math.min(y0, y1) - lift, y1],
              scale: [0.9, 1.08, 0.92],
              opacity: [0, 1, 1, 0],
            }}
            transition={{ duration: 0.95, ease: [0.45, 0, 0.2, 1], times: [0, 0.5, 1], opacity: { times: [0, 0.12, 0.85, 1], duration: 0.95 } }}
          >
            {fl.text}
          </motion.div>
        );
      })}
      <AnimatePresence>
        {f.visible && (
          <motion.div
            className="ghost-finger"
            initial={{ opacity: 0, x: f.x, y: f.y, scale: 1.4 }}
            animate={{ opacity: 1, x: f.x, y: f.y, scale: 1 }}
            exit={{ opacity: 0, scale: 1.3 }}
            transition={{ duration: f.dur, ease: [0.22, 1, 0.36, 1], opacity: { duration: 0.2 } }}
          >
            <motion.span
              key={f.taps}
              className="ghost-ripple"
              initial={{ scale: 0.4, opacity: f.taps ? 0.9 : 0 }}
              animate={{ scale: 2.4, opacity: 0 }}
              transition={{ duration: 0.5, ease: 'easeOut' }}
            />
            <motion.span
              key={`dot-${f.taps}`}
              className="ghost-dot"
              initial={{ scale: f.taps ? 0.72 : 1 }}
              animate={{ scale: 1 }}
              transition={{ duration: 0.22 }}
            />
          </motion.div>
        )}
      </AnimatePresence>
    </div>
  );
}
