package dev.grumb13.soulshelper

import java.util.EnumMap
import java.util.Locale

/**
 * Tidsmåling til testversionen: hvor lang tid tager billedet, scanningen og beregningen hver for sig?
 * Slukket i den udgivne app. Tallene ligger kun i hukommelsen og ses under Settings i testversionen.
 */
object Speed {
    /** [ours]: vores egen kode, som kan gøres hurtigere. Resten bestemmer Android og telefonen. */
    enum class Part(val label: String, val ours: Boolean) {
        SHOT("Wait for picture", false),
        COPY("Copy picture", false),
        FIND("Find board", true),
        READ("Read board", true),
        SOLVE("Best move", true),
        LOAD("Load table (once)", true),
        FRAME("Read one frame", true),
        GAP("Between frames, shuffle", false),
        LATE("Behind the screen", false),
    }

    /** Millisekunder: typisk (median), 95 % er højst [p95], og den langsomste. */
    class Stat(val count: Int, val median: Float, val p95: Float, val max: Float)

    @Volatile var on = false
    private const val KEEP = 2000   // de seneste målinger pr. del
    private const val MICROS_PER_MS = 1000f
    private const val MEDIAN_Q = 0.5f
    private const val P95_Q = 0.95f
    private const val NANOS_PER_MICROSECOND = 1000

    private class Samples { val us = IntArray(KEEP); var count = 0 }
    private val all = EnumMap<ToolId, EnumMap<Part, Samples>>(ToolId::class.java)

    inline fun <T> time(tool: ToolId?, part: Part, block: () -> T): T {
        if (!on) return block()
        val t0 = System.nanoTime()
        return block().also { add(tool, part, System.nanoTime() - t0) }
    }

    /** Kaldes fra flere tråde. */
    fun add(tool: ToolId?, part: Part, ns: Long) {
        if (!on || tool == null) return
        if (tool == ToolId.COLLAGE || ns < 0) return
        synchronized(all) {
            val s = all.getOrPut(tool) { EnumMap(Part::class.java) }.getOrPut(part) { Samples() }
            s.us[s.count++ % KEEP] = (ns / NANOS_PER_MICROSECOND).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        }
    }

    fun clear() = synchronized(all) { all.clear() }

    fun stats(tool: ToolId): Map<Part, Stat> = synchronized(all) {
        all[tool].orEmpty().mapValues { (_, s) ->
            val v = s.us.copyOf(minOf(s.count, KEEP)).also { it.sort() }
            fun at(q: Float) = v[((v.size - 1) * q + MEDIAN_Q).toInt()] / MICROS_PER_MS
            Stat(s.count, at(MEDIAN_Q), at(P95_Q), at(1f))
        }
    }

    /** Én linje pr. del. En stjerne er vores egen kode. */
    fun lines(tool: ToolId): List<String> = stats(tool).map { (p, s) ->
        String.format(
            Locale.US,
            "%s%s: %.1f ms (95%%: %.1f, max %.1f, n=%d)",
            p.label,
            if (p.ours) "*" else "",
            s.median,
            s.p95,
            s.max,
            s.count
        )
    }
}
