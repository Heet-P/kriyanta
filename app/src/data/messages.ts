import type { ChatMessage } from '../engine/types';

/**
 * Trigger payloads for message workflows use WhatsApp's own "copy message"
 * format, so the sender travels with the text:
 *   [15/12/26, 10:41 am] Arjun Kapoor: need some hoodies asap
 * A bare message (e.g. shared from another app) works too; the sender is then unknown.
 */
export function formatSharedMessage(msg: Pick<ChatMessage, 'from' | 'text' | 'at'>): string {
  const d = new Date(msg.at);
  const pad = (n: number) => String(n).padStart(2, '0');
  const h = d.getHours();
  const stamp = `${pad(d.getDate())}/${pad(d.getMonth() + 1)}/${String(d.getFullYear()).slice(2)}, ${h % 12 || 12}:${pad(d.getMinutes())} ${h < 12 ? 'am' : 'pm'}`;
  return `[${stamp}] ${msg.from}: ${msg.text}`;
}

export interface ParsedMessage {
  sender?: string;
  text: string;
}

const HEADER = /^\s*\[[^\]]{4,40}\]\s*([^:\n]{1,60}):\s*([\s\S]*)$/;

export function parseSharedMessage(payload: string): ParsedMessage {
  const m = HEADER.exec(payload);
  if (!m) return { text: payload.trim() };
  return { sender: m[1].trim(), text: m[2].trim() };
}
