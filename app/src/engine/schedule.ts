import { findRefs } from './template';
import type { Workflow } from './types';

/**
 * Graph algorithms over a workflow. Edges are the explicit `depends_on` plus
 * every `{{step.field}}` reference (a step must run after what it reads).
 */

export function dependencies(wf: Workflow): Map<string, Set<string>> {
  const ids = new Set(wf.steps.map((s) => s.id));
  const deps = new Map<string, Set<string>>();
  for (const step of wf.steps) {
    const set = deps.get(step.id) ?? new Set<string>();
    for (const d of step.depends_on ?? []) if (ids.has(d) && d !== step.id) set.add(d);
    for (const ref of findRefs(step.inputs)) if (ids.has(ref.root) && ref.root !== step.id) set.add(ref.root);
    deps.set(step.id, set);
  }
  return deps;
}

/**
 * Kahn's algorithm, level by level: every step in a level depends only on
 * earlier levels, so a level can run concurrently. Steps caught in a cycle
 * (which the validator rejects) are returned as a final level so the graph
 * can still be drawn.
 */
export function topoLevels(wf: Workflow): string[][] {
  const deps = dependencies(wf);
  const indegree = new Map<string, number>();
  const dependents = new Map<string, string[]>();
  for (const [id, ds] of deps) {
    indegree.set(id, (indegree.get(id) ?? 0) + ds.size);
    for (const d of ds) dependents.set(d, [...(dependents.get(d) ?? []), id]);
  }
  const order = wf.steps.map((s) => s.id);
  const levels: string[][] = [];
  let frontier = order.filter((id) => indegree.get(id) === 0);
  const placed = new Set<string>();
  while (frontier.length) {
    levels.push(frontier);
    frontier.forEach((id) => placed.add(id));
    const next = new Set<string>();
    for (const id of frontier) {
      for (const dep of dependents.get(id) ?? []) {
        const n = (indegree.get(dep) ?? 0) - 1;
        indegree.set(dep, n);
        if (n === 0) next.add(dep);
      }
    }
    frontier = order.filter((id) => next.has(id)); // keep declaration order inside a level
  }
  const leftover = order.filter((id) => !placed.has(id) && deps.has(id));
  if (leftover.length) levels.push(leftover);
  return levels;
}

/** Depth-first search for a cycle. Returns the cycle as a path (first id repeated at the end), or null. */
export function findCycle(wf: Workflow): string[] | null {
  const deps = dependencies(wf);
  const WHITE = 0, GREY = 1, BLACK = 2;
  const color = new Map<string, number>();
  const stack: string[] = [];

  const visit = (id: string): string[] | null => {
    color.set(id, GREY);
    stack.push(id);
    for (const d of deps.get(id) ?? []) {
      const c = color.get(d) ?? WHITE;
      if (c === GREY) return [...stack.slice(stack.indexOf(d)), d];
      if (c === WHITE) {
        const found = visit(d);
        if (found) return found;
      }
    }
    stack.pop();
    color.set(id, BLACK);
    return null;
  };

  for (const id of deps.keys()) {
    if ((color.get(id) ?? WHITE) === WHITE) {
      const cycle = visit(id);
      if (cycle) return cycle.reverse(); // dependency order reads naturally: a → b → a
    }
  }
  return null;
}

/** Every step that (transitively) depends on `id`. */
export function descendants(wf: Workflow, id: string): Set<string> {
  const deps = dependencies(wf);
  const out = new Set<string>();
  let grew = true;
  while (grew) {
    grew = false;
    for (const [step, ds] of deps) {
      if (out.has(step)) continue;
      if (ds.has(id) || [...ds].some((d) => out.has(d))) {
        out.add(step);
        grew = true;
      }
    }
  }
  return out;
}
