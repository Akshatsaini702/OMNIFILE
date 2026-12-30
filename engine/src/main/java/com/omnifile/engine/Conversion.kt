package com.omnifile.engine

import java.io.File
import java.util.PriorityQueue

/** Settings a conversion can use. Adapters read the ones that apply to them. */
data class ConvertOptions(
    val quality: Int = 90,             // 1..100 for lossy pictures
    val dpi: Int = 150,                // pages to pictures
    val maxSide: Int = 0,              // 0 keeps the size
    val audioKbps: Int = 192,
    val videoPreset: String = "high",  // low, medium, high, original
    val password: String? = null,
)

/** One declared conversion. Everything the person should know about it is stated here, by the adapter. */
data class Edge(
    val from: String, val to: String, val engine: String,
    val lossless: Boolean, val keepsMetadata: Boolean, val keepsStructure: Boolean,
    val note: String = "", val chainable: Boolean = true, val online: Boolean = false,
)

interface ConverterAdapter {
    val engine: String
    val edges: List<Edge>
    /** Writes one or more files into [outDir] and returns them. */
    fun convert(input: File, name: String, from: String, to: String, options: ConvertOptions, outDir: File, work: Work): List<File>
}

data class Route(val steps: List<Edge>) {
    val lossless get() = steps.all { it.lossless }
    val keepsMetadata get() = steps.all { it.keepsMetadata }
    val keepsStructure get() = steps.all { it.keepsStructure }
    val notes get() = steps.map { it.note }.filter { it.isNotBlank() }.distinct()
    val engines get() = steps.map { it.engine }.distinct()
}

/** Finds conversions by walking the edges that adapters declare, so nothing is a hardcoded pair list. */
class ConversionGraph(private val adapters: List<ConverterAdapter>) {
    private val edges: Map<String, List<Pair<Edge, ConverterAdapter>>> =
        adapters.flatMap { a -> a.edges.map { it to a } }.groupBy { it.first.from }
    val edgeCount get() = edges.values.sumOf { it.size }

    fun route(from: String, to: String): Route? = search(from)[to]?.let { Route(it) }
    fun targets(from: String): Map<String, Route> = search(from).mapValues { Route(it.value) }

    private fun search(from: String): Map<String, List<Edge>> {
        data class Node(val id: String, val cost: Double, val path: List<Edge>)
        val best = HashMap<String, List<Edge>>()
        val seen = HashSet<String>()
        val q = PriorityQueue<Node>(compareBy { it.cost }).apply { add(Node(from, 0.0, emptyList())) }
        while (q.isNotEmpty()) {
            val n = q.poll()!!
            if (!seen.add(n.id)) continue
            if (n.path.isNotEmpty()) best[n.id] = n.path
            if (n.path.size >= 3 || n.path.lastOrNull()?.chainable == false) continue
            edges[n.id].orEmpty().forEach { (e, _) ->
                if (e.to !in seen && e.to != from) q.add(Node(e.to, n.cost + 1 + (if (e.lossless) 0.0 else .4) + (if (e.keepsStructure) 0.0 else .3), n.path + e))
            }
        }
        return best
    }

    fun run(input: File, name: String, from: String, to: String, options: ConvertOptions, outDir: File, work: Work): Result {
        val route = route(from, to) ?: fail("OmniFile can't turn ${Formats[from].label} into ${Formats[to].label}.")
        var current = input; var currentName = name; var out = listOf(input)
        route.steps.forEachIndexed { i, e ->
            val last = i == route.steps.lastIndex
            val adapter = edges.getValue(e.from).first { it.first === e }.second
            val dir = if (last) outDir else work.tempDir()
            out = adapter.convert(current, currentName, e.from, e.to, options, dir, work.slice(i / route.steps.size.toFloat(), (i + 1f) / route.steps.size))
            if (out.isEmpty()) fail("The converter produced no file.")
            out.forEach { Validator.check(it, e.to) }
            if (!last && out.size > 1) fail("This file has several parts, so it can't go through ${Formats[e.to].label}.")
            current = out.first(); currentName = current.name
        }
        return Result(out, route.notes.joinToString(" "))
    }
}
