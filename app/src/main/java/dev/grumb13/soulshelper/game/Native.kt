package dev.grumb13.soulshelper.game

import android.annotation.SuppressLint
import java.nio.ByteBuffer
import java.util.function.BooleanSupplier

/**
 * De tunge pixelløkker og beregninger i Rust (native/), som er standard på alle telefoner. Kan biblioteket ikke
 * indlæses, eller afviser det et billede, regner Kotlin det samme ud.
 */
@Suppress("LongParameterList", "TooManyFunctions") // JNI-signaturer følger Rust (pixels.rs)
object Native {
    // load(sti) bruges kun af tests; på telefonen er egenskaben ikke sat.
    @SuppressLint("UnsafeDynamicallyLoadedCode")
    val loaded: Boolean = try {
        // Tests på computeren peger på filen; på telefonen ligger den i appen.
        val file = System.getProperty("souls.native")
        if (file != null) System.load(file) else System.loadLibrary("souls_pixels")
        true
    } catch (_: LinkageError) { false }   // biblioteket er valgfrit; false betyder, at Kotlin regner

    /** Kan slås fra for at sammenligne med Kotlin. */
    @Volatile private var enabled = loaded
    private val forced = ThreadLocal<Boolean>()

    /**
     * Global indstilling, eller den tråd-lokale overskrivning fra [withEngine].
     * Sætter altid den globale indstilling (test-API'et er uændret).
     */
    var on: Boolean
        get() = forced.get() ?: enabled
        set(v) { enabled = v && loaded }

    /**
     * Kør [block] med Rust (eller Kotlin) på denne tråd uden at ændre den globale indstilling.
     * Bruges fx af Compare, så en måling ikke skifter motoren for HelperService samtidig.
     */
    fun <T> withEngine(on: Boolean, block: () -> T): T {
        val before = forced.get()
        forced.set(on && loaded)
        return try { block() } finally {
            if (before == null) forced.remove() else forced.set(before)
        }
    }

    // Numrene kendes også af `best` i pixels.rs.
    const val PETS = 0
    const val BINGO = 1
    const val MIMIC = 2
    const val SWEET = 3

    external fun shrink(
        argb: IntArray,
        width: Int,
        height: Int,
        factor: Int,
        r: IntArray,
        g: IntArray,
        b: IntArray
    ): Boolean
    external fun best(
        kind: Int,
        r: IntArray,
        g: IntArray,
        b: IntArray,
        w: Int,
        h: Int,
        grids: FloatArray,
        n: Int,
        above: Float
    ): Int
    external fun gapRuns(argb: IntArray, w: Int, h: Int, tol: Int, cols: IntArray, rows: IntArray): Boolean
    external fun boxes(
        argb: IntArray,
        w: Int,
        h: Int,
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
        minW: Int,
        maxW: Int,
        out: IntArray
    ): Int
    external fun frame(buffer: ByteBuffer, stride: Int, w: Int, h: Int, argb: IntArray): Boolean
    external fun mimicFaces(
        r: IntArray,
        g: IntArray,
        b: IntArray,
        w: Int,
        h: Int,
        cx: Float,
        cy: Float,
        scale: Float,
        out: IntArray
    ): Boolean
    /** [buffer] er en HardwareBuffer. False: billedet kan ikke læses direkte. */
    external fun picture(buffer: Any, w: Int, h: Int, argb: IntArray): Boolean

    // Lucky Puzzle. False: afvist, så Kotlin må regne.
    external fun luckyRead(argb: IntArray, w: Int, h: Int, tiles: IntArray, trays: FloatArray, out: IntArray): Boolean
    external fun luckyTable(data: ByteArray, size: Int, masks: IntArray, values: CharArray): Boolean
    external fun luckyEndgame(
        moves: IntArray, n: Int, lines: IntArray, flip: FloatArray, base: Int, target: Int, stored: Int,
        lineBonus: Float, tileBonus: Float, dotCost: Float, out: FloatArray
    ): Boolean

    // Beregninger: 1 = svar i out, 0 = intet svar (eller afbrudt), -2 = afvist, så Kotlin må regne.
    external fun bingo(lines: IntArray, free: Int, left: Int, chest: Boolean, stop: BooleanSupplier, out: IntArray): Int
    external fun mimic(open: Long, at: Int, bombs: Int, trust: Boolean, stop: BooleanSupplier, out: IntArray): Int
    external fun sweet(
        groups: IntArray,
        gates: Long,
        golds: Long,
        favorite: Int,
        goldFirst: Boolean,
        budget: Int,
        cross: Boolean,
        out: IntArray
    ): Int
}

/** Midte x, midte y og størrelse for hvert gitter i [Grids.at]. */
internal const val FLOATS_PER_GRID = 3
private const val INITIAL_GRID_CAPACITY = 1024
private const val CAPACITY_GROWTH = 2

/** Gitre (midte og størrelse), der skal prøves i rækkefølge. */
internal class Grids {
    var at = FloatArray(FLOATS_PER_GRID * INITIAL_GRID_CAPACITY); private set
    var n = 0; private set

    fun add(cx: Float, cy: Float, scale: Float) {
        if (n * FLOATS_PER_GRID == at.size) at = at.copyOf(at.size * CAPACITY_GROWTH)
        at[n * FLOATS_PER_GRID] = cx; at[n * FLOATS_PER_GRID + 1] = cy; at[n * FLOATS_PER_GRID + 2] = scale; n++
    }

    /** Nummeret på det første gitter, der passer bedst og bedre end [above], eller -1. */
    inline fun best(s: SmallImage, kind: Int, above: Float, fit: (Float, Float, Float) -> Float): Int {
        if (Native.on) s.best(kind, this, above).let { if (it >= -1) return it }
        var top = above; var best = -1
        for (i in 0 until n) {
            val f = fit(at[i * FLOATS_PER_GRID], at[i * FLOATS_PER_GRID + 1], at[i * FLOATS_PER_GRID + 2])
            if (f > top) { top = f; best = i }
        }
        return best
    }
}
