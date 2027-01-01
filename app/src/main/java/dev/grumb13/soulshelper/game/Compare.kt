package dev.grumb13.soulshelper.game

import java.nio.ByteBuffer
import java.util.Locale

/** Samme arbejde i Kotlin og Rust på et tegnet billede: er svaret ens, og hvor lang tid tager det? */
object Compare {
    class Row(val name: String, val kotlin: Float, val rust: Float, val same: Boolean) {
        override fun toString() = String.format(
            Locale.US,
            "%s: Kotlin %.1f ms, Rust %.1f ms (%.1fx)%s",
            name,
            kotlin,
            rust,
            kotlin / rust.coerceAtLeast(MIN_RUST_MS),
            if (same) "" else " DIFFERENT ANSWER"
        )
    }

    private const val HERO_W = 360

    /** [lucky]: værditabellen til Lucky Puzzle, som den ligger i appen. */
    fun run(width: Int, height: Int, lucky: ByteArray, rounds: Int = 9): List<Row> {
        require(width > 0 && height > 0) { "width and height must be positive" }
        val px = picture(width, height)
        // Mindst 2 rækker: i landskab kan den proportionale højde blive 0 eller ulige.
        val hh = maxOf(2, ((HERO_W.toLong() * height / width + 1) and 1L.inv()).toInt())
        val hero = picture(HERO_W, hh)
        val bytes = ByteBuffer.allocateDirect(HERO_W * hh * BYTES_PER_PIXEL)
        for (p in hero.argb) {
            bytes.put((p shr RED_SHIFT).toByte()).put((p shr GREEN_SHIFT).toByte()).put(p.toByte()).put(-1)
        }
        bytes.rewind()
        val copy = FrameCopy()
        val table = LuckyTable.read(lucky.inputStream())
        return listOf(
            row("Lucky Puzzle, find", rounds) { Calibrator.find(px) },
            row("Pet Memory, find", rounds) { PetScanner.bestFit(px) },
            row("Magic Bingo, find", rounds) { BingoScanner.bestFit(px) },
            row("Mimic Capture, find", rounds) { MimicScanner.bestFit(px) },
            row("Sweet Gift, find", rounds) { SweetGiftScanner.bestFit(px) },
            row("Shrink picture, every read", rounds) {
                SmallImage(px, PICTURE_TARGET).mean(1, 0f, 0f, width.toFloat(), height.toFloat())
            },
            row("Find a Hero, find", rounds * HERO_FIND_ROUNDS) { HeroScanner.find(hero)?.let { it.table to it.hero } },
            row("Find a Hero, copy frame", rounds * FRAME_COPY_ROUNDS) {
                IntArray(HERO_W * hh).also {
                    copy.copy(bytes, HERO_W * BYTES_PER_PIXEL, HERO_W, hh, it)
                }.contentHashCode()
            },
            row("Lucky Puzzle, read board", rounds * BOARD_READ_ROUNDS) {
                Detector.read(px, BoardGrid(width * BOARD_CX_FRAC, height * BOARD_CY_FRAC, width * BOARD_PITCH_FRAC))
            },
            row("Lucky Puzzle, load table", TABLE_LOAD_ROUNDS) { LuckyTable.read(lucky.inputStream()).fingerprint() },
            row("Lucky Puzzle, best move", BEST_MOVE_ROUNDS) {
                table.forget()
                Solver.suggest(LUCKY_BOARD, Shape.T, Shape.L, table.target, table)
            },
            row("Magic Bingo, best move", MINI_ROUNDS) { Bingo.advise(BINGO_BOARD) },
            row("Mimic Capture, best move", MINI_ROUNDS) { Mimic.advise(MIMIC, MIMIC_BOMBS) },
            row("Sweet Gift, best move", rounds) { SweetGift.solve(SWEET) },
        )
    }

    // En tung stilling i hvert spil.
    private const val LUCKY_BOARD = 0b11111_11111
    private val MIMIC = (0 until MIMIC_HOLE_COUNT).fold(Mimic.ALL) { m, i ->
        m and Mimic.bit(
            listOf(
                0,
                MIMIC_HOLE_R0C3,
                MIMIC_HOLE_R0C5,
                MIMIC_HOLE_R1C1,
                MIMIC_HOLE_R1C4,
                MIMIC_HOLE_R1C6,
                MIMIC_HOLE_R2C5,
                MIMIC_HOLE_R3C0,
                MIMIC_HOLE_R4C1,
                MIMIC_HOLE_R4C6,
                MIMIC_HOLE_R5C1,
                MIMIC_HOLE_R5C5,
                MIMIC_HOLE_R6C1,
                MIMIC_HOLE_R6C5
            )[i]
        ).inv()
    }
    private val SWEET = SweetGift.Board(rowGroups = listOf(
        0,
        1,
        0,
        2,
        1,
        SWEET_GROUP_D
    ), colGroups = listOf(0, 1, 2, 0, SWEET_GROUP_D, 1),
        gates = SweetGift.bit(SWEET_GATE_1) or SweetGift.bit(SWEET_GATE_2),
        golds = SweetGift.bit(SWEET_GOLD_1) or SweetGift.bit(SWEET_GOLD_2) or
            SweetGift.bit(SWEET_GOLD_3) or SweetGift.bit(SWEET_GOLD_4) or SweetGift.bit(SWEET_GOLD_5),
        isGolden = false, bar = SweetGift.BarState.CAN_SWAP)

    /** Skiftevis Kotlin og Rust, så varme og andre apps rammer begge lige meget. */
    private fun row(name: String, rounds: Int, work: () -> Any?): Row {
        val ms = Array(2) { FloatArray(rounds) }
        var same = true
        for (i in -WARMUP_ROUNDS until rounds) {   // de to første varmer op
            val got = Array(2) { r ->
                Native.withEngine(r == 1) {
                    val t0 = System.nanoTime()
                    work().also { if (i >= 0) ms[r][i] = (System.nanoTime() - t0) / NANOS_PER_MILLI }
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
        val cw = w * CARD_W_FRAC; val ch = cw * CARD_H_RATIO
        paintBackground(a, w, h)
        paintCards(a, w, h, cw, ch)
        return Pixels(w, h, a)
    }

    private fun paintBackground(a: IntArray, w: Int, h: Int) {
        for (y in 0 until h) for (x in 0 until w) {
            val tile = (x * TILE_COLS / w) * TILE_COL_WEIGHT + (y * TILE_ROWS / h) * TILE_ROW_WEIGHT
            a[y * w + x] = OPAQUE_BLACK or
                if (y < h * TOP_BAND_FRAC) (tile * TILE_GREEN and RGB_MASK) else PAPER_COLOR
        }
    }

    private fun paintCards(a: IntArray, w: Int, h: Int, cw: Float, ch: Float) {
        for (i in 0 until CARD_COUNT) {
            val r = i / CARD_COLUMNS; val c = i % CARD_COLUMNS
            val l = w / 2f + (c - 1) * cw * CARD_GAP - cw / 2
            val t = h * CARDS_TOP_FRAC + r * ch * CARD_ROW_PITCH - ch / 2
            // I landskab (og ved ekstreme formater) kan kortene ligge uden for billedet.
            val x0 = maxOf(0, l.toInt()); val x1 = minOf(w - 1, (l + cw).toInt())
            val y0 = maxOf(0, t.toInt()); val y1 = minOf(h - 1, (t + ch).toInt())
            for (y in y0..y1) for (x in x0..x1) a[y * w + x] = CARD_COLOR
        }
    }

    private const val MIN_RUST_MS = 0.001f
    private const val BYTES_PER_PIXEL = 4
    private const val RED_SHIFT = 16
    private const val GREEN_SHIFT = 8
    private const val PICTURE_TARGET = 540f
    private const val HERO_FIND_ROUNDS = 3
    private const val FRAME_COPY_ROUNDS = 6
    private const val BOARD_READ_ROUNDS = 3
    private const val TABLE_LOAD_ROUNDS = 3
    private const val BEST_MOVE_ROUNDS = 5
    private const val MINI_ROUNDS = 3
    private const val BOARD_CX_FRAC = 0.237f
    private const val BOARD_CY_FRAC = 0.5f
    private const val BOARD_PITCH_FRAC = 0.102f
    private const val BINGO_BOARD = 0b1000100000100000100000000
    private const val MIMIC_BOMBS = 24
    private const val MIMIC_HOLE_COUNT = 14
    private const val MIMIC_HOLE_R0C3 = 3
    private const val MIMIC_HOLE_R0C5 = 5
    private const val MIMIC_HOLE_R1C1 = 8
    private const val MIMIC_HOLE_R1C4 = 11
    private const val MIMIC_HOLE_R1C6 = 13
    private const val MIMIC_HOLE_R2C5 = 19
    private const val MIMIC_HOLE_R3C0 = 21
    private const val MIMIC_HOLE_R4C1 = 29
    private const val MIMIC_HOLE_R4C6 = 34
    private const val MIMIC_HOLE_R5C1 = 36
    private const val MIMIC_HOLE_R5C5 = 40
    private const val MIMIC_HOLE_R6C1 = 43
    private const val MIMIC_HOLE_R6C5 = 47
    private const val SWEET_GROUP_D = 3
    private const val SWEET_GATE_1 = 4
    private const val SWEET_GATE_2 = 20
    private const val SWEET_GOLD_1 = 1
    private const val SWEET_GOLD_2 = 9
    private const val SWEET_GOLD_3 = 17
    private const val SWEET_GOLD_4 = 30
    private const val SWEET_GOLD_5 = 35
    private const val WARMUP_ROUNDS = 2
    private const val NANOS_PER_MILLI = 1e6f
    private const val CARD_W_FRAC = 0.22f
    private const val CARD_H_RATIO = 1.3f
    private const val TILE_COLS = 24
    private const val TILE_COL_WEIGHT = 7
    private const val TILE_ROWS = 50
    private const val TILE_ROW_WEIGHT = 13
    private const val OPAQUE_BLACK = 0xff000000.toInt()
    private const val TOP_BAND_FRAC = 0.4f
    private const val TILE_GREEN = 0x2f6b3d
    private const val RGB_MASK = 0xffffff
    private const val PAPER_COLOR = 0xD9C3A5
    private const val CARD_GAP = 1.25f
    private const val CARDS_TOP_FRAC = 0.58f
    private const val CARD_COUNT = 6
    private const val CARD_COLUMNS = 3
    private const val CARD_ROW_PITCH = 1.085f
    private const val CARD_COLOR = 0xff4a3a66.toInt()
}
