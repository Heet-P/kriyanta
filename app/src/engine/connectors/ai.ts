import { classifyText, extractFields } from '../../ai/runtime';
import { useWorld } from '../../store/world';
import { parseSharedMessage } from '../../data/messages';
import { type Connector, PermanentError, done, str } from './types';

/**
 * The two places the engine calls the AI layer at run time. Both are typed,
 * allowlisted actions: the AI only fills values (validated and coerced here),
 * it never decides what runs next.
 */

export const aiExtract: Connector = async (inputs, ctx) => {
  const schema = inputs.schema as Record<string, string> | undefined;
  if (!schema || typeof schema !== 'object') throw new PermanentError('"schema" must be {field: type}');
  const fromOcr = ctx.workflow.steps.some((s) => s.action === 'ocr.read');
  const result = await extractFields(str(inputs.text), schema, {
    offline: ctx.offline,
    hint: fromOcr ? 'ocr' : 'message',
    catalog: useWorld.getState().catalog.map((c) => c.name),
  });
  ctx.log(result.source === 'gemini' ? `Extracted with Gemini (${result.model ?? 'flash'})` : 'Extracted on the device (local parser)');
  for (const note of result.notes) ctx.log(note, 'warn');
  const missing = fillPhoneFromContacts(str(inputs.text), schema, result.fields, result.missing, ctx.log);
  if (missing.length) ctx.log(`Not in the message: ${missing.join(', ')}`, 'warn');
  return done({ ...result.fields, missing });
};

/** A message without a number still came from someone: use the sender's saved contact, as the phone's contact book would. */
function fillPhoneFromContacts(
  text: string, schema: Record<string, string>, fields: Record<string, unknown>, missing: string[],
  log: (message: string) => void,
): string[] {
  const sender = parseSharedMessage(text).sender;
  if (!sender) return missing;
  const contact = useWorld.getState().chats.find((c) => c.from === sender && c.phone);
  if (!contact?.phone) return missing;
  return missing.filter((field) => {
    if (schema[field] !== 'phone' && field !== 'phone') return true;
    fields[field] = contact.phone;
    log(`${field}: not in the message, taken from ${sender}'s saved contact`);
    return false;
  });
}

export const aiClassify: Connector = async (inputs, ctx) => {
  const labels = Array.isArray(inputs.labels) ? inputs.labels.map(str).filter(Boolean) : [];
  if (!labels.length) throw new PermanentError('"labels" must be a non-empty list');
  const result = await classifyText(str(inputs.text), labels, { offline: ctx.offline });
  ctx.log(`Classified as ${result.label} (${result.source === 'gemini' ? 'Gemini' : 'on-device rules'})`);
  return done({ label: result.label });
};

const IMAGE_REF = /^(data:image\/|blob:)|\.(png|jpe?g|webp|bmp|gif)(\?.*)?$/i;

type OcrWorker = Awaited<ReturnType<typeof import('tesseract.js')['createWorker']>>;
let worker: Promise<OcrWorker> | null = null;

/** On-device OCR with tesseract.js (lazy-loaded; the worker is reused across runs). */
export const ocrRead: Connector = async (inputs, ctx) => {
  const ref = str(inputs.image_ref).trim();
  if (!ref) throw new PermanentError('"image_ref" is empty');
  if (!IMAGE_REF.test(ref)) {
    ctx.log('Input is already text: no OCR needed');
    return done({ text: ref });
  }
  ctx.log('Reading the photo on this device (tesseract.js)…');
  worker ??= import('tesseract.js').then((t) => t.createWorker('eng'));
  try {
    const { data } = await (await worker).recognize(ref);
    const text = data.text.trim();
    if (!text) throw new PermanentError('No text found in the photo');
    ctx.log(`OCR read ${text.split('\n').length} lines`);
    return done({ text });
  } catch (e) {
    worker = null; // a broken worker is rebuilt on retry
    throw e;
  }
};
