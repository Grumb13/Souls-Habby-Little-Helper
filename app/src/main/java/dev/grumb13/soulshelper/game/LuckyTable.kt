package dev.grumb13.soulshelper.game

import java.io.DataInputStream
import java.io.InputStream
import java.util.zip.InflaterInputStream

/**
 * Den eksakte værditabel for Lucky Puzzle, beregnet offline (spikes/solver/search, `Gen`).
 *
 * w(mask, hold) = forventet antal placeringer, der mangler for at nå målet, når Hold indeholder
 * [hold] og den aktuelle blok er tilfældig (de 5 former lige sandsynlige, antaget). Tabellen dækker
 * alle brætter, man kan nå med lovlige træk; brætter med mindst [target] vendte felter er færdige (0).
 *
 * Fil: zlib-indpakket DEFLATE-strøm (standard Inflater, ikke nowrap) med int magic "LPK1", target, n, scale; n masker som varint-forskelle i
 * stigende orden; n*5 uint16 = round(w * scale), holds i rækkefølgen H3, L, O, T, PLUS.
 */
class LuckyTable private constructor(val target: Int, private val masks: IntArray, private val values: CharArray, private val scale: Float) {

    /** Forventede resterende placeringer, eller null hvis brættet ikke findes i tabellen (fejlaflæsning). */
    fun w(mask: Int, hold: Shape): Float? {
        if (Board.count(mask) >= target) return 0f
        val i = masks.binarySearch(mask)
        if (i < 0) return null
        return values[i * 5 + hold.ordinal].code / scale
    }

    val states get() = masks.size

    /** Ikke-færdige brætter i tabellen, stigende. */
    fun mask(i: Int) = masks[i]

    companion object {
        private const val MAGIC = 0x4C504B31

        fun read(input: InputStream): LuckyTable {
            DataInputStream(InflaterInputStream(input, java.util.zip.Inflater(), 1 shl 16).buffered(1 shl 16)).use { d ->
                require(d.readInt() == MAGIC) { "not a Lucky Puzzle table" }
                val target = d.readInt()
                val n = d.readInt()
                val scale = d.readInt().toFloat()
                val masks = IntArray(n)
                var prev = 0
                for (k in 0 until n) {
                    var v = 0; var shift = 0
                    while (true) {
                        val b = d.readUnsignedByte()
                        v = v or ((b and 0x7f) shl shift)
                        if (b < 0x80) break
                        shift += 7
                    }
                    prev += v; masks[k] = prev
                }
                val values = CharArray(n * 5)
                for (k in values.indices) values[k] = d.readChar()
                return LuckyTable(target, masks, values, scale)
            }
        }

        /** Filnavnet i appens assets for et mål. */
        fun asset(target: Int) = "lucky$target.bin"
    }
}
