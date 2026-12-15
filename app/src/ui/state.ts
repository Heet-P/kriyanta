/* UI-only state: which screen is showing, presentation of compile results,
   ghost replay, notifications. Run and world state live in the engine store. */
import { create } from 'zustand';
import type { Clarification, DemoTrace, PhoneAppId, ScenarioId, Workflow } from './lib/api';

export type AppKey = PhoneAppId | 'kriyanta';
export type KScreen = 'home' | 'teach' | 'voice' | 'learning' | 'history' | 'settings';
export type BrainTab = 'trace' | 'analysis' | 'route' | 'run' | 'history';

export interface Analysis {
  status: 'idle' | 'compiling' | 'done' | 'error';
  trace?: DemoTrace;
  workflow?: Workflow;
  clarifications: Clarification[];
  source?: 'gemini' | 'local';
  reasoning: string[];
  error?: string;
  saved?: boolean;
  /** How it was taught. Voice keeps the spoken sentence so phrases can link to steps. */
  taughtBy?: 'demonstration' | 'voice';
  narration?: string;
}

export interface IncomingNote {
  id: string;
  from: string;
  text: string;
  payload: string;
  label: string;
  workflowId?: string;
}

export interface Highlight {
  sheet?: string;
  sheetRow?: number;
  invoiceNo?: string;
  draftId?: string;
  eventId?: string;
  at: number;
}

export interface TeachDraft {
  sheet: Record<string, string>;
  invoice: Record<string, string>;
  invoiceCreated?: string;
  reply: Record<string, string>;
  replies: Record<string, string[]>;
  photo?: string;
  ocr?: string;
  calendar?: Record<string, string>;
  calendarCreated?: boolean;
  catalogQuery?: string;
  email?: { to: string; body: string; sent?: boolean };
}

const emptyDraft = (): TeachDraft => ({ sheet: {}, invoice: {}, reply: {}, replies: {} });

interface UIState {
  app: AppKey;
  kScreen: KScreen;
  openChat: string | null;
  sheetName: string | null;
  brainTab: BrainTab;
  mobileView: 'phone' | 'brain';
  scenario: ScenarioId;
  analysis: Analysis;
  activeWorkflowId: string | null;
  activeRunId: string | null;
  selectedHistoryRun: string | null;
  ghost: boolean;
  teachStartedAt: number | null;
  clipboard: string | null;
  draft: TeachDraft;
  incoming: IncomingNote | null;
  highlight: Highlight | null;
  followRun: boolean;
  toast: { id: number; text: string } | null;
  caption: string | null;
  sharePayload: string | null;
  /** Spoken phrase being hovered or tapped: the steps and values it produced. */
  voiceFocus: { key: string; steps: string[]; vars: string[] } | null;

  set: (p: Partial<UIState>) => void;
  go: (app: AppKey, extra?: Partial<UIState>) => void;
  setDraft: (fn: (d: TeachDraft) => TeachDraft) => void;
  resetDraft: () => void;
  showToast: (text: string) => void;
}

let toastId = 0;

export const useUI = create<UIState>((set) => ({
  app: 'kriyanta',
  kScreen: 'home',
  openChat: null,
  sheetName: null,
  brainTab: 'trace',
  mobileView: 'phone',
  scenario: 'orders',
  analysis: { status: 'idle', clarifications: [], reasoning: [] },
  activeWorkflowId: null,
  activeRunId: null,
  selectedHistoryRun: null,
  ghost: false,
  teachStartedAt: null,
  clipboard: null,
  draft: emptyDraft(),
  incoming: null,
  highlight: null,
  followRun: true,
  toast: null,
  caption: null,
  sharePayload: null,
  voiceFocus: null,

  set: (p) => set(p),
  go: (app, extra) => set({ app, ...extra }),
  setDraft: (fn) => set((s) => ({ draft: fn(s.draft) })),
  resetDraft: () => set({ draft: emptyDraft(), clipboard: null }),
  showToast: (text) => set({ toast: { id: ++toastId, text } }),
}));

export const SCENARIOS: Record<ScenarioId, { title: string; hi: string; blurb: string; firstApp: PhoneAppId }> = {
  orders: { title: 'WhatsApp orders', hi: 'ऑर्डर', blurb: 'Order message to sheet, bill and confirmation', firstApp: 'chats' },
  expenses: { title: 'Expense receipts', hi: 'ख़र्च', blurb: 'Receipt photo to expense sheet and claim email', firstApp: 'camera' },
  events: { title: 'Event sign-ups', hi: 'पंजीकरण', blurb: 'Registration to participant list, ID and calendar', firstApp: 'chats' },
};
