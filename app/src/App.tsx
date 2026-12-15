import { useEffect, useLayoutEffect, useRef, useState } from 'react';
import { Cpu, RotateCcw, Smartphone, Sparkles, BrainCircuit } from 'lucide-react';
import './App.css';
import './ui/styles/phone.css';
import './ui/styles/apps.css';
import './ui/styles/brain.css';
import { useWorld, resetWorld } from './ui/lib/api';
import { useUI } from './ui/state';
import { Phone, RecPill } from './ui/phone/Phone';
import { BrainPanel, BrainTabs, BrainBody } from './ui/brain/BrainPanel';
import { FxLayer } from './ui/fx/fx';
import { Mark } from './ui/lib/meta';
import { setOffline } from './ui/lib/actions';
import { useRunFollower } from './ui/lib/follow';
import { useActiveRun } from './ui/phone/Overlays';

function useWide() {
  const q = '(min-width: 900px)';
  const [wide, setWide] = useState(() => window.matchMedia(q).matches);
  useEffect(() => {
    const m = window.matchMedia(q);
    const on = () => setWide(m.matches);
    m.addEventListener('change', on);
    return () => m.removeEventListener('change', on);
  }, []);
  return wide;
}

/** Web Share Target: /share?text=… opens a run with the shared text. */
function useShareTarget() {
  useEffect(() => {
    const url = new URL(window.location.href);
    if (url.pathname !== '/share' && !url.searchParams.has('text')) return;
    const parts = ['title', 'text', 'url'].map((k) => url.searchParams.get(k)?.trim()).filter(Boolean) as string[];
    const payload = [...new Set(parts)].join(' ');
    window.history.replaceState(null, '', '/');
    if (payload) useUI.getState().set({ sharePayload: payload, mobileView: 'phone', app: 'kriyanta', kScreen: 'home' });
  }, []);
}

function CompilerSwitch() {
  const offline = useWorld((s: any) => Boolean(s.settings?.offline));
  return (
    <button className="compiler-switch" role="switch" aria-checked={!offline} onClick={() => setOffline(!offline)} title="Which compiler learns your tasks">
      <span className={!offline ? 'is-on' : ''}><Sparkles size={13} /> Gemini</span>
      <span className={offline ? 'is-on' : ''}><Cpu size={13} /> Offline</span>
    </button>
  );
}

function ResetButton() {
  const [armed, setArmed] = useState(false);
  const set = useUI((s) => s.set);
  useEffect(() => {
    if (!armed) return;
    const t = window.setTimeout(() => setArmed(false), 3000);
    return () => window.clearTimeout(t);
  }, [armed]);
  return (
    <button
      className={`topbar-btn${armed ? ' is-armed' : ''}`}
      onClick={() => {
        if (!armed) return setArmed(true);
        resetWorld();
        set({ analysis: { status: 'idle', clarifications: [], reasoning: [] }, activeRunId: null, activeWorkflowId: null, highlight: null, brainTab: 'trace', selectedHistoryRun: null, app: 'kriyanta', kScreen: 'home', incoming: null });
        useUI.getState().resetDraft();
        setArmed(false);
      }}
    >
      <RotateCcw size={14} /> {armed ? 'Tap again to reset' : 'Reset demo'}
    </button>
  );
}

function TopBar() {
  return (
    <header className="topbar">
      <div className="brand">
        <Mark size={34} />
        <div className="brand-text">
          <div className="brand-name">Kriyanta <span className="dev">क्रियान्त</span></div>
          <div className="brand-tag">Do it once. Never do it manually again.</div>
        </div>
      </div>
      <div className="topbar-right">
        <span className="topbar-shop">Sharma Fashion House · demo shop</span>
        <CompilerSwitch />
        <ResetButton />
      </div>
    </header>
  );
}

const DEVICE_W = 414;
const DEVICE_H = 868;

function PhoneStage() {
  const ref = useRef<HTMLDivElement>(null);
  const [scale, setScale] = useState(1);
  useLayoutEffect(() => {
    const el = ref.current;
    if (!el) return;
    const ro = new ResizeObserver(() => {
      const r = el.getBoundingClientRect();
      setScale(Math.min(1.12, (r.height - 8) / DEVICE_H, (r.width - 8) / DEVICE_W));
    });
    ro.observe(el);
    return () => ro.disconnect();
  }, []);
  return (
    <div className="phone-stage" ref={ref}>
      <div className="phone-scale" style={{ width: DEVICE_W * scale, height: DEVICE_H * scale }}>
        <div style={{ transform: `scale(${scale})`, transformOrigin: 'top left', width: DEVICE_W, height: DEVICE_H }}>
          <Phone framed />
        </div>
      </div>
    </div>
  );
}

function MobileShell() {
  const view = useUI((s) => s.mobileView);
  const set = useUI((s) => s.set);
  const { run } = useActiveRun();
  const a = useUI((s) => s.analysis);
  const waiting = run?.state === 'WAITING_FOR_APPROVAL' || run?.state === 'WAITING_FOR_INPUT';
  useEffect(() => { if (waiting) set({ mobileView: 'phone' }); }, [waiting, set]);
  const brainDot = a.status === 'done' && a.clarifications.some((c) => !c.answer);
  return (
    <div className="mstage">
      <header className="mbar">
        <div className="mbar-brand"><Mark size={26} /><span>Kriyanta</span></div>
        <RecPill compact />
        <div className="mswitch" role="tablist">
          <button role="tab" aria-selected={view === 'phone'} className={view === 'phone' ? 'is-on' : ''} onClick={() => set({ mobileView: 'phone' })}><Smartphone size={15} /> Phone</button>
          <button role="tab" aria-selected={view === 'brain'} className={view === 'brain' ? 'is-on' : ''} onClick={() => set({ mobileView: 'brain' })}>
            <BrainCircuit size={15} /> Brain{brainDot && <i className="mswitch-dot" />}
          </button>
        </div>
      </header>
      <div className="mphone" hidden={view !== 'phone'}><Phone framed={false} /></div>
      {view === 'brain' && (
        <div className="mbrain">
          <BrainTabs />
          <BrainBody />
        </div>
      )}
    </div>
  );
}

export default function App() {
  const wide = useWide();
  useShareTarget();
  useRunFollower();
  return (
    <>
      {wide ? (
        <div className="stage">
          <TopBar />
          <div className="stage-main">
            <PhoneStage />
            <BrainPanel />
          </div>
        </div>
      ) : (
        <MobileShell />
      )}
      <FxLayer />
    </>
  );
}
