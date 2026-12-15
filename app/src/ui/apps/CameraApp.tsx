import { useMemo, useRef, useState } from 'react';
import { motion } from 'motion/react';
import { Camera, ImageUp, LoaderCircle, Play, ReceiptText, ScanText } from 'lucide-react';
import { useTeach, useWorld, SAMPLE_RECEIPT_TEXT, SAMPLE_RECEIPT_URL, SAMPLE_TRACES } from '../lib/api';
import type { DemoEvent } from '../lib/api';
import { useUI } from '../state';
import { sel, latestWorkflows } from '../lib/world';
import { launchRun, recordEvent } from '../lib/actions';
import { fly } from '../fx/fx';
import { AppHeader } from './AppHeader';
import { segment } from './segment';

async function readOnDevice(src: string): Promise<string> {
  const t = await import('tesseract.js');
  const worker = await t.createWorker('eng');
  try {
    const { data } = await worker.recognize(src);
    return data.text.trim();
  } finally {
    worker.terminate();
  }
}

export function CameraApp() {
  const recording = useTeach((s: any) => s.recording) as boolean;
  const events = useTeach((s: any) => s.events) as DemoEvent[];
  const photo = useUI((s) => s.draft.photo);
  const ocr = useUI((s) => s.draft.ocr);
  const ghost = useUI((s) => s.ghost);
  const setDraft = useUI((s) => s.setDraft);
  const set = useUI((s) => s.set);
  const wfsRaw = useWorld((s: any) => s.workflows);
  const expenseWf = useMemo(() => latestWorkflows(sel.workflows({ workflows: wfsRaw })).find((w) => w.scenario === 'expenses'), [wfsRaw]);
  const fileRef = useRef<HTMLInputElement>(null);
  const [reading, setReading] = useState(false);

  const picked = useMemo(() => new Set(events.filter((e) => e.type === 'select_text' && e.app === 'camera').map((e) => (e.value ?? '').toLowerCase())), [events]);
  const forced = useMemo(() => SAMPLE_TRACES.expenses.events.filter((e) => e.type === 'select_text').map((e) => e.value ?? ''), []);

  const use = async (src: string, label: string) => {
    setDraft((d) => ({ ...d, photo: src, ocr: undefined }));
    let text = SAMPLE_RECEIPT_TEXT;
    if (src !== SAMPLE_RECEIPT_URL) {
      setReading(true);
      try { text = await readOnDevice(src); } catch { text = ''; }
      setReading(false);
    }
    setDraft((d) => ({ ...d, ocr: text }));
    recordEvent({ app: 'camera', type: 'capture_photo', target: 'camera.receipt', value: src.startsWith('data:') ? label : src, context: text }, 'Receipt read on this phone');
  };

  const onFile = (f: File | undefined) => {
    if (!f) return;
    const r = new FileReader();
    r.onload = () => use(String(r.result), f.name);
    r.readAsDataURL(f);
  };

  const tap = (value: string, el: HTMLElement) => {
    if (!recording || ghost) return;
    recordEvent({ app: 'camera', type: 'select_text', target: 'ocr', value, context: ocr ?? '' });
    set({ clipboard: value });
    fly(value, el, document.querySelector('[data-ghost="clipboard"]'));
  };

  return (
    <div className="app camera">
      <AppHeader app="camera" sub={recording ? 'Capture the receipt you are filing' : 'Receipts are read on this phone'} />
      <div className="cam-scroll">
        <div className={`viewfinder${photo ? ' has-photo' : ''}`}>
          {photo ? (
            <motion.img src={photo} alt="Captured receipt" initial={{ opacity: 0, scale: 1.04 }} animate={{ opacity: 1, scale: 1 }} transition={{ duration: 0.4 }} />
          ) : (
            <div className="vf-empty">
              <ReceiptText size={40} strokeWidth={1.4} />
              <span>Point at a receipt</span>
            </div>
          )}
          <span className="vf-corner tl" /><span className="vf-corner tr" /><span className="vf-corner bl" /><span className="vf-corner br" />
          {reading && <span className="vf-reading"><LoaderCircle size={14} className="spin" /> Reading on this phone…</span>}
        </div>
        <div className="cam-actions">
          <button className="btn btn--outline btn--lg" onClick={() => use(SAMPLE_RECEIPT_URL, 'receipt.png')} data-ghost="camera.sample">
            <ImageUp size={16} /> Sample receipt
          </button>
          <button className="shutter" onClick={() => fileRef.current?.click()} aria-label="Take photo" data-ghost="camera.capture">
            <Camera size={22} />
          </button>
          <input ref={fileRef} type="file" accept="image/*" capture="environment" hidden onChange={(e) => onFile(e.target.files?.[0])} />
        </div>
        {ocr !== undefined && (
          <section className="ocr">
            <h3 className="app-h"><ScanText size={14} /> Text found on the receipt</h3>
            <div className="ocr-text">
              {ocr ? ocr.split('\n').map((line, li) => (
                <div key={li} className="ocr-line">
                  {recording ? segment(line, [], forced).map((s, i) => s.chip ? (
                    <button key={i} className={`chip${picked.has(s.text.toLowerCase()) ? ' is-picked' : ''}`} data-ghost-chip={s.text.toLowerCase()} onClick={(e) => tap(s.text, e.currentTarget)}>{s.text}</button>
                  ) : <span key={i}>{s.text}</span>) : line}
                </div>
              )) : <span className="app-empty">No text found. Try a sharper photo.</span>}
            </div>
          </section>
        )}
        {photo && !recording && expenseWf && (
          <div className="cam-run">
            <button className="btn btn--yellow btn--lg btn--block" onClick={() => launchRun(expenseWf, photo)}>
              <Play size={15} fill="currentColor" /> Run “{expenseWf.name}” on this receipt
            </button>
          </div>
        )}
        <p className="cam-note"><ScanText size={13} /> Text is read on the device (Tesseract in the browser). The photo is not uploaded.</p>
      </div>
    </div>
  );
}
