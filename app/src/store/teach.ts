import { create } from 'zustand';
import type { DemoEvent, DemoTrace, ScenarioId } from '../engine/types';
import { useWorld } from './world';

export type RecordedEvent = Omit<DemoEvent, 'seq' | 'at'> & { at?: number };

export interface TeachState {
  recording: boolean;
  scenario: ScenarioId | null;
  startedAt: number;
  events: DemoEvent[];
  narration: string[];
  start(scenario: ScenarioId): void;
  record(e: RecordedEvent): void;
  addNarration(text: string): void;
  /** Ends the session, saves the trace into the world and returns it. */
  stop(): DemoTrace;
  /** Drops the session without saving. */
  discard(): void;
}

/** Recording state for Teach mode. Kept in memory only: nothing is recorded outside a session. */
export const useTeach = create<TeachState>()((set, get) => ({
  recording: false,
  scenario: null,
  startedAt: 0,
  events: [],
  narration: [],

  start: (scenario) => set({ recording: true, scenario, startedAt: Date.now(), events: [], narration: [] }),

  record: (e) => {
    if (!get().recording) return;
    set((s) => ({ events: [...s.events, { ...e, seq: s.events.length + 1, at: e.at ?? Date.now() }] }));
  },

  addNarration: (text) => {
    const t = text.trim();
    if (!t || !get().recording) return;
    get().record({ app: get().events.at(-1)?.app ?? 'chats', type: 'voice_note', value: t });
    set((s) => ({ narration: [...s.narration, t] }));
  },

  stop: () => {
    const s = get();
    const trace: DemoTrace = {
      id: `trace-${s.scenario ?? 'orders'}-${Date.now().toString(36)}`,
      scenario: s.scenario ?? 'orders',
      startedAt: s.startedAt || Date.now(),
      events: s.events,
      narration: s.narration.join(' '),
    };
    set({ recording: false });
    useWorld.getState().saveTrace(trace);
    return trace;
  },

  discard: () => set({ recording: false, scenario: null, events: [], narration: [] }),
}));
