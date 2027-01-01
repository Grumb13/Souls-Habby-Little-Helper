package dev.grumb13.soulshelper.game

import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.InputStream
import java.util.zip.InflaterInputStream

/**
 * Den eksakte værdi af enhver stilling i Lucky Puzzle.
 *
 * w(mask, hold) = det der i gennemsnit mangler for at nå målet, når Hold indeholder [hold] og den
 * næste blok er tilfældig (de 5 former lige sandsynlige, antaget), talt i placeringer (200 billetter):
 *  - 1 pr. placering, plus [dotCost] hvis prikken må stå på et allerede vendt felt
 *  - minus [lineBonus] pr. hel række/kolonne og [tileBonus] pr. felt over målet, når målet er nået
 *  - mål 25: Flip All må bruges fra [FLIP_FROM] vendte felter og koster [FLIP_COST] pr. uvendt felt
 * De små tillæg skiller kun (næsten) lige gode træk ad: flere belønninger for de samme billetter.
 *
 * Brætter med højst [stored] vendte felter slås op i en fil, beregnet offline (spikes/solver/gen2).
 * Resten er få nok til at blive regnet præcist her ([Endgame]); det holder filen lille.
 * Ikke trådsikker: bruges kun fra scanningens worker-tråd.
 *
 * Fil: zlib-strøm med int magic "LPK2", target, n, scale, lineBonus, tileBonus, dotCost (de tre i
 * 1/scale), stored; n masker som varint-forskelle i stigende orden; n*5 uint16 = round(w * scale),
 * holds i rækkefølgen H3, L, O, T, PLUS.
 */
class LuckyTable private constructor(
    val target: Int, val stored: Int, private val masks: IntArray, private val values: CharArray,
    private val scale: Float, private val bonuses: Bonuses,
) {
    val lineBonus get() = bonuses.lineBonus
    val tileBonus get() = bonuses.tileBonus
    val dotCost get() = bonuses.dotCost

    /** 4-plads LRU over beregnede slutspil: undgår genberegning ved 1-frame glimt og delte efter-brætter. */
    private val endgames = ArrayDeque<Endgame>(ENDGAME_CACHE)

    private fun endgameFor(mask: Int): Endgame {
        val idx = endgames.indexOfFirst { it.root and mask == it.root }
        if (idx >= 0) {
            val e = endgames.removeAt(idx)
            endgames.addFirst(e)
            return e
        }
        val e = Endgame(mask)
        if (endgames.size >= ENDGAME_CACHE) endgames.removeLast()
        endgames.addFirst(e)
        return e
    }

    /** Glemmer de beregnede slutspil (til måling og tests). */
    internal fun forget() = endgames.clear()

    /** Ens tal for ens indhold (til måling og tests). */
    internal fun fingerprint() = listOf(
        target,
        stored,
        scale,
        lineBonus,
        tileBonus,
        dotCost,
        masks.contentHashCode(),
        values.contentHashCode()
    )

    /**
     * Værdien af et bræt, eller null hvis det ikke findes (kan ikke nås i spillet: fejlaflæsning).
     * Slutspillet regnes ud fra første bræt, der spørges om; kald [prepare] først, når mange skal bruges.
     */
    fun w(mask: Int, hold: Shape): Float? {
        val n = Board.count(mask)
        return when {
            n >= target -> done(mask)
            n > stored -> endgameFor(mask).w(mask, hold)
            else -> lookup(mask, hold)
        }
    }

    /** Slår [mask] op i filen; null hvis brættet ikke findes. */
    private fun lookup(mask: Int, hold: Shape): Float? {
        val i = masks.binarySearch(mask)
        return if (i < 0) null else values[i * SHAPE_COUNT + hold.ordinal].code / scale
    }

    /**
     * Hybrid slutspilsforberedelse: ved n >= [PREPARE_FROM] (10 → maks. 640 KB / 32k tilstande) regnes
     * ét fælles slutspil for resten af runden. Ved n <= 9 (fx 8 + 5 = 13) springes forberedelse over,
     * så kun de få faktiske n_after >= 13-kandidater beregnes dovent (maks. 82 KB, ~37× hurtigere ved n = 8).
     */
    fun prepare(mask: Int) {
        val n = Board.count(mask)
        if (n < PREPARE_FROM || n + MAX_CELLS <= stored || n >= target) return
        endgameFor(mask)
    }

    /** Værdien af et nået mål: kun belønningerne tæller. */
    private fun done(mask: Int) = -lineBonus * Board.fullLines(mask) - tileBonus * (Board.count(mask) - target)

    val states get() = masks.size

    /** Brætterne i filen, stigende. */
    fun mask(i: Int) = masks[i]

    /**
     * Alle brætter, der kan komme efter [root], regnet baglæns. Et bræt er nummereret efter hvilke af
     * roots uvendte felter der er vendt siden; et senere bræt har altid et højere nummer, så én
     * gennemgang oppefra og ned er nok.
     */
    private inner class Endgame(val root: Int) {
        private val free = (0 until Board.CELLS).filter { root and (1 shl it) == 0 }.toIntArray()
        private val w = FloatArray((1 shl free.size) * SHAPE_COUNT)

        private fun pack(mask: Int): Int {
            var k = 0
            for (i in free.indices) if (mask and (1 shl free[i]) != 0) k = k or (1 shl i)
            return k
        }

        fun w(mask: Int, hold: Shape) = w[pack(mask) * SHAPE_COUNT + hold.ordinal]

        init { if (!Native.on || !fast()) slow() }

        /** Placeringerne set fra root: form, nye felter og prikkens felt (0 = allerede vendt). */
        private fun buildMoves(): Moves {
            val shape = IntArray(MOVE_SLOTS); val cov = IntArray(MOVE_SLOTS); val dot = IntArray(MOVE_SLOTS)
            var n = 0
            for (s in Shape.entries) for (t in 0 until Board.CELLS) {
                val c = pack(Board.cover(s, t / Board.N, t % Board.N) and root.inv())
                if (c != 0) { shape[n] = s.ordinal; cov[n] = c; dot[n] = pack((1 shl t) and root.inv()); n++ }
            }
            return Moves(n, shape, cov, dot)
        }

        /** Som [slow], men i Rust (lucky.rs). */
        private fun fast(): Boolean {
            val m = buildMoves()
            val moves = IntArray(MOVE_STRIDE * MOVE_SLOTS)
            for (i in 0 until m.count) {
                moves[i * MOVE_STRIDE] = m.shape[i]
                moves[i * MOVE_STRIDE + 1] = m.cov[i]
                moves[i * MOVE_STRIDE + 2] = m.dot[i]
            }
            return Native.luckyEndgame(moves, m.count, lines(), FloatArray(Board.CELLS + 1) {
                flipAll(it)
            }, Board.count(root), target, stored, lineBonus, tileBonus, dotCost, w)
        }

        /** Rækker og kolonner; hvad der allerede er vendt i root, er talt med. */
        private fun lines() = IntArray(2 * Board.N) { i ->
            var m = 0
            for (k in 0 until Board.N) m = m or if (i < Board.N) Board.bit(i, k) else Board.bit(k, i - Board.N)
            pack(m and root.inv())
        }

        private fun slow() {
            val moves = buildMoves()
            val best = FloatArray(Board.CELLS)                 // [lagt form * 5 + form i Hold bagefter]
            val step = EndgameStep(moves, lines(), Board.count(root), best)
            for (k in (1 shl free.size) - 1 downTo 0) step.fill(k)
        }

        /** Ét bræt i gennemgangen baglæns; [best] er [lagt form * 5 + form i Hold bagefter]. */
        private inner class EndgameStep(
            private val moves: Moves, private val lines: IntArray, private val base: Int, private val best: FloatArray,
        ) {
            fun fill(k: Int) {
                val count = base + Integer.bitCount(k)
                if (count >= target) {
                    val v = -lineBonus * lines.count { it and k == it } - tileBonus * (count - target)
                    for (h in 0 until SHAPE_COUNT) w[k * SHAPE_COUNT + h] = v
                } else if (count > stored) {               // count <= stored står i filen
                    fillOpen(k, count)
                }
            }

            /** Bræt under målet: bedste træk pr. lagt form og form i Hold bagefter. */
            private fun fillOpen(k: Int, count: Int) {
                best.fill(Float.MAX_VALUE)
                for (i in 0 until moves.count) {
                    val a = k or moves.cov[i]
                    if (a == k) continue
                    val cost = if (moves.dot[i] == 0 || moves.dot[i] and k != 0) 1f + dotCost else 1f
                    val b = moves.shape[i] * SHAPE_COUNT
                    for (h in 0 until SHAPE_COUNT) updateBest(b, h, cost + w[a * SHAPE_COUNT + h])
                }
                val flip = flipAll(count)
                for (h in 0 until SHAPE_COUNT) {
                    var sum = 0f
                    for (c in 0 until SHAPE_COUNT) {
                        sum += minOf(best[c * SHAPE_COUNT + h], best[h * SHAPE_COUNT + c], flip)
                    }
                    w[k * SHAPE_COUNT + h] = sum / SHAPE_COUNT
                }
            }

            private fun updateBest(b: Int, h: Int, v: Float) {
                if (v < best[b + h]) best[b + h] = v
            }
        }
    }

    /** Placeringerne set fra en rods bræt: form, nye felter og prikkens felt. */
    private class Moves(val count: Int, val shape: IntArray, val cov: IntArray, val dot: IntArray)

    /** Resten af filen læst i ét stykke; [accepted] siger, om Rust-læseren tog den. */
    private class Bulk(val values: CharArray, val data: ByteArray, val size: Int, val accepted: Boolean)

    /** De tre tillæg, talt i placeringer: række/kolonne-bonus, felt-bonus og pris for prik på vendt felt. */
    private class Bonuses(val lineBonus: Float, val tileBonus: Float, val dotCost: Float)

    /** Hvad Flip All koster i placeringer med [count] vendte felter; uendeligt når det ikke giver mening. */
    fun flipAll(count: Int) = if (target == Board.CELLS) flipCost(count) else Float.POSITIVE_INFINITY

    companion object {
        private const val MAGIC = 0x4C504B32
        /** Største blok: så mange felter kan ét træk vende. */
        private const val MAX_CELLS = 5
        private const val PREPARE_FROM = 10
        private const val ENDGAME_CACHE = 4
        /** Antal blokformer; fem værdier pr. bræt i tabellen. */
        private const val SHAPE_COUNT = 5
        /** Felter pr. træk i Native.luckyEndgame: form, dækning og prikkens felt. */
        private const val MOVE_STRIDE = 3
        /** Højst 125 lovlige træk fra et bræt (5 former × 25 felter). */
        private const val MOVE_SLOTS = 125
        /** Højst 4 bytes maske + 5 × 2 bytes værdier pr. bræt. */
        private const val BYTES_PER_ROW = 14
        private const val VARINT_DATA_MASK = 0x7f
        private const val VARINT_CONTINUATION = 0x80
        private const val VARINT_BITS = 7
        private const val IO_BUFFER_BYTES = 1 shl 16
        /**
         * Flip All: 160 billetter pr. uvendt felt mod 200 for en placering (højst 2400, som først nås
         * ved 15 uvendte). Samme priser i begge events og i runde 1 og 10 på vores skærmbilleder.
         */
        const val FLIP_TICKETS = 160
        const val FLIP_COST = FLIP_TICKETS / 200f
        /** Flip All giver ikke rundens kiste, så den skal være hentet først (80 % = 20 felter). */
        const val FLIP_FROM = 20

        fun flipCost(count: Int) =
            if (count >= FLIP_FROM) FLIP_COST * (Board.CELLS - count) else Float.POSITIVE_INFINITY

        fun read(input: InputStream): LuckyTable {
            val inf = java.util.zip.Inflater()
            try {
                DataInputStream(InflaterInputStream(input, inf, IO_BUFFER_BYTES).buffered(IO_BUFFER_BYTES)).use { d ->
                    return parse(d)
                }
            } finally { inf.end() }
        }

        /** Læser én tabel fra den udpakkede strøm [d]. */
        private fun parse(d: DataInputStream): LuckyTable {
            require(d.readInt() == MAGIC) { "not a Lucky Puzzle table" }
            val target = d.readInt()
            val n = d.readInt()
            val scale = d.readInt().toFloat()
            val line = d.readInt() / scale
            val tile = d.readInt() / scale
            val dot = d.readInt() / scale
            val stored = d.readInt()
            val bonuses = Bonuses(line, tile, dot)
            val masks = IntArray(n)
            var rest = d
            if (Native.on) {
                val bulk = readBulk(d, n, masks)
                if (bulk.accepted)
                    return LuckyTable(target, stored, masks, bulk.values, scale, bonuses)
                // afvist: Kotlin læser de samme bytes
                rest = DataInputStream(ByteArrayInputStream(bulk.data, 0, bulk.size))
            }
            readMasks(rest, n, masks)
            val values = CharArray(n * SHAPE_COUNT)
            for (k in values.indices) values[k] = rest.readChar()
            return LuckyTable(target, stored, masks, values, scale, bonuses)
        }

        /** Resten i ét stykke: en maske fylder højst 4 bytes, og de fem værdier 10. */
        private fun readBulk(d: DataInputStream, n: Int, masks: IntArray): Bulk {
            val data = ByteArray(n * BYTES_PER_ROW); var size = 0
            while (size < data.size) {
                val got = d.read(data, size, data.size - size)
                if (got < 0) break
                size += got
            }
            val values = CharArray(n * SHAPE_COUNT)
            return Bulk(values, data, size, Native.luckyTable(data, size, masks, values))
        }

        /** Varint-forskellene læst over i [masks], stigende. */
        private fun readMasks(rest: DataInputStream, n: Int, masks: IntArray) {
            var prev = 0
            for (k in 0 until n) {
                prev += readVarint(rest); masks[k] = prev
            }
        }

        private fun readVarint(rest: DataInputStream): Int {
            var v = 0; var shift = 0
            while (true) {
                val b = rest.readUnsignedByte()
                v = v or ((b and VARINT_DATA_MASK) shl shift)
                if (b < VARINT_CONTINUATION) return v
                shift += VARINT_BITS
            }
        }

        /** Filnavnet i appens assets for et mål. */
        fun asset(target: Int) = "lucky$target.bin"
    }
}
