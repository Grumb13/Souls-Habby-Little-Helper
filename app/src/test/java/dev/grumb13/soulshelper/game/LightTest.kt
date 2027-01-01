package dev.grumb13.soulshelper.game

import dev.grumb13.soulshelper.Slow
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import kotlin.math.hypot
import kotlin.math.pow
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.experimental.categories.Category

/**
 * Rigtige billeder gjort mørkere, lysere, varmere og koldere og med glimt. Et værktøj må gerne sige, at det ikke kan se
 * brættet, men aldrig læse et andet bræt end i det rigtige billede.
 *
 * Glimtene er kunstige pletter, der dækker 60-80 % af et par felter. Ét billede kan ikke altid afsløre dem: spillets
 * egne
 * blink er lige så lyse. Mod dem hjælper kun, at værktøjerne kræver flere ens billeder i træk. De bliver derfor skrevet
 * ud, men får ikke testen til at fejle.
 */
@Category(Slow::class)
class LightTest {
    private fun load(f: File): Pixels {
        val src = ImageIO.read(f); val h = src.height * 1080 / src.width
        val img = java.awt.image.BufferedImage(1080, h, java.awt.image.BufferedImage.TYPE_INT_RGB)
        img.createGraphics().apply {
            setRenderingHint(
                java.awt.RenderingHints.KEY_INTERPOLATION,
                java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC
            )
            drawImage(src, 0, 0, 1080, h, null)
            dispose()
        }
        return Pixels(1080, h, img.getRGB(0, 0, 1080, h, null, 0, 1080))
    }

    private fun curve(p: Pixels, r: (Float) -> Float, g: (Float) -> Float, b: (Float) -> Float): Pixels {
        fun t(f: (Float) -> Float) = IntArray(256) { (f(it / 255f) * 255).toInt().coerceIn(0, 255) }
        val tr = t(r); val tg = t(g); val tb = t(b)
        return Pixels(p.width, p.height, IntArray(p.width * p.height) {
            val c = p[it % p.width, it / p.width]
            (tr[c shr 16 and 255] shl 16) or (tg[c shr 8 and 255] shl 8) or tb[c and 255]
        })
    }
    private fun gain(p: Pixels, r: Float, g: Float = r, b: Float = r) = curve(p, { it * r }, { it * g }, { it * b })
    private fun gamma(p: Pixels, k: Float) = { v: Float -> v.pow(k) }.let { curve(p, it, it, it) }

    /** Et hvidt skær med midten i ([x], [y]) (andel af billedet). */
    private fun glow(
        p: Pixels,
        x: Float,
        y: Float,
        radius: Float,
        top: Float
    ): Pixels = Pixels(p.width, p.height, IntArray(p.width * p.height) {
        val c = p[it % p.width, it / p.width]
        val a = top * (1 - hypot(
            it % p.width - x * p.width,
            it / p.width - y * p.height
        ) / (radius * p.width)).coerceAtLeast(
            0f
        )
        fun m(v: Int) = (v + (255 - v) * a).toInt()
        (m(c shr 16 and 255) shl 16) or (m(c shr 8 and 255) shl 8) or m(c and 255)
    })

    private val changes: Map<String, (Pixels) -> Pixels> = linkedMapOf(
        "mørk 90" to {
            gain(it, .9f)
        }, "mørk 80" to { gain(it, .8f) }, "mørk 65" to { gain(it, .65f) }, "mørk 50" to { gain(it, .5f) },
        "lys 110" to {
            gain(it, 1.1f)
        }, "lys 125" to { gain(it, 1.25f) }, "gamma 0,8" to { gamma(it, .8f) }, "gamma 1,25" to { gamma(it, 1.25f) },
        "varm lidt" to {
            gain(it, 1f, .93f, .8f)
        }, "varm" to {
            gain(it, 1f, .85f, .6f)
        }, "varm meget" to { gain(it, 1f, .75f, .4f) }, "kold" to { gain(it, .85f, .95f, 1f) },
        "slør 20" to { curve(it, { v -> v * .8f + .2f }, { v -> v * .8f + .2f }, { v -> v * .8f + .2f }) },
        "glimt midt" to {
            glow(it, .5f, .5f, .35f, .8f)
        }, "glimt venstre" to {
            glow(it, .25f, .45f, .25f, .6f)
        }, "glimt lille" to { glow(it, .6f, .55f, .1f, .7f) }, "glimt bredt" to { glow(it, .5f, .5f, 1.2f, .5f) },
    )

    /** Det læste bræt og de dele, der må mangle (null), men ikke være forkerte. */
    private data class Seen(val board: Any, val parts: List<Any?> = emptyList())
    private class Tool(val name: String, val find: (Pixels) -> Pair<Any, Seen>?, val read: (Pixels, Any) -> Seen?)

    private fun lucky(p: Pixels, g: BoardGrid) = if (!Calibrator.sits(p, g)) null else Detector.read(p, g).let {
        Seen(it.mask, listOf(it.current, if (it.holdUnknown) null else it.hold ?: "tom"))
    }
    private fun pets(r: PetScanner.Reading) = PetMemory.allPairs(r.cards)?.let { Seen(it.toList()) }
    private fun sweet(b: SweetGift.Board) = Seen(b.copy(swapsLeft = null), listOf(b.swapsLeft))
    private fun mimic(r: MimicScanner.Reading) = Seen(r.open to r.at, listOf(r.counted))

    private val tools = listOf(
        Tool("Lucky Puzzle", { p ->
            Calibrator.find(p)?.let { g -> lucky(p, g)?.let { g to it } }
        }, { p, g -> lucky(p, g as BoardGrid) }),
        Tool("Pet Memory", { p ->
            PetScanner.find(p)?.let { (f, r) -> pets(r)?.let { f to it } }
        }, { p, f -> PetScanner.read(p, f as PetScanner.Found)?.let { pets(it) } }),
        Tool("Magic Bingo", { p ->
            BingoScanner.find(p)?.let { (f, m) -> f to Seen(m) }
        }, { p, f -> BingoScanner.read(p, f as BingoScanner.Found)?.let { Seen(it) } }),
        Tool("Mimic Capture", { p ->
            MimicScanner.find(p)?.let { (f, r) -> f to mimic(r) }
        }, { p, f -> MimicScanner.read(p, f as MimicScanner.Found)?.let { mimic(it) } }),
        Tool("Sweet Gift", { p ->
            SweetGiftScanner.find(p)?.let { (f, b) -> f to sweet(b) }
        }, { p, f -> SweetGiftScanner.read(p, f as SweetGiftScanner.Found)?.let { sweet(it) } }),
    )

    /** Billeder, der kun kan læses, når lyset ændres lidt. Pladen passer med billedet før: ét hul mere og ét hop. */
    private val known = mapOf("mimic_t36.8.png" to Seen(436383236399041L to 10, listOf(1)))

    private fun wantedFile(f: File) = f.extension in setOf("png", "jpg") &&
        !f.name.contains("-hero-") &&
        !f.name.contains("-item-") &&
        !f.name.contains("_overlay")

    private fun readingIsOk(at: Pair<Any, Seen>?, seen: Seen?, name: String): Boolean {
        if (seen == null) return true
        return if (at == null) seen == known[name] else
            seen.board == at.second.board && seen.parts.zip(at.second.parts).all { (a, b) ->
                a == null || b == null || a == b
            }
    }

    private class LightSweep(val f: File, val rows: ConcurrentLinkedQueue<List<String>>)

    private fun recordTool(sweep: LightSweep, c: String, q: Pixels, t: Tool, at: Pair<Any, Seen>?) {
        for ((how, seen) in listOf(
            "find" to t.find(q)?.second,
            "read" to at?.let { t.read(q, it.first) }
        )) {
            if (at == null && seen == null) continue
            val ok = readingIsOk(at, seen, sweep.f.name)
            sweep.rows += listOf(
                t.name,
                how,
                c,
                if (seen == null) "ingen" else if (ok) "samme" else "FORKERT",
                sweep.f.name,
                if (ok) "" else "$seen i stedet for ${at?.second}"
            )
        }
    }

    private fun checkLight(
        f: File,
        px: Pixels,
        real: List<Pair<Any, Seen>?>,
        rows: ConcurrentLinkedQueue<List<String>>
    ) {
        val sweep = LightSweep(f, rows)
        for ((c, change) in changes) {
            val q = change(px)
            for ((t, at) in tools.zip(real)) recordTool(sweep, c, q, t, at)
        }
    }

    @Test fun lightNeverChangesTheBoard() {
        val files = listOf("../../test-images", "../../database/sources").flatMap {
            File(it).listFiles()?.toList() ?: emptyList()
        }
            // _overlay: vores egne markeringer er med på billedet.sortedBy { it.name }
            .filter { wantedFile(it) }
        val rows = ConcurrentLinkedQueue<List<String>>(); val pool = Executors.newFixedThreadPool(6)
        for (f in files) pool.execute {
            try {
                val px = load(f); val real = tools.map { it.find(px) }
                checkLight(f, px, real, rows)
            } catch (e: Throwable) { rows += listOf("-", "-", "-", "FORKERT", f.name, e.toString()) }
        }
        pool.shutdown(); pool.awaitTermination(30, TimeUnit.MINUTES)
        for (t in tools) for (c in changes.keys) {
            val r = rows.filter { it[0] == t.name && it[2] == c }
            println("LYS %-14s %-14s ".format(t.name, c) + listOf("find", "read").joinToString("   ") { h ->
                val s = r.filter { it[1] == h }
                "$h samme=${s.count { it[3] == "samme" }} ingen=${s.count { it[3] == "ingen" }} " +
                    "forkert=${s.count { it[3] == "FORKERT" }}"
            })
        }
        val wrong = rows.filter { it[3] == "FORKERT" }.sortedBy { it.toString() }
        wrong.forEach { println("LYS! $it") }
        val even = wrong.filter { !it[2].startsWith("glimt") }
        assertTrue("${even.size} forkerte aflæsninger", even.isEmpty())
    }
}
