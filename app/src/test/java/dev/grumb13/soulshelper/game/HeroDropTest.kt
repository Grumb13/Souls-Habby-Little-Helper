package dev.grumb13.soulshelper.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/**
 * Rigtige runder af Find a Hero med billeder fjernet på mange måder. Filen har kortenes lysniveauer fra en optagelse
 * (tid i ms siden blandingens start, ét tal pr. plads), så den fylder lidt og kan afspilles tusindvis af gange.
 * Kravet er, at et svar, der kaldes sikkert, aldrig er forkert.
 */
class HeroDropTest {
    private class Round(val hero: Int, val end: Int, val back: FloatArray) {
        val at = ArrayList<Long>(); val levels = ArrayList<FloatArray>()
    }

    private val rounds = ArrayList<Round>().also { all ->
        fun nums(s: String) = s.split(',').map { it.toFloat() }.toFloatArray()
        javaClass.getResourceAsStream("/hero_levels.txt")!!.bufferedReader().forEachLine { l ->
            val p = l.split(' ')
            if (p[0] == "R") all += Round(p[1].toInt(), p[2].toInt(), nums(p[3])) else all.last().run {
                at += p[0].toLong()
                levels += nums(p[1])
            }
        }
    }

    private class Score(val name: String) { var right =
        0; var wrong = 0; var unsure = 0; var guess = 0; var lost = 0; val by = IntArray(6)
        val n get() = right + wrong + unsure + lost
        override fun toString() = ("%-22s n=%d sikker&rigtig=%.1f%% sikker&FORKERT=%d usikker=%.1f%% (gaet rigtigt " +
            "%.0f%%) tabt=%d forkert pr. runde %s")
            .format(
                name,
                n,
                100.0 * right / n,
                wrong,
                100.0 * unsure / n,
                100.0 * guess / maxOf(1, unsure),
                lost,
                by.toList()
            ) }

    private fun play(name: String, times: Int, keep: (Random) -> (Long) -> Boolean): Score {
        val s = Score(name); val rnd = Random(name.hashCode().toLong())
        for ((k, r) in rounds.withIndex()) repeat(times) {
            val sz = r.back.size; val cols = if (sz == 4) 2 else 3
            val t = HeroTracker(); val k0 = 1000L; val f = keep(rnd)
            t.startSynthetic(cols, sz / cols, r.hero, r.back, k0)
            for (i in r.at.indices) if (f(r.at[i])) t.stepLevels(r.levels[i], k0 + r.at[i])
            val st = t.onQuiet(k0 + r.at.last() + 600)
            when {
                st.phase != HeroTracker.Phase.PICK -> s.lost++
                !st.sure -> { s.unsure++; if (st.slot == r.end) s.guess++ }
                st.slot == r.end -> s.right++
                else -> { s.wrong++; s.by[k]++ }
            }
        }
        println("hero-tab $s")
        return s
    }

    @Test fun missingPictures() {
        val n = 3000
        val all = listOf(
            play("alle", 1) { { true } },
            play("hver 2.", 2) { r -> var i = r.nextInt(2); { i++ % 2 == 0 } },
            play("hver 3.", 3) { r -> var i = r.nextInt(3); { i++ % 3 == 0 } },
            play("tab 3%", n) { r -> { r.nextInt(100) >= 3 } },
            play("tab 7%", n) { r -> { r.nextInt(100) >= 7 } },
            play("tab 15%", n) { r -> { r.nextInt(100) >= 15 } },
            play("tab 30%", n) { r -> { r.nextInt(100) >= 30 } },
            play("tab 50%", n) { r -> { r.nextInt(100) >= 50 } },
            play("et hul 100 ms", n) { r -> val a = r.nextInt(3300); { it !in a..a + 100 } },
            play("et hul 200 ms", n) { r -> val a = r.nextInt(3300); { it !in a..a + 200 } },
            play("et hul 400 ms", n) { r -> val a = r.nextInt(3300); { it !in a..a + 400 } },
            play("tre huller 80 ms", n) { r ->
                val a = List(3) { r.nextInt(3300) };
                { t -> a.none { t in it..it + 80 } }
            },
            play("tre huller 130 ms", n) { r ->
                val a = List(3) { r.nextInt(3300) };
                { t -> a.none { t in it..it + 130 } }
            },
            play("hoejst 20 i sek.", n) { r ->
                var last = -r.nextInt(50).toLong();
                { t -> (t - last >= 50).also { if (it) last = t } }
            },
            play("hoejst 15 i sek.", n) { r ->
                var last = -r.nextInt(66).toLong();
                { t -> (t - last >= 66).also { if (it) last = t } }
            },
        )
        assertEquals("alle billeder", 6, all[0].right)
        assertTrue("faa tabte billeder skal stadig give et sikkert svar", all[3].right * 100 >= all[3].n * 90)
        assertEquals("sikre, men forkerte", 0, all.sumOf { it.wrong })
    }
}
