import type { RunState, StepState } from '../lib/api';

export const RUN_LABEL: Record<RunState, string> = {
  CREATED: 'Created', VALIDATED: 'Validated', RUNNING: 'Running', WAITING_FOR_APPROVAL: 'Needs approval',
  WAITING_FOR_INPUT: 'Needs an answer', COMPLETED: 'Completed', FAILED: 'Failed', RETRYING: 'Retrying',
  CANCELLED: 'Cancelled', PARTIALLY_COMPLETED: 'Partly done',
};

export const runTone = (s: RunState) =>
  s === 'COMPLETED' ? 'go' : s === 'FAILED' ? 'stop' : s === 'CANCELLED' ? 'slate'
    : s === 'PARTIALLY_COMPLETED' ? 'slate' : s.startsWith('WAITING') ? 'wait' : 'run';

export function RunStateChip({ state, small }: { state: RunState; small?: boolean }) {
  return <span className={`sig sig--${runTone(state)}${small ? ' sig--sm' : ''}`}><i />{RUN_LABEL[state] ?? state}</span>;
}

export const STEP_LABEL: Record<StepState, string> = {
  pending: 'Pending', ready: 'Ready', running: 'Running', waiting_approval: 'Waiting for approval', waiting_input: 'Waiting for answer',
  succeeded: 'Done', failed: 'Failed', skipped: 'Skipped', retrying: 'Retrying', deduplicated: 'Already done',
};

export const stepTone = (s: StepState) =>
  s === 'succeeded' ? 'go' : s === 'failed' ? 'stop' : s === 'deduplicated' ? 'dedup'
    : s === 'skipped' ? 'off' : s === 'pending' || s === 'ready' ? 'idle' : s.startsWith('waiting') ? 'wait' : 'run';

export function StepStateChip({ state }: { state: StepState }) {
  return <span className={`sig sig--${stepTone(state)} sig--sm`}><i />{STEP_LABEL[state] ?? state}</span>;
}
