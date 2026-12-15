import { useEffect, useRef, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { Clipboard, Keyboard, Mic, Square, X } from 'lucide-react';
import { useTeach } from '../lib/api';
import { useUI } from '../state';
import { addNarration, stopTeaching } from '../lib/actions';
import { stopSample } from '../fx/ghost';

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type SR = any;
const SpeechRec: SR = typeof window !== 'undefined' ? ((window as SR).SpeechRecognition || (window as SR).webkitSpeechRecognition) : null;

function useNarration() {
  const [listening, setListening] = useState(false);
  const [interim, setInterim] = useState('');
  const [lang, setLang] = useState<'hi-IN' | 'en-IN'>('hi-IN');
  const recRef = useRef<SR>(null);

  const stop = () => { recRef.current?.stop(); setListening(false); };
  const start = () => {
    if (!SpeechRec) return false;
    const rec = new SpeechRec();
    rec.lang = lang;
    rec.interimResults = true;
    rec.continuous = true;
    rec.onresult = (e: SR) => {
      let fin = '';
      let mid = '';
      for (let i = e.resultIndex; i < e.results.length; i++) {
        const r = e.results[i];
        if (r.isFinal) fin += r[0].transcript; else mid += r[0].transcript;
      }
      if (fin) addNarration(fin);
      setInterim(mid);
    };
    rec.onerror = () => setListening(false);
    rec.onend = () => { setListening(false); setInterim(''); };
    recRef.current = rec;
    rec.start();
    setListening(true);
    return true;
  };
  useEffect(() => () => recRef.current?.abort?.(), []);
  return { supported: Boolean(SpeechRec), listening, interim, lang, setLang, start, stop };
}

export function TeachControls() {
  const recording = useTeach((s: any) => s.recording) as boolean;
  const narration = useTeach((s: any) => s.narration) as string[];
  const ghost = useUI((s) => s.ghost);
  const clipboard = useUI((s) => s.clipboard);
  const caption = useUI((s) => s.caption);
  const n = useNarration();
  const [typing, setTyping] = useState(false);
  const [text, setText] = useState('');
  const [stopping, setStopping] = useState(false);

  useEffect(() => { if (!recording) { n.stop(); setTyping(false); setStopping(false); } }, [recording]); // eslint-disable-line react-hooks/exhaustive-deps

  const lastSaid = n.interim || (narration?.length ? narration[narration.length - 1] : '');

  const onMic = () => {
    if (n.listening) return n.stop();
    if (!n.start()) setTyping(true);
  };
  const submitTyped = () => {
    if (text.trim()) addNarration(text);
    setText('');
    setTyping(false);
  };
  const onStop = async () => {
    setStopping(true);
    n.stop();
    if (ghost) stopSample();
    else await stopTeaching();
  };

  return (
    <AnimatePresence>
      {recording && (
        <motion.div
          className="teachbar"
          initial={{ y: 40, opacity: 0 }}
          animate={{ y: 0, opacity: 1 }}
          exit={{ y: 40, opacity: 0 }}
          transition={{ duration: 0.25, ease: [0.16, 1, 0.3, 1] }}
        >
          <AnimatePresence>
            {(caption || lastSaid || n.listening) && (
              <motion.div
                key="caption"
                className={`teach-caption${n.listening ? ' is-live' : ''}`}
                initial={{ opacity: 0, y: 6 }}
                animate={{ opacity: 1, y: 0 }}
                exit={{ opacity: 0 }}
              >
                <Mic size={13} strokeWidth={2.4} />
                <span>{caption ?? (lastSaid || 'Listening… speak in Hindi or English')}</span>
              </motion.div>
            )}
          </AnimatePresence>
          {typing ? (
            <form className="teach-type" onSubmit={(e) => { e.preventDefault(); submitTyped(); }}>
              <input
                autoFocus
                value={text}
                onChange={(e) => setText(e.target.value)}
                placeholder="Explain the task in your words…"
                aria-label="Type narration"
              />
              <button type="submit" className="tb-btn tb-btn--ok">Add</button>
              <button type="button" className="tb-icon" onClick={() => setTyping(false)} aria-label="Close"><X size={16} /></button>
            </form>
          ) : (
            <div className="teach-row">
              <button className={`tb-mic${n.listening ? ' is-on' : ''}`} onClick={onMic} disabled={ghost} aria-label={n.listening ? 'Stop narration' : 'Narrate'}>
                <Mic size={18} strokeWidth={2.4} />
              </button>
              {n.supported && !ghost && (
                <button className="tb-lang" onClick={() => n.setLang(n.lang === 'hi-IN' ? 'en-IN' : 'hi-IN')} aria-label="Narration language">
                  {n.lang === 'hi-IN' ? 'हिं' : 'EN'}
                </button>
              )}
              <button className="tb-icon" onClick={() => setTyping(true)} disabled={ghost} aria-label="Type narration"><Keyboard size={17} /></button>
              <div className="tb-clip" data-ghost="clipboard" title="Copied value">
                <Clipboard size={14} strokeWidth={2.2} />
                <span>{clipboard ?? 'Tap a value to copy'}</span>
              </div>
              <button className="tb-stop" onClick={onStop} disabled={stopping} data-ghost="teach.stop">
                <Square size={12} fill="currentColor" />
                <span>{ghost ? 'Stop' : 'Done'}</span>
              </button>
            </div>
          )}
        </motion.div>
      )}
    </AnimatePresence>
  );
}
