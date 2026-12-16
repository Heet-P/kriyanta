package com.naanstop.kriyanta.core

/*
 * Graph algorithms over a workflow. Port of app/src/engine/schedule.ts.
 * Edges are the explicit `depends_on` plus every `{{step.field}}` reference (a step must run after what it reads).
 */

fun dependencies(wf: Workflow): Map<String, Set<String>> {
    val ids = wf.steps.map { it.id }.toSet()
    val deps = linkedMapOf<String, LinkedHashSet<String>>()
    for (step in wf.steps) {
        val set = deps.getOrPut(step.id) { linkedSetOf() }
        for (d in step.dependsOn) if (d in ids && d != step.id) set.add(d)
        for (ref in findRefs(step.inputs)) if (ref.root in ids && ref.root != step.id) set.add(ref.root)
    }
    return deps
}

/**
 * Kahn's algorithm, level by level: every step in a level depends only on earlier levels, so a level can run
 * concurrently. Steps caught in a cycle (which the validator rejects) are returned as a final level so the graph
 * can still be drawn.
 */
fun topoLevels(wf: Workflow): List<List<String>> {
    val deps = dependencies(wf)
    val indegree = mutableMapOf<String, Int>()
    val dependents = mutableMapOf<String, MutableList<String>>()
    for ((id, ds) in deps) {
        indegree[id] = (indegree[id] ?: 0) + ds.size
        for (d in ds) dependents.getOrPut(d) { mutableListOf() }.add(id)
    }
    val order = wf.steps.map { it.id }
    val levels = mutableListOf<List<String>>()
    var frontier = order.filter { indegree[it] == 0 }
    val placed = mutableSetOf<String>()
    while (frontier.isNotEmpty()) {
        levels.add(frontier)
        placed.addAll(frontier)
        val next = mutableSetOf<String>()
        for (id in frontier) {
            for (dep in dependents[id] ?: emptyList<String>()) {
                val n = (indegree[dep] ?: 0) - 1
                indegree[dep] = n
                if (n == 0) next.add(dep)
            }
        }
        frontier = order.filter { it in next } // keep declaration order inside a level
    }
    val leftover = order.filter { it !in placed && it in deps }
    if (leftover.isNotEmpty()) levels.add(leftover)
    return levels
}

/** Depth-first search for a cycle. Returns the cycle as a path (first id repeated at the end), or null. */
fun findCycle(wf: Workflow): List<String>? {
    val deps = dependencies(wf)
    val color = mutableMapOf<String, Int>() // 0 white, 1 grey, 2 black
    val stack = mutableListOf<String>()

    fun visit(id: String): List<String>? {
        color[id] = 1
        stack.add(id)
        for (d in deps[id] ?: emptySet()) {
            val c = color[d] ?: 0
            if (c == 1) return stack.subList(stack.indexOf(d), stack.size).toList() + d
            if (c == 0) visit(d)?.let { return it }
        }
        stack.removeAt(stack.size - 1)
        color[id] = 2
        return null
    }

    for (id in deps.keys) {
        if ((color[id] ?: 0) == 0) {
            visit(id)?.let { return it.reversed() } // dependency order reads naturally: a → b → a
        }
    }
    return null
}

/** Every step that (transitively) depends on `id`. */
fun descendants(wf: Workflow, id: String): Set<String> {
    val deps = dependencies(wf)
    val out = linkedSetOf<String>()
    var grew = true
    while (grew) {
        grew = false
        for ((step, ds) in deps) {
            if (step in out) continue
            if (id in ds || ds.any { it in out }) {
                out.add(step)
                grew = true
            }
        }
    }
    return out
}
