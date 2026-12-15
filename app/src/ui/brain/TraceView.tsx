import { useEffect, useRef } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { ArrowRight, Mic, Play, Square, Hand } from 'lucide-react';
import { useTeach } from '../lib/api';
import type { DemoEvent, ScenarioId } from '../lib/api';
import { useUI, SCENARIOS } from '../state';
import { AppGlyph, APPS, EVENT_LABEL } from '../lib/meta';
import { startTeaching, stopTeaching, scenarioFirstApp } from '../lib/actions';
import { playSample, stopSample } from '../fx/ghost';
import { RecPill } from '../phone/Phone';

export function TraceView() {
  const recording = useTeach((s: any) => s.recording) as boolean;
  const liveEvents = useTeach((s: any) => s.events) as DemoEvent[];
  const narration = useTeach((s: any) => s.narration) as string[];
  const a = useUI((s) => s.analysis);
  const events = recording ? liveEvents : a.trace?.events ?? [];
  if (!recording && events.length === 0) return <TraceIntro />;
  return <TraceList events={events} narration={recording ? narration : a.trace?.narration ? [a.trace.narration] : []} live={recording} />;
}

function TraceIntro() {
  const scenario = useUI((s) => s.scenario);
  const set = useUI((s) => s.set);
  return (
    <div className="intro">
      <div className="intro-copy">
        <p className="intro-hi dev">एक बार करके दिखाइए</p>
        <h2>Show it once.<br />Kriyanta does it every time after.</h2>
        <p className="intro-lede">
          Do a task on the phone the way you always do. Kriyanta works out what changes each time and what stays the same,
          builds a checked workflow, and runs it on every new message, asking you before anything leaves the phone.
        </p>
      </div>

      <ol className="intro-route" aria-label="How it works">
        {[
          { hi: 'सिखाएँ', en: 'Teach', d: 'You do it once, out loud' },
          { hi: 'समझें', en: 'Review', d: 'See what it learned' },
          { hi: 'चलाएँ', en: 'Run', d: 'New orders, done for you' },
        ].map((s, i) => (
          <li key={s.en} className="intro-stop">
            <span className="intro-board">
              <span className="dev">{s.hi}</span>
              <strong>{s.en}</strong>
            </span>
            <small>{s.d}</small>
            {i < 2 && <span className="intro-track" aria-hidden="true" />}
          </li>
        ))}
      </ol>

      <div className="intro-pick" role="radiogroup" aria-label="Task to teach">
        {(Object.keys(SCENARIOS) as ScenarioId[]).map((id) => (
          <button key={id} role="radio" aria-checked={scenario === id} className={`seg${scenario === id ? ' is-on' : ''}`} onClick={() => set({ scenario: id })}>
            <span className="dev">{SCENARIOS[id].hi}</span> {SCENARIOS[id].title}
          </button>
        ))}
      </div>

      <div className="intro-actions">
        <button className="btn btn--yellow btn--xl" onClick={() => playSample(scenario)} data-testid="watch-sample">
          <Play size={18} fill="currentColor" /> Watch sample demonstration
        </button>
        <button className="btn btn--line btn--xl" onClick={() => { startTeaching(scenario); useUI.getState().go(scenarioFirstApp(scenario)); }}>
          <Hand size={18} /> Teach it myself
        </button>
        <button className="btn btn--line btn--xl btn--voice" onClick={() => useUI.getState().go('kriyanta', { kScreen: 'voice', mobileView: 'phone' })} data-testid="voice-start">
          <Mic size={18} /> <span className="dev">बस बोलो</span> Just tell me
        </button>
      </div>
      <p className="intro-note">{SCENARIOS[scenario].blurb}. The sample takes about 30 seconds.</p>
    </div>
  );
}

function TraceList({ events, narration, live }: { events: DemoEvent[]; narration: string[]; live: boolean }) {
  const ghost = useUI((s) => s.ghost);
  const scenario = useTeach((s: any) => s.scenario) as ScenarioId | null;
  const list = useRef<HTMLOListElement>(null);
  const set = useUI((s) => s.set);
  const a = useUI((s) => s.analysis);
  useEffect(() => {
    const el = list.current;
    if (el) el.scrollTo({ top: el.scrollHeight, behavior: 'smooth' });
  }, [events.length]);
  return (
    <div className="trace">
      <header className="view-head">
        <div>
          <p className="view-hi dev">रिकॉर्डिंग</p>
          <h2>{live ? 'Watching this session' : 'Demonstration'}</h2>
          <p className="view-sub">
            {scenario && live ? SCENARIOS[scenario].title + ' · ' : ''}
            <span className="num">{events.length}</span> steps recorded{narration.length ? ' · narrated' : ''}
          </p>
        </div>
        <div className="view-actions">
          {live ? (
            <>
              <RecPill />
              <button className="btn btn--stop" onClick={() => (ghost ? stopSample() : stopTeaching())}>
                <Square size={12} fill="currentColor" /> {ghost ? 'Stop sample' : 'Done, learn it'}
              </button>
            </>
          ) : (
            <button className="btn btn--yellow" onClick={() => set({ brainTab: 'analysis' })} disabled={a.status === 'idle'}>
              What it understood <ArrowRight size={16} />
            </button>
          )}
        </div>
      </header>
      <div className="trace-body">
        <ol className="trace-list" ref={list}>
          <AnimatePresence initial={false}>
            {events.map((e) => (
              <motion.li
                key={e.seq}
                className={`tr-row tr--${e.type}`}
                initial={{ opacity: 0, x: -14, backgroundColor: 'rgba(246,195,0,0.22)' }}
                animate={{ opacity: 1, x: 0, backgroundColor: 'rgba(246,195,0,0)' }}
                transition={{ duration: 0.42, ease: [0.16, 1, 0.3, 1], backgroundColor: { duration: 1.4 } }}
                layout="position"
              >
                <span className="tr-seq num">{String(e.seq).padStart(2, '0')}</span>
                <span className="tr-app" style={{ ['--tint' as string]: APPS[e.app]?.tint }}><AppGlyph app={e.app} size={13} /></span>
                <span className="tr-main">
                  <span className="tr-label">
                    {EVENT_LABEL[e.type]}
                    {e.type === 'open_app' ? <> {APPS[e.app]?.label}</> : null}
                  </span>
                  {e.value && e.type !== 'open_app' && (
                    <span className={`tr-value${e.type === 'voice_note' ? ' tr-value--said' : ''}`}>
                      {e.type === 'voice_note' ? <Mic size={12} /> : null}
                      {e.value}
                    </span>
                  )}
                </span>
                {e.target && e.type !== 'voice_note' && <span className="tr-target mono">{e.target}</span>}
              </motion.li>
            ))}
          </AnimatePresence>
          {live && <li className="tr-cursor"><span className="rec-dot" /> listening for the next step…</li>}
        </ol>
      </div>
    </div>
  );
}
