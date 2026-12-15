import { useEffect, useMemo, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import {
  ArrowRight, Calculator, Mic, Play, CircleCheck, CircleHelp, Cpu, Hash, LoaderCircle, MessageSquareText, Pin, Search, Sparkles, TextCursorInput,
} from 'lucide-react';
import type { LucideIcon } from 'lucide-react';
import type { VariableKind, VariableSpec, Workflow } from '../lib/api';
import { useUI } from '../state';
import { answerCompileClarification } from '../lib/actions';
import { linkClause, splitSentence } from '../lib/voice';
import { RouteGraph, stationOrder } from './RouteGraph';
import { topoLevels } from '../lib/api';
import { runSampleNow } from './RunView';

export const KIND: Record<VariableKind, { label: string; hi: string; icon: LucideIcon; d: string }> = {
  input: { label: 'From the message', hi: 'इनपुट', icon: TextCursorInput, d: 'changes every time' },
  lookup: { label: 'Looked up', hi: 'खोज', icon: Search, d: 'fetched each run' },
  derived: { label: 'Calculated', hi: 'गणना', icon: Calculator, d: 'computed from others' },
  constant: { label: 'Fixed', hi: 'स्थिर', icon: Pin, d: 'same every time' },
  generated: { label: 'New each time', hi: 'नया', icon: Hash, d: 'next number' },
  template: { label: 'Template', hi: 'साँचा', icon: MessageSquareText, d: 'built from the others' },
};

export function SourceBadge({ source }: { source?: 'gemini' | 'local' }) {
  if (!source) return null;
  return source === 'gemini'
    ? <span className="src src--gemini"><Sparkles size={13} /> Gemini proposed · compiler verified</span>
    : <span className="src src--local"><Cpu size={13} /> Offline compiler · on this phone</span>;
}

export function AnalysisView() {
  const a = useUI((s) => s.analysis);
  const set = useUI((s) => s.set);
  const focusVars = useUI((s) => s.voiceFocus?.vars ?? null);
  const [shown, setShown] = useState(0);
  const total = a.reasoning.length;

  useEffect(() => { setShown(0); }, [a.trace?.id, a.narration, a.status === 'done']);
  useEffect(() => {
    if (a.status !== 'done' || shown >= total) return;
    const t = window.setTimeout(() => setShown((n) => n + 1), shown === 0 ? 200 : 360);
    return () => window.clearTimeout(t);
  }, [a.status, shown, total]);

  if (a.status === 'idle') {
    return (
      <div className="empty-view">
        <p className="view-hi dev">समझ</p>
        <h2>Nothing to understand yet</h2>
        <p>Teach a task or watch the sample. Kriyanta will explain here which values change every time, which are looked up, and which it calculates.</p>
        <button className="btn btn--yellow" onClick={() => set({ brainTab: 'trace' })}>Go to Teach <ArrowRight size={15} /></button>
      </div>
    );
  }

  const reasoningDone = a.status === 'done' && shown >= total;
  const open = a.clarifications.filter((c) => !c.answer);

  return (
    <div className="analysis">
      <header className="view-head">
        <div>
          <p className="view-hi dev">समझ</p>
          <h2>What Kriyanta understood {a.taughtBy === 'voice' && <span className="voice-badge"><Mic size={12} strokeWidth={2.6} /> Taught by voice</span>}</h2>
          <p className="view-sub">
            {a.status === 'compiling' ? (a.taughtBy === 'voice' ? 'Listening back to what you said…' : 'Reading the demonstration…') : <>
              {a.workflow?.name} · <span className="num">{a.workflow?.variables.length ?? 0}</span> values · <span className="num">{a.workflow?.steps.length ?? 0}</span> steps
            </>}
          </p>
        </div>
        <div className="view-actions">
          <SourceBadge source={a.source} />
          {a.taughtBy === 'voice' && a.workflow?.scenario === 'orders' && reasoningDone && open.length === 0 && (
            <button className="btn btn--line" onClick={() => a.workflow && runSampleNow(a.workflow)} data-testid="voice-run-priya">
              <Play size={14} fill="currentColor" /> Save and run Priya's order
            </button>
          )}
          <button className="btn btn--yellow" disabled={!reasoningDone || open.length > 0} onClick={() => set({ brainTab: 'route' })}>
            {open.length > 0 ? `Answer ${open.length} question${open.length > 1 ? 's' : ''} first` : 'See the workflow'} <ArrowRight size={16} />
          </button>
        </div>
      </header>

      {a.taughtBy === 'voice' && a.narration && <VoiceHeard narration={a.narration} wf={a.workflow} done={a.status === 'done'} />}

      <div className="analysis-grid">
        <section className="reasoning" aria-label="Reasoning">
          <h3 className="sec-h">Reasoning</h3>
          {a.status === 'compiling' && (
            <ul className="reason-list">
              {[0, 1, 2, 3].map((i) => <li key={i} className="reason-skel" style={{ width: `${88 - i * 12}%` }} />)}
              <li className="reason-wait"><LoaderCircle size={14} className="spin" /> Matching every value to where it came from</li>
            </ul>
          )}
          {a.status === 'error' && <p className="reason-err">{a.error}</p>}
          {a.status === 'done' && (
            <ol className="reason-list">
              {a.reasoning.slice(0, shown).map((line, i) => (
                <motion.li key={i} initial={{ opacity: 0, y: 6 }} animate={{ opacity: 1, y: 0 }} transition={{ duration: 0.3 }}>
                  <span className="reason-n num">{i + 1}</span>
                  <span>{line}</span>
                </motion.li>
              ))}
              {!reasoningDone && <li className="reason-caret"><span /></li>}
            </ol>
          )}
        </section>

        <section className="vars" aria-label="Values">
          <h3 className="sec-h">Values it will fill in next time</h3>
          {a.workflow && reasoningDone ? (
            <VariableTable vars={a.workflow.variables} focus={focusVars} />
          ) : (
            <div className="vars-wait">{a.status === 'done' ? 'Listing values…' : ' '}</div>
          )}

          <AnimatePresence>
            {reasoningDone && a.clarifications.length > 0 && (
              <motion.div className="clar-list" initial={{ opacity: 0, y: 12 }} animate={{ opacity: 1, y: 0 }} transition={{ delay: 0.25 }}>
                {a.clarifications.map((c) => (
                  <div key={c.id} className={`clar${c.answer ? ' is-answered' : ''}`}>
                    <div className="clar-q">
                      {c.answer ? <CircleCheck size={18} /> : <CircleHelp size={18} />}
                      <p>{c.question}</p>
                    </div>
                    {c.answer ? (
                      <p className="clar-a">Answered: <strong>{c.answer}</strong> · workflow updated to v{a.workflow?.version}</p>
                    ) : (
                      <div className="clar-opts">
                        {(c.options ?? ['Yes', 'No']).map((o) => (
                          <button key={o} className="btn btn--choice" onClick={() => answerCompileClarification(c, o)} data-testid={`clar-${o}`}>{o}</button>
                        ))}
                      </div>
                    )}
                  </div>
                ))}
              </motion.div>
            )}
          </AnimatePresence>
        </section>
      </div>
    </div>
  );
}

function VariableTable({ vars, focus }: { vars: VariableSpec[]; focus?: string[] | null }) {
  return (
    <div className="vtable" role="table" aria-label="Variables">
      <div className="vt-head" role="row">
        <span role="columnheader">In the demo</span>
        <span role="columnheader">Becomes</span>
        <span role="columnheader">Kind</span>
        <span role="columnheader">Sure</span>
      </div>
      {vars.map((v, i) => {
        const k = KIND[v.kind] ?? KIND.constant;
        const Icon = k.icon;
        return (
          <motion.div
            key={v.name}
            className={`vt-row kind--${v.kind}${focus ? (focus.includes(v.name) ? ' is-focus' : ' is-dim') : ''}`}
            role="row"
            initial={{ opacity: 0, x: 16 }}
            animate={{ opacity: 1, x: 0 }}
            transition={{ delay: i * 0.07, duration: 0.35, ease: [0.16, 1, 0.3, 1] }}
          >
            <span className={`vt-demo${v.demonstratedValue ? '' : ' is-blank'}`} role="cell" title={v.demonstratedValue}>{v.demonstratedValue || 'not shown'}</span>
            <span className="vt-name" role="cell"><code>{`{{${v.name}}}`}</code></span>
            <span className="vt-kind" role="cell"><Icon size={13} strokeWidth={2.4} /> {k.label}</span>
            <span className="vt-conf" role="cell">
              <span className="conf-bar"><motion.i initial={{ width: 0 }} animate={{ width: `${Math.round(v.confidence * 100)}%` }} transition={{ delay: 0.2 + i * 0.07, duration: 0.5 }} /></span>
              <span className="num">{Math.round(v.confidence * 100)}%</span>
            </span>
            <span className="vt-why" role="cell">{v.rationale}<span className="vt-src"> · {v.source}</span></span>
          </motion.div>
        );
      })}
    </div>
  );
}

/** The spoken sentence, clause by clause, each linked to the stations it built. The route assembles as it is read back. */
function VoiceHeard({ narration, wf, done }: { narration: string; wf?: Workflow; done: boolean }) {
  const focus = useUI((s) => s.voiceFocus);
  const set = useUI((s) => s.set);
  const pieces = useMemo(() => splitSentence(narration), [narration]);
  const n = wf?.steps.length ?? 0;
  const levels = wf ? topoLevels(wf).length : 0;
  const perRow = levels <= 5 ? Math.max(levels, 1) : Math.ceil(levels / 2);
  const narrow = typeof window !== 'undefined' && window.matchMedia('(max-width: 600px)').matches;
  const order = useMemo(() => (wf ? stationOrder(wf, narrow ? 2 : perRow) : new Map<string, number>()), [wf, narrow, perRow]);
  const links = useMemo(() => pieces.map((p) => (p.clause && wf ? linkClause(p.text, wf) : null)), [pieces, wf]);
  const [reveal, setReveal] = useState(0);
  useEffect(() => { setReveal(0); }, [narration]);
  useEffect(() => {
    if (!done || reveal >= n) return;
    const t = window.setTimeout(() => setReveal((r) => r + 1), reveal === 0 ? 350 : 480);
    return () => window.clearTimeout(t);
  }, [done, reveal, n]);
  useEffect(() => () => set({ voiceFocus: null }), [set]);

  const pick = (key: string, l: { steps: string[]; vars: string[] } | null, sticky = false) => {
    if (!l) return;
    if (sticky && focus?.key === key) return set({ voiceFocus: null });
    set({ voiceFocus: { key, ...l } });
  };

  return (
    <section className="heard" aria-label="What you said">
      <div className="heard-said">
        <p className="heard-k"><Mic size={13} strokeWidth={2.6} /> You said <small>· hover or tap a phrase to see what it built</small></p>
        <p className="heard-line">
          {pieces.map((p, i) => {
            if (!p.clause) return <span key={i} className="heard-sep">{p.text}</span>;
            const l = links[i];
            const lit = !!l && l.steps.some((id) => (order.get(id) ?? 99) <= reveal);
            const key = `c${i}`;
            return (
              <button
                key={i}
                className={`heard-phrase${lit ? ' is-lit' : ''}${focus?.key === key ? ' is-focus' : ''}${l && !l.steps.length ? ' is-none' : ''}`}
                onPointerEnter={(e) => e.pointerType === 'mouse' && pick(key, l)}
                onPointerLeave={(e) => e.pointerType === 'mouse' && focus?.key === key && set({ voiceFocus: null })}
                onClick={() => pick(key, l, true)}
                data-testid={`phrase-${i}`}
              >
                {p.text}
                {l && l.steps.length > 0 && <span className="heard-count num">{l.steps.length}</span>}
              </button>
            );
          })}
        </p>
      </div>
      <div className="heard-route">
        {wf && done ? (
          <RouteGraph wf={wf} mode="route" reveal={reveal} focus={focus?.steps ?? null} perRow={perRow} />
        ) : (
          <div className="heard-wait"><LoaderCircle size={16} className="spin" /> Laying the route…</div>
        )}
        {wf && done && <p className="heard-progress num">{Math.min(reveal, n)} / {n} stations</p>}
      </div>
    </section>
  );
}
