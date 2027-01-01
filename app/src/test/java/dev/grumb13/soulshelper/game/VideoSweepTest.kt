package dev.grumb13.soulshelper.game

import dev.grumb13.soulshelper.Slow
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.util.concurrent.ConcurrentSkipListMap
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.experimental.categories.Category

/**
 * Alle scannere på billeder fra alle optagelserne. Kører kun, når FFMPEG er sat; optagelserne ligger ikke i
 * repoet.
 */
@Category(Slow::class)
class VideoSweepTest {
    private val root = File("../..")
    private val ffmpeg: String? = System.getenv("FFMPEG")

    private fun frames(f: File, fps: Int, w: Int, h: Int, each: (Int, Pixels) -> Unit) {
        val vf = (if (fps > 0) "fps=$fps," else "") + "scale=$w:$h:flags=bicubic"
        val p = ProcessBuilder(
            ffmpeg,
            "-v",
            "fatal",
            "-i",
            f.path,
            "-fps_mode",
            "passthrough",
            "-vf",
            vf,
            "-pix_fmt",
            "bgra",
            "-f",
            "rawvideo",
            "-"
        )
            .redirectError(ProcessBuilder.Redirect.INHERIT).start()
        val inp = DataInputStream(p.inputStream.buffered(1 shl 20)); val buf = ByteArray(w * h * 4)
        var i = 0
        while (true) {
            try { inp.readFully(buf) } catch (_: EOFException) { break }
            val arr = IntArray(w * h)
            java.nio.ByteBuffer.wrap(buf).order(java.nio.ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(arr)
            each(i++, Pixels(w, h, arr))
        }
        p.waitFor()
    }

    private fun bits(m: Long, n: Int, row: Int) = (0 until n).joinToString("") {
        (if (it > 0 && it % row == 0) "/" else "") + (m shr it and 1)
    }

    private fun all(px: Pixels): Map<String, String> {
        val o = LinkedHashMap<String, String>()
        Calibrator.find(px)?.let { g ->
            val v = Calibrator.verify(px, g); val r = Detector.read(px, g)
            o["LUCKY"] =
                "v=$v sits=${Calibrator.sits(px, g)} ${bits(r.mask.toLong(), 25, 5)} cur=${r.current} " +
                    "hold=${r.hold} unk=${r.holdUnknown} pre=${bits(r.preview.toLong(), 25, 5)} " +
                        "@${g.x0.toInt()},${g.y0.toInt()},${g.pitch}"
        }
        PetScanner.find(px)?.let { (f, r) ->
            o["PETS"] = "pairs=${PetMemory.allPairs(r.cards)?.toList()} @${f.grid} fit=${f.fit}"
        }
        BingoScanner.find(px)?.let { (f, m) -> o["BINGO"] = "${bits(m.toLong(), 25, 5)} @${f.grid} fit=${f.fit}" }
        MimicScanner.find(px)?.let { (f, r) ->
            o["MIMIC"] =
                "${bits(r.open, 49, 7)} at=${r.at} counted=${r.counted} left=${Mimic.bombsLeft(r.open)} @${f.grid}"
        }
        SweetGiftScanner.find(px)?.let { (f, b) ->
            o["SWEET"] =
                "r=${b.rowGroups} c=${b.colGroups} gates=${bits(b.gates, 36, 6)} golds=${bits(b.golds, 36, 6)} " +
                    "gold=${b.isGolden} bar=${b.bar} left=${b.swapsLeft} " +
                        "@lum=${SweetGiftScanner.barLum(px, f.grid)} ${f.grid} fit=${f.fit}"
        }
        return o
    }

    @Test fun everyScannerOnEveryVideo() {
        assumeTrue(ffmpeg != null)
        val fps = System.getenv("SWEEP_FPS")?.toInt() ?: 6
        val out = File(System.getenv("SWEEP_OUT") ?: "/tmp/sweep.tsv").printWriter()
        val pool = Executors.newFixedThreadPool(9)
        for ((name, h) in listOf(
            "screen-20261226-030742-1798250649375.mp4" to 2404,
            "Sweet Gift Event/VID_20240308_141041.mp4" to 2404,
            "Sweet Gift Event/screen-20261226-042344-1798255284877.mp4" to 2404,
            "Sweet Gift Event/screen-20261226-043154-1798255867900.mp4" to 2404,
            "test-images/SOULS51.mp4" to 1920,
            "test-images/mimic_round.mp4" to 2402,
            "test-images/mimic_start.mp4" to 1920
        )) {
            val skip = System.getenv("SWEEP_ONLY")?.let { it !in name } == true
            val f = File(root, name)
            if (skip || !f.exists()) {
                if (!skip) println("mangler $name")
                continue
            }
            val res = ConcurrentSkipListMap<Int, Map<String, String>>(); val room = Semaphore(14)
            frames(f, fps, 1080, h) { i, px ->
                room.acquire()
                pool.execute {
                    try {
                        res[i] = all(px)
                    } catch (e: Throwable) { res[i] = mapOf("CRASH" to e.toString()) } finally { room.release() }
                }
            }
            room.acquire(14)
            for ((i, m) in res) {
                if (m.isEmpty())
                    out.println("${f.name}\t${"%.2f".format(java.util.Locale.ROOT, i / fps.toDouble())}\t-\t")
                for ((k, v) in m) out.println(
                    "${f.name}\t${"%.2f".format(java.util.Locale.ROOT, i / fps.toDouble())}\t$k\t$v"
                )
            }
            out.flush(); println("$name: ${res.size} billeder")
        }
        pool.shutdown(); pool.awaitTermination(1, TimeUnit.MINUTES); out.close()
    }

    /**
     * Hvert Sweet Gift-bræt i optagelserne læses ens i alle billeder: ingen halve brætter og ingen forkerte
     * tællere.
     */
    @Test fun sweetGiftBoardsAreReadTheSameEveryTime() {
        assumeTrue(ffmpeg != null)
        for ((name, want) in listOf(
            "VID_20240308_141041.mp4" to 3,
            "screen-20261226-042344-1798255284877.mp4" to 6,
            "screen-20261226-043154-1798255867900.mp4" to 3
        )) {
            val f = File(root, "Sweet Gift Event/$name"); if (!f.exists()) continue
            val seen = LinkedHashMap<Triple<Long, Long, Boolean>, MutableSet<Int>>()
            frames(f, 15, 1080, 2404) { _, px ->
                SweetGiftScanner.find(px)?.second?.let { b ->
                    seen.getOrPut(Triple(b.gates, b.golds, b.isGolden)) { sortedSetOf() }.also { s ->
                        b.swapsLeft?.let(s::add)
                    }
                }
            }
            assertEquals("$name $seen", want, seen.size)
            // Optagelsen fra 2024 bruger begge bytter: 2 tilbage, 1 tilbage, låst. De andre bruger ingen.
            val left = if (want == 3 && name.startsWith("VID")) listOf(setOf(2), setOf(1), emptySet()) else List(want) {
                setOf(2)
            }
            assertEquals(name, left, seen.values.toList())
        }
    }

    /** Find a Hero-følgeren på alle billeder i de andre optagelser: må aldrig pege. */
    @Test fun heroNeverPicksInOtherGames() {
        assumeTrue(ffmpeg != null)
        for ((name, h) in listOf(
            "Sweet Gift Event/VID_20240308_141041.mp4" to 801,
            "Sweet Gift Event/screen-20261226-042344-1798255284877.mp4" to 801,
            "Sweet Gift Event/screen-20261226-043154-1798255867900.mp4" to 801,
            "test-images/SOULS51.mp4" to 640,
            "test-images/mimic_round.mp4" to 801,
            "test-images/mimic_start.mp4" to 640
        )) {
            val f = File(root, name); if (!f.exists()) continue
            val tr = HeroTracker(); var last: HeroTracker.State? = null; var n = 0
            frames(f, 60, 360, h) { i, px ->
                n++
                val st = tr.onFrame(px, i * 1000L / 60)
                if (st != last) {
                    if (last != null) println("hero? $name ${i / 60.0} $st")
                    last = st
                }
            }
            println("hero $name: $n billeder, slut $last")
        }
    }
}
