import type { AIResponse, AIStatus, AITask } from './protocol';

/**
 * Browser client for POST /api/ai. The Gemini key lives only on the server;
 * this file never sees it. Any failure throws, and callers fall back to the
 * on-device path.
 */

const TIMEOUT_MS = 12_000;
let noKey = false; // the server said it has no key: stop asking this session

export class AIUnavailable extends Error {}

export async function callAI<T>(task: AITask, input: unknown, timeoutMs = TIMEOUT_MS): Promise<{ result: T; model: string }> {
  if (typeof window === 'undefined') throw new AIUnavailable('No browser: on-device path only');
  if (noKey) throw new AIUnavailable('Server has no GEMINI_API_KEY');
  const ctrl = new AbortController();
  const timer = setTimeout(() => ctrl.abort(), timeoutMs);
  try {
    const res = await fetch('/api/ai', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ task, input }),
      signal: ctrl.signal,
    });
    const body = (await res.json().catch(() => null)) as AIResponse<T> | null;
    if (!body) throw new AIUnavailable(`AI endpoint answered ${res.status} without JSON`);
    if (!body.ok) {
      if (body.code === 'NO_KEY') noKey = true;
      throw new AIUnavailable(body.error);
    }
    return { result: body.result, model: body.model };
  } catch (e) {
    if (e instanceof DOMException && e.name === 'AbortError') throw new AIUnavailable(`AI timed out after ${timeoutMs / 1000}s`);
    throw e;
  } finally {
    clearTimeout(timer);
  }
}

/** Is Gemini reachable? (GET /api/ai; for the Settings screen and the source badge.) */
export async function getAIStatus(): Promise<AIStatus> {
  if (typeof window === 'undefined') return { available: false, reason: 'No browser' };
  try {
    const res = await fetch('/api/ai', { method: 'GET' });
    const status = (await res.json()) as AIStatus;
    if (!status.available) noKey = true;
    return status;
  } catch {
    return { available: false, reason: 'AI endpoint not reachable' };
  }
}
