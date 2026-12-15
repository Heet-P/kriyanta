import type { VercelRequest, VercelResponse } from '@vercel/node';
import { handleAIRequest } from './_lib/gemini.js';

/** Vercel serverless function: POST /api/ai (GET for status). The key comes from the GEMINI_API_KEY env var. */
export default async function handler(req: VercelRequest, res: VercelResponse) {
  const abort = new AbortController();
  res.on('close', () => { if (!res.writableEnded) abort.abort(); }); // client gave up → stop the model call
  const out = await handleAIRequest(req.method ?? 'GET', req.body, process.env, abort.signal);
  if (!res.destroyed) res.status(out.status).json(out.body);
}
