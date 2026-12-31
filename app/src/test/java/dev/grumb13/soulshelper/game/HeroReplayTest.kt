package dev.grumb13.soulshelper.game

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.DataInputStream
import java.io.EOFException
import java.io.File

/**
 * Afspiller en rigtig optagelse af Find a Hero. Kører kun, når HERO_VIDEO, HERO_PTS (ét tidspunkt pr.
 * billede) og FFMPEG er sat; optagelsen ligger ikke i repoet.
 */
class HeroReplayTest {
    private val w = 360; private val h = 801

    @Test fun recording() {
        val video = System.getenv("HERO_VIDEO"); assumeTrue(video != null)
        val pts = File(System.getenv("HERO_PTS")).readLines().mapNotNull { it.trim(',', ' ').toDoubleOrNull() }
        // (hver n'te billede, forskydning)
        val runs = listOf(1 to 0, 2 to 0, 2 to 1, 3 to 0, 3 to 1, 3 to 2)
        val tr = runs.map { HeroTracker() }; val last = runs.map { HeroTracker.State(HeroTracker.Phase.SEEK) }.toMutableList()
        val picks = runs.map { ArrayList<String>() }
        val p = ProcessBuilder(System.getenv("FFMPEG"), "-v", "fatal", "-i", video, "-fps_mode", "passthrough", "-vf", "scale=$w:$h", "-pix_fmt", "bgra", "-f", "rawvideo", "-").redirectError(ProcessBuilder.Redirect.INHERIT).start()
        val inp = DataInputStream(p.inputStream.buffered(1 shl 20)); val buf = ByteArray(w * h * 4); val arr = IntArray(w * h)
        val ints = java.nio.ByteBuffer.wrap(buf).order(java.nio.ByteOrder.LITTLE_ENDIAN).asIntBuffer()
        var i = 0; var nanos = 0L; var worst = 0L
        while (true) {
            try { inp.readFully(buf) } catch (e: EOFException) { break }
            ints.rewind(); ints.get(arr)
            val px = Pixels(w, h, arr); val now = (pts[i] * 1000).toLong()
            for (k in runs.indices) if (i % runs[k].first == runs[k].second) {
                val t0 = System.nanoTime(); val st = tr[k].onFrame(px, now); val dt = System.nanoTime() - t0
                if (k == 0) { nanos += dt; if (i > 100) worst = maxOf(worst, dt) }
                if (st.phase != last[k].phase) {
                    if (k == 0) println("hero %.2f %s gap=%d n=%d".format(now / 1000.0, st, tr[k].maxGap, tr[k].frames))
                    if (st.phase == HeroTracker.Phase.PICK) picks[k] += "${st.slot}${if (st.sure) "" else "?"}(${st.swaps})"
                }
                last[k] = st
            }
            i++
        }
        println("hero billeder=$i snit=${nanos / i / 1000} us vaerst=${worst / 1000} us")
        runs.indices.forEach { println("hero hver ${runs[it].first}+${runs[it].second}: ${picks[it]}") }
        val six = listOf("1(9)", "2(12)", "5(15)", "0(9)", "2(12)", "4(15)")
        // Den lange optagelse (30/12): 23 svar er set efter på det vendte kort; i fire runder (nr. 7, 17, 27 og 18's åbning) går spilleren før tid.
        val long = listOf("1(9)", "2(12)", "5(15)", "0(9)", "2(12)", "4(15)", "1(9)", "1(9)", "0(9)", "0(12)", "2(15)", "1(9)", "0(12)", "0(15)", "2(9)", "2(12)", "3(15)", "1(15)", "1(9)", "3(12)", "5(15)", "0(9)", "0(12)", "1(15)", "1(9)", "1(12)", "4(15)")
        val want = if ("20261230" in video!!) long else six
        assertEquals(want, picks[0])
    }
}
