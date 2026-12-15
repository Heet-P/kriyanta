import {
  MessageCircle, Store, Sheet, ReceiptText, Camera, CalendarDays, ScanText, ListChecks, Search, X as Times,
  Plus, Tags, Hash, Copy, Rows3, FileText, MessageSquareText, Send, CalendarPlus, Sparkles,
} from 'lucide-react';
import type { LucideIcon } from 'lucide-react';
import type { ActionId, DemoEventType } from './api';
import type { AppKey } from '../state';

export function Mark({ size = 28, className }: { size?: number; className?: string }) {
  return (
    <svg width={size} height={size} viewBox="0 0 64 64" className={className} aria-hidden="true">
      <rect width="64" height="64" rx="14" fill="#F6C300" />
      <path d="M21 13v38M21 33l20-18M21 33l20 18" stroke="#111418" strokeWidth="6.5" strokeLinecap="round" fill="none" />
      <circle cx="41" cy="15" r="5.5" fill="#F6C300" stroke="#111418" strokeWidth="4" />
      <circle cx="41" cy="51" r="5.5" fill="#F6C300" stroke="#111418" strokeWidth="4" />
      <circle cx="21" cy="33" r="5.5" fill="#111418" />
    </svg>
  );
}

export interface AppMeta { label: string; icon: LucideIcon | null; tint: string }

export const APPS: Record<AppKey, AppMeta> = {
  kriyanta: { label: 'Kriyanta', icon: null, tint: '#F6C300' },
  chats: { label: 'Chats', icon: MessageCircle, tint: '#0B7A5E' },
  catalog: { label: 'Catalogue', icon: Store, tint: '#C8561B' },
  sheet: { label: 'Sheet', icon: Sheet, tint: '#1F7A3F' },
  invoice: { label: 'Invoice', icon: ReceiptText, tint: '#9E2A45' },
  camera: { label: 'Camera', icon: Camera, tint: '#2E3440' },
  calendar: { label: 'Calendar', icon: CalendarDays, tint: '#3653C4' },
};

export const DOCK_ORDER: AppKey[] = ['kriyanta', 'chats', 'catalog', 'sheet', 'invoice', 'camera', 'calendar'];

export function AppGlyph({ app, size = 20 }: { app: AppKey; size?: number }) {
  if (app === 'kriyanta') return <Mark size={size + 8} />;
  const Icon = APPS[app].icon!;
  return <Icon size={size} strokeWidth={2.1} />;
}

export const ACTION_ICON: Record<ActionId, LucideIcon> = {
  'ai.extract': Sparkles,
  'ocr.read': ScanText,
  'validate.required': ListChecks,
  'catalog.lookup': Search,
  'math.multiply': Times,
  'math.add': Plus,
  'text.classify': Tags,
  'id.generate': Hash,
  'sheet.find_duplicate': Copy,
  'sheet.append_row': Rows3,
  'invoice.generate': FileText,
  'message.prepare': MessageSquareText,
  'message.send': Send,
  'calendar.create_event': CalendarPlus,
};

/** Devanagari line for each action, set above the English title like a station board. */
export const ACTION_HI: Record<ActionId, string> = {
  'ai.extract': 'जानकारी निकालें',
  'ocr.read': 'रसीद पढ़ें',
  'validate.required': 'जाँच',
  'catalog.lookup': 'दाम देखें',
  'math.multiply': 'गुणा',
  'math.add': 'जोड़',
  'text.classify': 'श्रेणी',
  'id.generate': 'नंबर बनाएँ',
  'sheet.find_duplicate': 'दोहराव जाँच',
  'sheet.append_row': 'शीट में जोड़ें',
  'invoice.generate': 'बिल बनाएँ',
  'message.prepare': 'संदेश तैयार',
  'message.send': 'भेजें',
  'calendar.create_event': 'कैलेंडर',
};

export const EVENT_LABEL: Record<DemoEventType, string> = {
  open_app: 'Opened',
  read_message: 'Read message',
  select_text: 'Selected',
  lookup: 'Looked up',
  fill_field: 'Filled',
  compute: 'Calculated',
  create_document: 'Created',
  compose_message: 'Wrote reply',
  capture_photo: 'Captured photo',
  voice_note: 'Said',
};
