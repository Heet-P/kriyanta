/* Teach by voice only ("Bas bolo"): say the task once, no demonstration. */
import { useEffect, useRef, useState } from 'react';
import { ArrowLeft, ArrowRight, Keyboard, Mic, ShieldCheck, Sparkles, Square } from 'lucide-react';
import { useUI } from '../state';
import { compileVoice } from '../lib/actions';
import { SAMPLE_SENTENCE } from '../lib/voice';

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type SR = any;
const SpeechRec: SR = typeof window !== 'undefined' ? ((window as SR).SpeechRecognition || (window as SR).webkitSpeechRecognition) : null;
/* On Android, Chrome's speech service and getUserMedia fight over the mic, so the level meter is simulated there. */
const MIC_METER_OK = typeof navigator !== 'undefined' && !/Android/i.test(navigator.userAgent) && Boolean(navigator.mediaDevices?.getUserMedia);

type Lang = 'en-IN' | 'hi-IN';

/** Live level bars: real mic level when we have it, otherwise a speech-shaped animation driven by `energy`. */
function VoiceWave({ analyser, energy, active }: { analyser: AnalyserNode | null; energy: React.RefObject<number>; active: boolean }) {
  const ref = useRef<HTMLCanvasElement>(null);
  useEffect(() => {
    const cv = ref.current;
    if (!cv) return;
    const ctx = cv.getContext('2d');
    if (!ctx) return;
    const reduce = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    const dpr = window.devicePixelRatio || 1;
    const N = 31;
    const buf = analyser ? new Uint8Array(analyser.frequencyBinCount) : null;
    const levels = new Array(N).fill(0);
    let raf = 0;
    const draw = (t: number) => {
      const w = cv.clientWidth;
      const h = cv.clientHeight;
      if (cv.width !== w * dpr) { cv.width = w * dpr; cv.height = h * dpr; }
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
      ctx.clearRect(0, 0, w, h);
      if (analyser && buf) analyser.getByteFrequencyData(buf);
      const e = energy.current ?? 0;
      for (let i = 0; i < N; i++) {
        const centre = 1 - Math.abs(i - (N - 1) / 2) / ((N - 1) / 2);
        let target: number;
        if (analyser && buf) {
          const bin = buf[Math.min(buf.length - 1, 2 + Math.floor((Math.abs(i - (N - 1) / 2) / (N / 2)) * 40))];
          target = Math.min(1, (bin / 255) * 1.4);
        } else if (active && !reduce) {
          const wob = 0.5 + 0.5 * Math.sin(t / 140 + i * 0.9) * Math.sin(t / 310 + i * 0.37);
          target = (0.12 + e * 0.85 * wob) * (0.45 + 0.55 * centre);
        } else {
          target = 0.06 + 0.04 * centre;
        }
        levels[i] += (target - levels[i]) * 0.28;
        const bh = Math.max(3, levels[i] * (h - 6));
        const bw = Math.max(3, w / N - 4);
        const x = i * (w / N) + (w / N - bw) / 2;
        ctx.fillStyle = active ? '#f6c300' : 'rgba(246,195,0,.45)';
        ctx.beginPath();
        ctx.roundRect(x, (h - bh) / 2, bw, bh, bw / 2);
        ctx.fill();
      }
      if (energy.current) energy.current = Math.max(0, energy.current - 0.012);
      raf = requestAnimationFrame(draw);
    };
    raf = requestAnimationFrame(draw);
    return () => cancelAnimationFrame(raf);
  }, [analyser, active, energy]);
  return <canvas ref={ref} className="vw-canvas" aria-hidden="true" />;
}

export function VoiceTeach() {
  const set = useUI((s) => s.set);
  const [text, setText] = useState('');
  const [interim, setInterim] = useState('');
  const [lang, setLang] = useState<Lang>('en-IN');
  const [listening, setListening] = useState(false);
  const [typing, setTyping] = useState(false);
  const [note, setNote] = useState<string | null>(null);
  const [analyser, setAnalyser] = useState<AnalyserNode | null>(null);
  const energy = useRef(0);
  const rec = useRef<SR>(null);
  const media = useRef<{ stream: MediaStream; ctx: AudioContext } | null>(null);
  const typer = useRef(0);

  const stopMeter = () => {
    media.current?.stream.getTracks().forEach((t) => t.stop());
    media.current?.ctx.close().catch(() => {});
    media.current = null;
    setAnalyser(null);
  };
  const stopListening = () => { rec.current?.stop(); rec.current = null; setListening(false); setInterim(''); stopMeter(); };

  useEffect(() => () => { rec.current?.abort?.(); stopMeter(); window.clearInterval(typer.current); }, []);

  const startListening = async () => {
    window.clearInterval(typer.current);
    setTyping(false);
    if (!SpeechRec) { setNote('Speech input is not available in this browser. Type the task instead.'); return; }
    setNote(null);
    const r = new SpeechRec();
    r.lang = lang;
    r.interimResults = true;
    r.continuous = true;
    r.onresult = (e: SR) => {
      let fin = '';
      let mid = '';
      for (let i = e.resultIndex; i < e.results.length; i++) {
        const res = e.results[i];
        if (res.isFinal) fin += res[0].transcript; else mid += res[0].transcript;
      }
      energy.current = 1;
      if (fin) setText((t) => (t ? `${t.trim()} ${fin.trim()}` : fin.trim()));
      setInterim(mid);
    };
    r.onerror = (e: SR) => {
      if (e?.error === 'not-allowed') setNote('Microphone permission was refused. Type the task instead.');
      else if (e?.error && e.error !== 'aborted' && e.error !== 'no-speech') setNote(`Speech input stopped (${e.error}). You can type instead.`);
    };
    r.onend = () => { setListening(false); setInterim(''); stopMeter(); };
    rec.current = r;
    try { r.start(); } catch { setNote('Could not start the microphone. Type the task instead.'); return; }
    setListening(true);
    if (MIC_METER_OK) {
      try {
        const stream = await navigator.mediaDevices.getUserMedia({ audio: true });
        const ctx = new AudioContext();
        const an = ctx.createAnalyser();
        an.fftSize = 256;
        an.smoothingTimeConstant = 0.7;
        ctx.createMediaStreamSource(stream).connect(an);
        media.current = { stream, ctx };
        setAnalyser(an);
      } catch { /* meter is optional; the animated fallback runs */ }
    }
  };

  const useSample = () => {
    if (listening) stopListening();
    window.clearInterval(typer.current);
    setTyping(true);
    setNote(null);
    let i = 0;
    setText('');
    typer.current = window.setInterval(() => {
      i += 1;
      energy.current = 0.85;
      setText(SAMPLE_SENTENCE.slice(0, i));
      if (i >= SAMPLE_SENTENCE.length) { window.clearInterval(typer.current); setTyping(false); }
    }, 26);
  };

  const teach = () => {
    if (listening) stopListening();
    const said = `${text} ${interim}`.trim();
    if (said) void compileVoice(said);
  };

  const active = listening || typing;
  return (
    <div className="k-scroll vteach">
      <button className="vt-back" onClick={() => { stopListening(); set({ kScreen: 'teach' }); }}><ArrowLeft size={15} /> Teach</button>
      <p className="vt-kicker"><span className="dev">बस बोलो</span> · Just tell me</p>
      <h3 className="vt-h">Say the task once.<br />No tapping through apps.</h3>

      <div className={`vt-mic-zone${listening ? ' is-live' : ''}`}>
        <VoiceWave analyser={analyser} energy={energy} active={active} />
        <button
          className={`vt-mic${listening ? ' is-on' : ''}`}
          onClick={() => (listening ? stopListening() : void startListening())}
          aria-label={listening ? 'Stop listening' : 'Start speaking'}
          data-testid="voice-mic"
        >
          {listening ? <Square size={26} fill="currentColor" /> : <Mic size={34} strokeWidth={2.2} />}
        </button>
        <p className="vt-mic-label">{listening ? 'Listening… tap to stop' : typing ? 'Writing it down…' : 'Tap and speak'}</p>
        <div className="vt-lang" role="radiogroup" aria-label="Speech language">
          {([['en-IN', 'Hinglish'], ['hi-IN', 'हिन्दी']] as const).map(([id, label]) => (
            <button key={id} role="radio" aria-checked={lang === id} className={lang === id ? 'is-on' : ''} disabled={listening} onClick={() => setLang(id)}>
              <span className={id === 'hi-IN' ? 'dev' : ''}>{label}</span> <small className="mono">{id}</small>
            </button>
          ))}
        </div>
      </div>

      <label className="vt-said">
        <span className="vt-said-h"><Keyboard size={13} /> What you said <small>(you can type or edit)</small></span>
        <textarea
          rows={4}
          value={text}
          onChange={(e) => setText(e.target.value)}
          placeholder="e.g. Jab bhi order aaye, sheet mein daalo aur WhatsApp pe confirm karo"
          data-testid="voice-text"
        />
        {interim && <span className="vt-interim">{interim}</span>}
      </label>
      {note && <p className="vt-note">{note}</p>}

      <div className="vt-actions">
        <button className="btn btn--line btn--sm vt-sample" onClick={useSample} data-testid="voice-sample">
          <Sparkles size={14} /> Use sample sentence
        </button>
        <button className="btn btn--yellow btn--lg btn--block" disabled={!`${text}${interim}`.trim() || typing} onClick={teach} data-testid="voice-teach">
          Teach Kriyanta <ArrowRight size={16} />
        </button>
      </div>
      <p className="k-fine"><ShieldCheck size={13} /> Speech becomes text on your phone's speech service. Kriyanta keeps only the words, and asks before anything is sent.</p>
    </div>
  );
}
