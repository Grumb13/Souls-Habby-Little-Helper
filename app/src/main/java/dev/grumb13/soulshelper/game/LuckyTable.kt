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
    val target: Int, val stored: Int, private val masks: IntArray, private val values: CharArray, private val scale: Float,
    val lineBonus: Float, val tileBonus: Float, val dotCost: Float,
) {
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
    internal fun fingerprint() = listOf(target, stored, scale, lineBonus, tileBonus, dotCost, masks.contentHashCode(), values.contentHashCode())

    /**
     * Værdien af et bræt, eller null hvis det ikke findes (kan ikke nås i spillet: fejlaflæsning).
     * Slutspillet regnes ud fra første bræt, der spørges om; kald [prepare] først, når mange skal bruges.
     */
    fun w(mask: Int, hold: Shape): Float? {
        val n = Board.count(mask)
        if (n >= target) return done(mask)
        if (n > stored) return endgameFor(mask).w(mask, hold)
        val i = masks.binarySearch(mask)
        if (i < 0) return null
        return values[i * 5 + hold.ordinal].code / scale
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
        private val w = FloatArray((1 shl free.size) * 5)

        private fun pack(mask: Int): Int { var k = 0; for (i in free.indices) if (mask and (1 shl free[i]) != 0) k = k or (1 shl i); return k }

        fun w(mask: Int, hold: Shape) = w[pack(mask) * 5 + hold.ordinal]

        init { if (!Native.on || !fast()) slow() }

        /** Som [slow], men i Rust (lucky.rs). */
        private fun fast(): Boolean {
            val moves = IntArray(3 * 125); var n = 0
            for (s in Shape.entries) for (t in 0 until Board.CELLS) {
                val c = pack(Board.cover(s, t / Board.N, t % Board.N) and root.inv())
                if (c != 0) { moves[n * 3] = s.ordinal; moves[n * 3 + 1] = c; moves[n * 3 + 2] = pack((1 shl t) and root.inv()); n++ }
            }
            return Native.luckyEndgame(moves, n, lines(), FloatArray(Board.CELLS + 1) { flipAll(it) }, Board.count(root), target, stored, lineBonus, tileBonus, dotCost, w)
        }

        /** Rækker og kolonner; hvad der allerede er vendt i root, er talt med. */
        private fun lines() = IntArray(2 * Board.N) { i ->
            var m = 0
            for (k in 0 until Board.N) m = m or if (i < Board.N) Board.bit(i, k) else Board.bit(k, i - Board.N)
            pack(m and root.inv())
        }

        private fun slow() {
            // Placeringerne set fra root: form, nye felter og prikkens felt (0 = allerede vendt).
            val shape = IntArray(125); val cov = IntArray(125); val dot = IntArray(125)
            var n = 0
            for (s in Shape.entries) for (t in 0 until Board.CELLS) {
                val c = pack(Board.cover(s, t / Board.N, t % Board.N) and root.inv())
                if (c != 0) { shape[n] = s.ordinal; cov[n] = c; dot[n] = pack((1 shl t) and root.inv()); n++ }
            }
            val lines = lines()
            val base = Board.count(root)
            val best = FloatArray(25)                 // [lagt form * 5 + form i Hold bagefter]
            for (k in (1 shl free.size) - 1 downTo 0) {
                val count = base + Integer.bitCount(k)
                if (count >= target) {
                    val v = -lineBonus * lines.count { it and k == it } - tileBonus * (count - target)
                    for (h in 0 until 5) w[k * 5 + h] = v
                    continue
                }
                if (count <= stored) continue         // står i filen
                best.fill(Float.MAX_VALUE)
                for (i in 0 until n) {
                    val a = k or cov[i]
                    if (a == k) continue
                    val cost = if (dot[i] == 0 || dot[i] and k != 0) 1f + dotCost else 1f
                    val b = shape[i] * 5
                    for (h in 0 until 5) { val v = cost + w[a * 5 + h]; if (v < best[b + h]) best[b + h] = v }
                }
                val flip = flipAll(count)
                for (h in 0 until 5) {
                    var sum = 0f
                    for (c in 0 until 5) sum += minOf(best[c * 5 + h], best[h * 5 + c], flip)
                    w[k * 5 + h] = sum / 5
                }
            }
        }
    }

    /** Hvad Flip All koster i placeringer med [count] vendte felter; uendeligt når det ikke giver mening. */
    fun flipAll(count: Int) = if (target == Board.CELLS) flipCost(count) else Float.POSITIVE_INFINITY

    companion object {
        private const val MAGIC = 0x4C504B32
        /** Største blok: så mange felter kan ét træk vende. */
        private const val MAX_CELLS = 5
        private const val PREPARE_FROM = 10
        private const val ENDGAME_CACHE = 4
        /**
         * Flip All: 160 billetter pr. uvendt felt mod 200 for en placering (højst 2400, som først nås
         * ved 15 uvendte). Samme priser i begge events og i runde 1 og 10 på vores skærmbilleder.
         */
        const val FLIP_TICKETS = 160
        const val FLIP_COST = FLIP_TICKETS / 200f
        /** Flip All giver ikke rundens kiste, så den skal være hentet først (80 % = 20 felter). */
        const val FLIP_FROM = 20

        fun flipCost(count: Int) = if (count >= FLIP_FROM) FLIP_COST * (Board.CELLS - count) else Float.POSITIVE_INFINITY

        fun read(input: InputStream): LuckyTable {
            val inf = java.util.zip.Inflater()
            try {
                DataInputStream(InflaterInputStream(input, inf, 1 shl 16).buffered(1 shl 16)).use { d ->
                    require(d.readInt() == MAGIC) { "not a Lucky Puzzle table" }
                    val target = d.readInt()
                    val n = d.readInt()
                    val scale = d.readInt().toFloat()
                    val line = d.readInt() / scale
                    val tile = d.readInt() / scale
                    val dot = d.readInt() / scale
                    val stored = d.readInt()
                    val masks = IntArray(n)
                    var rest = d
                    if (Native.on) {
                        // Resten i ét stykke: en maske fylder højst 4 bytes, og de fem værdier 10.
                        val data = ByteArray(n * 14); var size = 0
                        while (size < data.size) { val got = d.read(data, size, data.size - size); if (got < 0) break; size += got }
                        val values = CharArray(n * 5)
                        if (Native.luckyTable(data, size, masks, values)) return LuckyTable(target, stored, masks, values, scale, line, tile, dot)
                        rest = DataInputStream(ByteArrayInputStream(data, 0, size))   // afvist: Kotlin læser de samme bytes
                    }
                    var prev = 0
                    for (k in 0 until n) {
                        var v = 0; var shift = 0
                        while (true) {
                            val b = rest.readUnsignedByte()
                            v = v or ((b and 0x7f) shl shift)
                            if (b < 0x80) break
                            shift += 7
                        }
                        prev += v; masks[k] = prev
                    }
                    val values = CharArray(n * 5)
                    for (k in values.indices) values[k] = rest.readChar()
                    return LuckyTable(target, stored, masks, values, scale, line, tile, dot)
                }
            } finally { inf.end() }
        }

        /** Filnavnet i appens assets for et mål. */
        fun asset(target: Int) = "lucky$target.bin"
    }
}
