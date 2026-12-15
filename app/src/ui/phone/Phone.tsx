import { useEffect, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { BatteryFull, ShieldCheck, Signal, Wifi } from 'lucide-react';
import { useTeach } from '../lib/api';
import { useUI } from '../state';
import type { AppKey } from '../state';
import { APPS, AppGlyph, DOCK_ORDER } from '../lib/meta';
import { recordEvent } from '../lib/actions';
import { KriyantaApp } from './KriyantaApp';
import { ChatsApp } from '../apps/ChatsApp';
import { CatalogApp } from '../apps/CatalogApp';
import { SheetApp } from '../apps/SheetApp';
import { InvoiceApp } from '../apps/InvoiceApp';
import { CameraApp } from '../apps/CameraApp';
import { CalendarApp } from '../apps/CalendarApp';
import { TeachControls } from './TeachControls';
import { PhoneOverlays, RunPill } from './Overlays';

export function useClock() {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    const t = window.setInterval(() => setNow(Date.now()), 1000);
    return () => window.clearInterval(t);
  }, []);
  return now;
}

export function RecPill({ compact }: { compact?: boolean }) {
  const recording = useTeach((s: any) => s.recording) as boolean;
  const startedAt = useUI((s) => s.teachStartedAt);
  const ghost = useUI((s) => s.ghost);
  const now = useClock();
  if (!recording || !startedAt) return null;
  const secs = Math.max(0, Math.floor((now - startedAt) / 1000));
  const mm = String(Math.floor(secs / 60)).padStart(2, '0');
  const ss = String(secs % 60).padStart(2, '0');
  return (
    <span className={`rec-pill${compact ? ' rec-pill--compact' : ''}`} role="status" aria-label={`Recording, ${mm}:${ss}`}>
      <span className="rec-dot" />
      <span>REC</span>
      <span className="num">{mm}:{ss}</span>
      {ghost && !compact && <span className="rec-sample">sample</span>}
    </span>
  );
}

function StatusBar() {
  const now = useClock();
  const recording = useTeach((s: any) => s.recording) as boolean;
  const t = new Date(now).toLocaleTimeString('en-IN', { hour: '2-digit', minute: '2-digit', hour12: false });
  return (
    <div className="statusbar">
      <span className="sb-time num">{t}</span>
      <span className="sb-camera" aria-hidden="true" />
      <span className="sb-right">
        {recording ? <RecPill compact /> : null}
        <Signal size={14} strokeWidth={2.4} />
        <Wifi size={14} strokeWidth={2.4} />
        <BatteryFull size={17} strokeWidth={2} />
      </span>
    </div>
  );
}

function PrivacyBanner() {
  const recording = useTeach((s: any) => s.recording) as boolean;
  const ghost = useUI((s) => s.ghost);
  return (
    <AnimatePresence initial={false}>
      {recording && (
        <motion.div
          className="privacy-banner"
          initial={{ height: 0, opacity: 0 }}
          animate={{ height: 'auto', opacity: 1 }}
          exit={{ height: 0, opacity: 0 }}
          transition={{ duration: 0.25, ease: [0.16, 1, 0.3, 1] }}
        >
          <div className="privacy-inner">
            <ShieldCheck size={15} strokeWidth={2.4} />
            <span>{ghost ? 'Sample demonstration. Kriyanta is learning from it.' : 'Kriyanta is watching only this session, only these apps.'}</span>
          </div>
        </motion.div>
      )}
    </AnimatePresence>
  );
}

function Dock() {
  const app = useUI((s) => s.app);
  const go = useUI((s) => s.go);
  const sheetName = useUI((s) => s.sheetName);
  const open = (a: AppKey) => {
    if (a !== app && a !== 'kriyanta') recordEvent(a === 'sheet' ? { app: a, type: 'open_app', target: `sheet:${sheetName ?? 'Orders'}` } : { app: a, type: 'open_app' });
    go(a, a === 'chats' ? { openChat: null } : undefined);
  };
  return (
    <nav className="dock" aria-label="Apps">
      {DOCK_ORDER.map((a) => (
        <button
          key={a}
          className={`dock-btn${a === app ? ' is-on' : ''}`}
          onClick={() => open(a)}
          data-ghost={`dock:${a}`}
          aria-label={APPS[a].label}
          aria-current={a === app ? 'page' : undefined}
          style={{ ['--tint' as string]: APPS[a].tint }}
        >
          <span className={`dock-tile${a === 'kriyanta' ? ' dock-tile--k' : ''}`}><AppGlyph app={a} size={19} /></span>
          <span className="dock-label">{APPS[a].label}</span>
        </button>
      ))}
    </nav>
  );
}

function CurrentApp() {
  const app = useUI((s) => s.app);
  switch (app) {
    case 'chats': return <ChatsApp />;
    case 'catalog': return <CatalogApp />;
    case 'sheet': return <SheetApp />;
    case 'invoice': return <InvoiceApp />;
    case 'camera': return <CameraApp />;
    case 'calendar': return <CalendarApp />;
    default: return <KriyantaApp />;
  }
}

export function Phone({ framed }: { framed: boolean }) {
  const app = useUI((s) => s.app);
  return (
    <div className={framed ? 'device' : 'device device--bare'}>
      <div className="screen" id="phone-screen">
        {framed && <StatusBar />}
        <PrivacyBanner />
        <RunPill />
        <main className="screen-app" data-app={app}>
          <AnimatePresence mode="popLayout" initial={false}>
            <motion.div
              key={app}
              className="app-pane"
              initial={{ opacity: 0, x: 18 }}
              animate={{ opacity: 1, x: 0 }}
              exit={{ opacity: 0, x: -12 }}
              transition={{ duration: 0.2, ease: [0.16, 1, 0.3, 1] }}
            >
              <CurrentApp />
            </motion.div>
          </AnimatePresence>
        </main>
        <TeachControls />
        <Dock />
        <PhoneOverlays />
      </div>
    </div>
  );
}
