import { memo, useEffect, useMemo, useRef, useState } from 'react';
import { ReactFlow, Handle, Position, useReactFlow, ReactFlowProvider } from '@xyflow/react';
import type { Edge, Node, NodeProps } from '@xyflow/react';
import '@xyflow/react/dist/base.css';
import { Lock, CircleHelp, Check, X, Repeat } from 'lucide-react';
import { topoLevels, dependencies, ACTIONS } from '../lib/api';
import type { Run, Step, StepState, Workflow } from '../lib/api';
import { ACTION_HI, ACTION_ICON } from '../lib/meta';
import { stepTone } from './chips';

const W = 232;
const H = 96;
const GX = 64;
const GY = 26;
const ROW_GAP = 92;

type StationData = { step: Step; state?: StepState; index: number; mode: 'route' | 'run'; look?: 'pending' | 'focus' | 'dim' };
type StationNode = Node<StationData, 'station'>;


const Station = memo(function Station({ data }: NodeProps<StationNode>) {
  const { step, state, index, mode, look } = data;
  const Icon = ACTION_ICON[step.action];
  const tone = mode === 'route' ? 'plate' : state ? stepTone(state) : 'idle';
  const side = ACTIONS[step.action]?.sideEffect;
  return (
    <div className={`station st--${tone}${look ? ` st--${look}` : ''}`} data-step={step.id} title={`${step.title} (${step.action})`}>
      {(['l', 'r', 't', 'b'] as const).map((p) => (
        <span key={p}>
          <Handle type="target" id={`${p}-in`} position={pos(p)} isConnectable={false} />
          <Handle type="source" id={`${p}-out`} position={pos(p)} isConnectable={false} />
        </span>
      ))}
      <span className="st-lamp" aria-hidden="true" />
      <div className="st-body">
        <div className="st-hi dev">{ACTION_HI[step.action]}</div>
        <div className="st-title">{step.title}</div>
        <div className="st-meta">
          <Icon size={12} strokeWidth={2.4} />
          <span className="mono">{step.action}</span>
          {side && <span className="st-side">writes</span>}
        </div>
      </div>
      <span className="st-index num">{index}</span>
      {step.requires_approval && <span className="st-lock" title="Needs your approval"><Lock size={12} strokeWidth={2.8} /></span>}
      {mode === 'run' && state === 'deduplicated' && <span className="st-stamp"><Repeat size={11} /> already done</span>}
      {mode === 'run' && state === 'waiting_input' && <span className="st-badge"><CircleHelp size={13} /></span>}
      {mode === 'run' && state === 'succeeded' && <span className="st-badge st-badge--go"><Check size={12} strokeWidth={3} /></span>}
      {mode === 'run' && state === 'failed' && <span className="st-badge st-badge--stop"><X size={12} strokeWidth={3} /></span>}
    </div>
  );
});

/** Transitive reduction: drop a→c when c already reaches a through another dependency. Keeps the line readable. */
function reduce(deps: Map<string, Set<string>>): Map<string, Set<string>> {
  const memo = new Map<string, Set<string>>();
  const anc = (id: string): Set<string> => {
    const hit = memo.get(id);
    if (hit) return hit;
    const out = new Set<string>();
    memo.set(id, out);
    for (const d of deps.get(id) ?? []) { out.add(d); anc(d).forEach((x) => out.add(x)); }
    return out;
  };
  const res = new Map<string, Set<string>>();
  for (const [id, ds] of deps) {
    const keep = new Set<string>();
    for (const d of ds) {
      const viaOther = [...ds].some((o) => o !== d && anc(o).has(d));
      if (!viaOther) keep.add(d);
    }
    res.set(id, keep);
  }
  return res;
}

const pos = (p: 'l' | 'r' | 't' | 'b') => (p === 'l' ? Position.Left : p === 'r' ? Position.Right : p === 't' ? Position.Top : Position.Bottom);
const nodeTypes = { station: Station };

export function layout(wf: Workflow, perRowHint?: number) {
  const levels = topoLevels(wf);
  const n = levels.length;
  const perRow = perRowHint ?? (n <= 5 ? n : Math.ceil(n / 2));
  const maxPar = Math.max(1, ...levels.map((l) => l.length));
  const rowH = maxPar * H + (maxPar - 1) * GY;
  const posOf = new Map<string, { x: number; y: number; row: number; col: number }>();
  levels.forEach((lvl, li) => {
    const row = Math.floor(li / perRow);
    const k = li % perRow;
    const col = row % 2 === 0 ? k : perRow - 1 - k;
    const top = row * (rowH + ROW_GAP);
    lvl.forEach((id, j) => {
      const y = top + (rowH - (lvl.length * H + (lvl.length - 1) * GY)) / 2 + j * (H + GY);
      posOf.set(id, { x: col * (W + GX), y, row, col });
    });
  });
  return { posOf, levels };
}

/** Station numbers along the line (1-based), in the order a rider meets them. */
function orderOf(posOf: ReturnType<typeof layout>['posOf']) {
  const flat = [...posOf.entries()].sort((a, b) => a[1].row - b[1].row || (a[1].row % 2 ? b[1].col - a[1].col : a[1].col - b[1].col) || a[1].y - b[1].y);
  return new Map(flat.map(([id], i) => [id, i + 1]));
}
export const stationOrder = (wf: Workflow, perRow?: number) => orderOf(layout(wf, perRow).posOf);

type GraphProps = { wf: Workflow; run?: Run; mode: 'route' | 'run'; perRow?: number; reveal?: number; focus?: string[] | null };

/** Phones get a two-stop-wide line so stations stay readable. */
function useNarrow() {
  const q = '(max-width: 600px)';
  const [narrow, setNarrow] = useState(() => typeof window !== 'undefined' && window.matchMedia(q).matches);
  useEffect(() => {
    const m = window.matchMedia(q);
    const on = () => setNarrow(m.matches);
    m.addEventListener('change', on);
    return () => m.removeEventListener('change', on);
  }, []);
  return narrow;
}

function Graph({ wf, run, mode, perRow: perRowProp, reveal, focus }: GraphProps) {
  const narrow = useNarrow();
  const perRow = narrow ? 2 : perRowProp;
  const { posOf } = useMemo(() => layout(wf, perRow), [wf, perRow]);
  const deps = useMemo(() => reduce(dependencies(wf)), [wf]);
  const order = useMemo(() => orderOf(posOf), [posOf]);

  const nodes: StationNode[] = useMemo(() => wf.steps.map((s) => ({
    id: s.id,
    type: 'station',
    position: posOf.get(s.id) ?? { x: 0, y: 0 },
    data: {
      step: s, state: run?.steps[s.id]?.state, index: order.get(s.id) ?? 0, mode,
      look: reveal !== undefined && (order.get(s.id) ?? 0) > reveal ? 'pending' as const
        : focus && focus.length ? (focus.includes(s.id) ? 'focus' as const : 'dim' as const) : undefined,
    },
    draggable: false,
    selectable: false,
    width: W,
    height: H,
  })), [wf, posOf, run, mode, order, reveal, focus]);

  const edges: Edge[] = useMemo(() => {
    const out: Edge[] = [];
    for (const s of wf.steps) {
      for (const d of deps.get(s.id) ?? []) {
        const a = posOf.get(d);
        const b = posOf.get(s.id);
        if (!a || !b) continue;
        let sh = 'r-out';
        let th = 'l-in';
        if (a.row !== b.row) { sh = 'b-out'; th = 't-in'; }
        else if (b.x < a.x) { sh = 'l-out'; th = 'r-in'; }
        const srcState = run?.steps[d]?.state;
        const dstState = run?.steps[s.id]?.state;
        const passed = mode === 'run' && (srcState === 'succeeded' || srcState === 'deduplicated');
        const hidden = reveal !== undefined && Math.max(order.get(d) ?? 0, order.get(s.id) ?? 0) > reveal;
        const live = passed && dstState && ['running', 'waiting_approval', 'waiting_input', 'retrying'].includes(dstState);
        out.push({
          id: `${d}->${s.id}`,
          source: d,
          target: s.id,
          sourceHandle: sh,
          targetHandle: th,
          type: 'smoothstep',
          animated: Boolean(live),
          className: `track${passed ? ' track--passed' : ''}${live ? ' track--live' : ''}${mode === 'route' ? ' track--route' : ''}${hidden ? ' track--pending' : ''}${focus?.length && !(focus.includes(d) && focus.includes(s.id)) ? ' track--dim' : ''}`,
          pathOptions: { borderRadius: 18 },
        } as Edge);
      }
    }
    return out;
  }, [wf, deps, posOf, run, mode, reveal, order, focus]);

  return (
    <ReactFlow
      nodes={nodes}
      edges={edges}
      nodeTypes={nodeTypes}
      fitView
      fitViewOptions={{ padding: 0.1, maxZoom: 1.15 }}
      minZoom={0.3}
      maxZoom={1.6}
      nodesDraggable={false}
      nodesConnectable={false}
      elementsSelectable={false}
      zoomOnScroll={false}
      zoomOnPinch
      panOnScroll={false}
      preventScrolling={false}
      proOptions={{ hideAttribution: true }}
    >
      <Refit sig={`${wf.id}:${wf.version}:${wf.steps.length}:${perRow ?? ''}`} />
    </ReactFlow>
  );
}

function Refit({ sig }: { sig: string }) {
  const rf = useReactFlow();
  const first = useRef(true);
  useEffect(() => {
    if (first.current) { first.current = false; return; }
    const t = window.setTimeout(() => rf.fitView({ padding: 0.1, maxZoom: 1.15, duration: 300 }), 60);
    return () => window.clearTimeout(t);
  }, [sig, rf]);
  useEffect(() => {
    const onResize = () => rf.fitView({ padding: 0.1, maxZoom: 1.15 });
    window.addEventListener('resize', onResize);
    return () => window.removeEventListener('resize', onResize);
  }, [rf]);
  return null;
}

export function RouteGraph(props: GraphProps) {
  return (
    <div className="route-graph">
      <ReactFlowProvider>
        <Graph {...props} />
      </ReactFlowProvider>
    </div>
  );
}
