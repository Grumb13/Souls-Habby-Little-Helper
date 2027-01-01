package dev.grumb13.soulshelper.game

import java.nio.ByteBuffer
import java.util.Locale

/** Samme arbejde i Kotlin og Rust på et tegnet billede: er svaret ens, og hvor lang tid tager det? */
object Compare {
    class Row(val name: String, val kotlin: Float, val rust: Float, val same: Boolean) {
        override fun toString() = String.format(Locale.US, "%s: Kotlin %.1f ms, Rust %.1f ms (%.1fx)%s", name, kotlin, rust, kotlin / rust.coerceAtLeast(0.001f), if (same) "" else " DIFFERENT ANSWER")
    }

    private const val HERO_W = 360

    /** [lucky]: værditabellen til Lucky Puzzle, som den ligger i appen. */
    fun run(width: Int, height: Int, lucky: ByteArray, rounds: Int = 9): List<Row> {
        require(width > 0 && height > 0) { "width and height must be positive" }
        val px = picture(width, height)
        // Mindst 2 rækker: i landskab kan den proportionale højde blive 0 eller ulige.
        val hh = maxOf(2, ((HERO_W.toLong() * height / width + 1) and 1L.inv()).toInt())
        val hero = picture(HERO_W, hh)
        val bytes = ByteBuffer.allocateDirect(HERO_W * hh * 4)
        for (p in hero.argb) { bytes.put((p shr 16).toByte()).put((p shr 8).toByte()).put(p.toByte()).put(-1) }
        bytes.rewind()
        val copy = FrameCopy()
        val table = LuckyTable.read(lucky.inputStream())
        return listOf(
            row("Lucky Puzzle, find", rounds) { Calibrator.find(px) },
            row("Pet Memory, find", rounds) { PetScanner.bestFit(px) },
            row("Magic Bingo, find", rounds) { BingoScanner.bestFit(px) },
            row("Mimic Capture, find", rounds) { MimicScanner.bestFit(px) },
            row("Sweet Gift, find", rounds) { SweetGiftScanner.bestFit(px) },
            row("Shrink picture, every read", rounds) { SmallImage(px, 540f).mean(1, 0f, 0f, width.toFloat(), height.toFloat()) },
            row("Find a Hero, find", rounds * 3) { HeroScanner.find(hero)?.let { it.table to it.hero } },
            row("Find a Hero, copy frame", rounds * 6) { IntArray(HERO_W * hh).also { copy.copy(bytes, HERO_W * 4, HERO_W, hh, it) }.contentHashCode() },
            row("Lucky Puzzle, read board", rounds * 3) { Detector.read(px, BoardGrid(width * 0.237f, height * 0.5f, width * 0.102f)) },
            row("Lucky Puzzle, load table", 3) { LuckyTable.read(lucky.inputStream()).fingerprint() },
            row("Lucky Puzzle, best move", 5) { table.forget(); Solver.suggest(LUCKY, Shape.T, Shape.L, table.target, table) },
            row("Magic Bingo, best move", 3) { Bingo.advise(0b1000100000100000100000000) },
            row("Mimic Capture, best move", 3) { Mimic.advise(MIMIC, 24) },
            row("Sweet Gift, best move", rounds) { SweetGift.solve(SWEET) },
        )
    }

    // En tung stilling i hvert spil.
    private const val LUCKY = 0b11111_11111
    private val MIMIC = (0 until 14).fold(Mimic.ALL) { m, i -> m and Mimic.bit(listOf(0, 3, 5, 8, 11, 13, 19, 21, 29, 34, 36, 40, 43, 47)[i]).inv() }
    private val SWEET = SweetGift.Board(rowGroups = listOf(0, 1, 0, 2, 1, 3), colGroups = listOf(0, 1, 2, 0, 3, 1), gates = SweetGift.bit(4) or SweetGift.bit(20),
        golds = SweetGift.bit(1) or SweetGift.bit(9) or SweetGift.bit(17) or SweetGift.bit(30) or SweetGift.bit(35), isGolden = false, bar = SweetGift.BarState.CAN_SWAP)

    /** Skiftevis Kotlin og Rust, så varme og andre apps rammer begge lige meget. */
    private fun row(name: String, rounds: Int, work: () -> Any?): Row {
        val ms = Array(2) { FloatArray(rounds) }
        var same = true
        for (i in -2 until rounds) {   // de to første varmer op
            val got = Array(2) { r ->
                Native.withEngine(r == 1) {
                    val t0 = System.nanoTime()
                    work().also { if (i >= 0) ms[r][i] = (System.nanoTime() - t0) / 1e6f }
                }
            }
            if (got[0] != got[1]) same = false
        }
        ms.forEach { it.sort() }
        return Row(name, ms[0][rounds / 2], ms[1][rounds / 2], same)
    }

    /** Et bord med 2x3 kort og spredte farvede felter: nok til, at alle værktøjer har noget at regne på. */
    private fun picture(w: Int, h: Int): Pixels {
        val a = IntArray(w * h)
        val cw = w * 0.22f; val ch = cw * 1.3f
        for (y in 0 until h) for (x in 0 until w) {
            val tile = (x * 24 / w) * 7 + (y * 50 / h) * 13
            a[y * w + x] = 0xff000000.toInt() or if (y < h * 0.4f) (tile * 0x2f6b3d and 0xffffff) else 0xD9C3A5
        }
        for (r in 0..1) for (c in 0..2) {
            val l = w / 2f + (c - 1) * cw * 1.25f - cw / 2; val t = h * 0.58f + r * ch * 1.085f - ch / 2
            // I landskab (og ved ekstreme formater) kan kortene ligge uden for billedet.
            val x0 = maxOf(0, l.toInt()); val x1 = minOf(w - 1, (l + cw).toInt())
            val y0 = maxOf(0, t.toInt()); val y1 = minOf(h - 1, (t + ch).toInt())
            for (y in y0..y1) for (x in x0..x1) a[y * w + x] = 0xff4a3a66.toInt()
        }
        return Pixels(w, h, a)
    }
}
