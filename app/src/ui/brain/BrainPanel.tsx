import { AnimatePresence, motion } from 'motion/react';
import { useTeach, useWorld } from '../lib/api';
import { useUI } from '../state';
import type { BrainTab } from '../state';
import { TraceView } from './TraceView';
import { AnalysisView } from './AnalysisView';
import { RouteView } from './RouteView';
import { RunView } from './RunView';
import { HistoryView } from './HistoryView';
import { useActiveRun } from '../phone/Overlays';

const TABS: { id: BrainTab; hi: string; en: string }[] = [
  { id: 'trace', hi: 'सिखाएँ', en: 'Teach' },
  { id: 'analysis', hi: 'समझ', en: 'Understand' },
  { id: 'route', hi: 'मार्ग', en: 'Workflow' },
  { id: 'run', hi: 'चलाएँ', en: 'Run' },
  { id: 'history', hi: 'इतिहास', en: 'History' },
];

export function BrainTabs() {
  const tab = useUI((s) => s.brainTab);
  const set = useUI((s) => s.set);
  const recording = useTeach((s: any) => s.recording) as boolean;
  const a = useUI((s) => s.analysis);
  const { run } = useActiveRun();
  const runs = useWorld((s: any) => Object.keys(s.runs ?? {}).length) as number;
  const status: Partial<Record<BrainTab, string>> = {
    trace: recording ? 'rec' : '',
    analysis: a.status === 'compiling' ? 'busy' : a.clarifications.some((c) => !c.answer) ? 'ask' : '',
    run: run && (run.state === 'RUNNING' || run.state.startsWith('WAITING')) ? (run.state.startsWith('WAITING') ? 'ask' : 'busy') : '',
  };
  return (
    <nav className="brain-tabs" role="tablist" aria-label="Kriyanta brain">
      {TABS.map((t, i) => (
        <button key={t.id} role="tab" aria-selected={tab === t.id} className={`btab${tab === t.id ? ' is-on' : ''}`} onClick={() => set({ brainTab: t.id })} data-testid={`tab-${t.id}`}>
          <span className="btab-n num">{i + 1}</span>
          <span className="btab-text">
            <span className="btab-hi dev">{t.hi}</span>
            <span className="btab-en">{t.en}{t.id === 'history' && runs > 0 ? <span className="btab-count num">{runs}</span> : null}</span>
          </span>
          {status[t.id] && <span className={`btab-dot dot--${status[t.id]}`} aria-hidden="true" />}
          {tab === t.id && <motion.span layoutId="btab-bar" className="btab-bar" transition={{ duration: 0.25, ease: [0.16, 1, 0.3, 1] }} />}
        </button>
      ))}
    </nav>
  );
}

export function BrainBody() {
  const tab = useUI((s) => s.brainTab);
  return (
    <div className="brain-body">
      <AnimatePresence mode="wait" initial={false}>
        <motion.div
          key={tab}
          className="brain-view"
          role="tabpanel"
          initial={{ opacity: 0, y: 8 }}
          animate={{ opacity: 1, y: 0 }}
          exit={{ opacity: 0, y: -4 }}
          transition={{ duration: 0.2, ease: [0.16, 1, 0.3, 1] }}
        >
          {tab === 'trace' && <TraceView />}
          {tab === 'analysis' && <AnalysisView />}
          {tab === 'route' && <RouteView />}
          {tab === 'run' && <RunView />}
          {tab === 'history' && <HistoryView />}
        </motion.div>
      </AnimatePresence>
    </div>
  );
}

export function BrainPanel() {
  return (
    <section className="brain" aria-label="Kriyanta brain">
      <BrainTabs />
      <BrainBody />
    </section>
  );
}
