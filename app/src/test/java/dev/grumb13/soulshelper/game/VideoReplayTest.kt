package dev.grumb13.soulshelper.game

import dev.grumb13.soulshelper.Slow
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.experimental.categories.Category

/**
 * Hele værktøjet på rigtige optagelser: billederne aflæses én gang, og så afspilles appens egen rytme oven på dem
 * tusindvis
 * af gange med forskudt start og tilfældige tryk. Intet af det, spilleren får vist, må bygge på et forkert bræt.
 * Kører kun, når FFMPEG er sat; optagelserne ligger ikke i repoet.
 */
@Category(Slow::class)
class VideoReplayTest {
    private val ffmpeg: String? = System.getenv("FFMPEG")

    /** Aflæser alle billeder ([FPS] i sekundet) med [read]. */
    private fun <T> readings(name: String, h: Int, crop: String = "", read: (Pixels) -> T?): List<T?> {
        assumeTrue(ffmpeg != null)
        val f = File("../..", name); assumeTrue("mangler $name", f.exists())
        val p = ProcessBuilder(
            ffmpeg,
            "-v",
            "fatal",
            "-i",
            f.path,
            "-vf",
            "fps=$FPS,${crop}scale=1080:$h:flags=bicubic",
            "-pix_fmt",
            "bgra",
            "-f",
            "rawvideo",
            "-"
        )
            .redirectError(ProcessBuilder.Redirect.INHERIT).start()
        val inp = DataInputStream(p.inputStream.buffered(1 shl 20)); val buf = ByteArray(1080 * h * 4)
        val out = ConcurrentHashMap<Int, T & Any>(); val pool = Executors.newFixedThreadPool(5); val room = Semaphore(8)
        var n = 0; var crash: Throwable? = null
        while (true) {
            try { inp.readFully(buf) } catch (_: EOFException) { break }
            val a = IntArray(1080 * h)
            java.nio.ByteBuffer.wrap(buf).order(java.nio.ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(a)
            val i = n++
            room.acquire()
            pool.execute {
                try {
                    read(Pixels(1080, h, a))?.let { out[i] = it }
                } catch (e: Throwable) { crash = e } finally { room.release() }
            }
        }
        pool.shutdown(); pool.awaitTermination(2, TimeUnit.MINUTES); p.waitFor()
        crash?.let { throw it }
        return List(n) { out[it] }
    }

    /**
     * Kører [step] fra tid 0 til slut. [step] får billednummer og tid og svarer med ventetiden; tryk giver et nyt kig
     * efter 150 ms.
     */
    private fun play(frames: Int, rnd: Random, touches: Boolean, onTouch: (Long) -> Unit, step: (Int, Long) -> Long) {
        var t = rnd.nextLong(0, 1500); var last = -1000L
        var touch = if (touches) t + rnd.nextLong(200, 3000) else Long.MAX_VALUE
        while (true) {
            if (touch < t) {
                onTouch(touch)
                t = maxOf(touch + 150, last + 335)
                touch += rnd.nextLong(200, 3000)
                continue
            }
            val i = (t * FPS / 1000).toInt(); if (i >= frames) return
            last = t; t += maxOf(335L, step(i, t)) + rnd.nextLong(0, 40)
        }
    }

    private fun report(name: String, seen: Map<String, Int>) {
        println("REPLAY $name")
        for ((k, v) in seen.toSortedMap()) println("REPLAY   $v  $k")
    }

    private fun bits(m: Long, n: Int, row: Int) = (0 until n).joinToString("") {
        (if (it > 0 && it % row == 0) "/" else "") + (m shr it and 1)
    }

    @Test fun luckyPuzzle() {
        var g: BoardGrid? = null
        val all = readings("test-images/SOULS51.mp4", 1920) { px ->
            val at = synchronized(this) {
                g ?: Calibrator.find(px)?.takeIf { Calibrator.verify(px, it) }?.also { g = it }
            }
            at?.takeIf { Calibrator.verify(px, it) }?.let { Detector.read(px, it) }
        }
        val seen = HashMap<String, Int>()
        repeat(RUNS) { k ->
            val d = ScanDecider(20); val rnd = Random(k)
            play(all.size, rnd, k % 2 == 1, d::onTouch) { i, t ->
                val r = all[i]
                val s = d.onReading(r, r?.takeUnless { it.isPreview }?.let {
                    Solver.suggest(it.mask, it.current, it.hold, 20, null, it.holdUnknown)
                }, t)
                if (s is ScanDecider.Step.Show && s.sug != Suggestion.NoBlock)
                    seen.merge(
                        "${bits(s.res.mask.toLong(), 25, 5)} ${s.res.current} " +
                            "${s.res.hold}${if (s.res.holdUnknown) "?" else ""}",
                        1,
                        Int::plus
                    )
                s.delayMs
            }
        }
        report("lucky", seen)
        // Hele runden, som den blev spillet: bræt, aktuel blok og Hold.
        val a = "11111/11110/01100/00000/00000"
        val b = "11111/11110/01100/11100/01000"
        val c = "11111/11110/01111/11111/01000"
        assertEquals(setOf("11000/10000/00000/00000/00000 T " +
            "null", "11111/10010/00000/00000/00000 O null", "$a O null", "$a T O", "$a O T",
            "$b PLUS O", "$b O PLUS", "$c O PLUS", "$c PLUS O", "11111/11110/01111/11111/01111 H3 " +
                "O", "00000/00000/00000/00000/00000 L null"), seen.keys)
    }

    @Test fun mimicCapture() {
        for ((name, h) in listOf("mimic_round.mp4" to 2402, "mimic_start.mp4" to 1920)) {
            var at: MimicScanner.Found? = null
            val all = readings("test-images/$name", h) { px ->
                val f = synchronized(this) { at ?: MimicScanner.find(px)?.first?.also { at = it } }
                f?.let { MimicScanner.read(px, it) }
            }
            val seen = HashMap<String, Int>()
            repeat(RUNS) { k ->
                val tr = MimicTracker(); var old: MimicTracker.State? = null
                play(all.size, Random(k), k % 2 == 1, {}) { i, _ ->
                    val s = tr.onReading(all[i])
                    assertEquals("$name hop", true, tr.trust)
                    if (s.at >= 0) assertEquals("$name bomber", Mimic.bombsLeft(s.open), s.bombs)
                    if (s != old) {
                        old = s
                        seen.merge(
                            "${"%02d".format(s.bombs)} ${bits(s.open, 49, 7)} at=${s.at} ${s.phase} trust=${tr.trust}",
                            1,
                            Int::plus
                        )
                    }
                    if (tr.settling || s.phase == MimicTracker.Phase.MOVING) 360 else 1500
                }
            }
            report(name, seen)
            val boards = seen.keys.filter { "WAITING" !in it }.map { it.substring(3).substringBefore(" at=") }.toSet()
            assertEquals(name, if ("round" in name) 11 else 1, boards.size)   // én stilling pr. bombe
        }
    }

    private inner class BingoSource {
        var at: BingoScanner.Found? = null

        fun read(px: Pixels): Pair<Int?, Int?>? {
            val f = synchronized(this@VideoReplayTest) {
                at ?: BingoScanner.find(px)?.first?.also { at = it }
            }
            val r = f?.let { BingoScanner.read(px, it) }; val g = BingoScanner.find(px)?.second
            if (r != null && g != null) assertEquals("find og read", b25(g), b25(r))
            return (r ?: g)?.let { r to g }
        }
    }

    private fun bingoBoard(p: Pair<Int?, Int?>?): Int? = p?.let { it.first ?: it.second }

    private fun bingoResetOnEmpty(i: Int, old: Int, size: Int): Boolean =
        i < size - 1 && Integer.bitCount(old) == Bingo.OPENED

    private fun bingoResetOnNewRound(old: Int, m: Int): Boolean =
        Integer.bitCount(old) >= 14 && Integer.bitCount(m) <= 3

    private fun bingoLegalStep(old: Int, m: Int): Boolean =
        old and m.inv() == 0 && Integer.bitCount(m) - Integer.bitCount(old) <= 3

    /** Et felt lukker sig aldrig midt i et spil, og der kommer højst to åbne til mellem to rolige billeder. */
    private fun bingoRealBoards(all: List<Pair<Int?, Int?>?>): LinkedHashSet<Int> {
        var old = 0; val real = LinkedHashSet<Int>()
        for ((i, p) in all.withIndex()) {
            val m = bingoBoard(p) ?: continue
            if (m == 0) {
                if (bingoResetOnEmpty(i, old, all.size)) old = 0
            } else {
                if (bingoResetOnNewRound(old, m)) old = 0
                assertEquals(
                    "${i / FPS.toFloat()} s: ${b25(old)} -> ${b25(m)}",
                    true,
                    bingoLegalStep(old, m)
                )
                old = m; if (Integer.bitCount(m) % 2 == 0) real += m
            }
        }
        return real
    }

    private fun bingoSeen(all: List<Pair<Int?, Int?>?>, real: Set<Int>): HashMap<String, Int> {
        val seen = HashMap<String, Int>()
        repeat(RUNS) { k ->
            val tr = BingoTracker(); var last = -1
            play(all.size, Random(k), k % 2 == 1, {}) { i, _ ->
                val s = tr.onReading(all[i]?.first)
                if (s.phase == BingoTracker.Phase.PLAY && s.open != last) {
                    last = s.open
                    seen.merge(b25(s.open), 1, Int::plus)
                    assertEquals(b25(s.open), true, s.open == 0 || s.open in real)
                }
                if (tr.settling || s.phase == BingoTracker.Phase.TURNING) 360 else 1500
            }
        }
        return seen
    }

    /** Seks spil fra start til slut. Appen vises i højre side af optagelsen. */
    @Test fun bingo() {
        val source = BingoSource()
        val all = readings("screen-20261230-214201-1798663234951.mp4", 2342, "crop=498:1080:1406:0,") { px ->
            source.read(px)
        }
        val real = bingoRealBoards(all)
        println(
            "REPLAY bingo read=${all.count { it?.first != null }} find=${all.count { it?.second != null }} af " +
                "${all.size}, ${real.size} plader"
        )
        val seen = bingoSeen(all, real)
        report("bingo", seen)
        assertEquals("plader i optagelsen", true, real.size >= 44)
        assertEquals("read ser næsten alt, hvad find ser", true, all.count {
            it?.first != null
        } >= all.count { it?.second != null } * 9 / 10)
    }

    private fun b25(m: Int) = bits(m.toLong(), 25, 5)

    private fun sweetUpdate(b: SweetGift.Board?, same: Boolean, base: SweetGift.Board?): Boolean = when {
        b == null || !same -> false
        base == null -> true
        else -> b.bar != SweetGift.BarState.EDITING || !b.sameAxes(base)
    }

    private fun sweetSeen(all: List<SweetGift.Board?>): HashMap<String, Int> {
        val seen = HashMap<String, Int>()
        repeat(RUNS) { k ->
            val tr = SweetGiftTracker()
            var last: SweetGift.Board? = null
            var base: SweetGift.Board? = null
            var left = -1
            play(all.size, Random(k), k % 2 == 1, {}) { i, _ ->
                val b = all[i]; val board = b?.copy(swapsLeft = null)
                val same = b != null && board == last; last = board
                if (sweetUpdate(b, same, base)) {
                    val cur = b!!
                    val l = tr.update(cur)
                    if (board != base || l != left) {
                        base = board
                        left = l
                        seen.merge(
                            "${bits(cur.gates, 36, 6)} ${bits(cur.golds, 36, 6)} ${cur.isGolden} ${cur.bar} " +
                                "left=${if (tr.counted) l else "?"}",
                            1,
                            Int::plus
                        )
                    }
                }
                if (same && k % 2 == 0) 1500 else 360   // efter et tryk kigger appen tæt
            }
        }
        return seen
    }

    private fun sweetAsserts(name: String, seen: Map<String, Int>) {
        if (!name.startsWith("VID")) {
            assertEquals(name, if ("042344" in name) 5 else 3, seen.size)
            assertEquals(name, true, seen.keys.all { it.endsWith("CAN_SWAP left=2") })
        } else assertEquals(name, emptyList<String>(), seen.keys.filter { k ->
            val want = when {
                k.startsWith("000000/000000/000010/000000/000010") -> "2"
                k.startsWith("000000/000000/000010/000000/001000") -> "1"
                else -> "0"
            }
            !k.endsWith("left=$want") && !k.endsWith("left=?")
        })
    }

    @Test fun sweetGift() {
        for (name in listOf(
            "VID_20240308_141041.mp4",
            "screen-20261226-042344-1798255284877.mp4",
            "screen-20261226-043154-1798255867900.mp4"
        )) {
            var at: SweetGiftScanner.Found? = null
            val all = readings("Sweet Gift Event/$name", 2404) { px ->
                val f = synchronized(this) { at ?: SweetGiftScanner.find(px)?.first?.also { at = it } }
                f?.let { SweetGiftScanner.read(px, it) }
            }
            val seen = sweetSeen(all)
            report(name, seen)
            // De runder, der ikke bruger bytter, har altid 2 tilbage. Med bytter: aldrig et forkert tal.
            sweetAsserts(name, seen)
        }
    }

    /** Fem hele runder. Tid for nedtællingen og rundens slutning; parrene læses af optagelsen selv. */
    @Test fun petMemory() {
        val name = "screen-20261231-150529-1798725746144.mp4"
        // Appen bruger det sted, den finder først, og det afhænger af, hvornår spilleren starter. Prøv derfor
        // yderpunkterne.
        val seen = readings(name, 2404) { px -> PetScanner.find(px)?.first }; val spots = seen.filterNotNull()
        val seats = listOf(spots.first(), spots.minBy {
            it.grid.cx
        }, spots.maxBy { it.grid.cx }, spots.minBy { it.grid.cy }, spots.maxBy { it.grid.cy },
            spots.minBy {
                it.grid.scale
            }, spots.maxBy { it.grid.scale }, spots.minBy { it.fit }, spots.maxBy { it.fit }).distinctBy {
                it.grid
            }
        val all = readings(name, 2404) { px ->
            // Som appen: læs på det kendte sted, og find kortene igen, når de ikke er der.
            val found by lazy(LazyThreadSafetyMode.NONE) { PetScanner.find(px)?.second?.cards }
            seats.map { PetScanner.read(px, it)?.cards ?: found }
        }
        val best = seats.indices.maxBy { seats[it].fit }.let { k -> all.map { it?.get(k) } }
        val failed = seats.indices.mapNotNull { k ->
            println("REPLAY pets sted ${k + 1}: ${seats[k].grid} fit=${seats[k].fit}")
            try {
                petRounds(all.map { it?.get(k) }, best, seen.map { it?.clear == true })
                null
            } catch (e: AssertionError) { "sted ${k + 1}: ${e.message}" }
        }
        assertEquals(emptyList<String>(), failed)
    }

    private fun petFrame(t: Float) = (t * FPS).toInt()

    private inner class Eye(
        private val all: List<List<CardLook>?>,
        private val first: List<List<CardLook>?>,
        private val sharp: List<Boolean>
    ) {
        private var ok = false
        fun see(n: Int): List<CardLook>? {
            ok = ok || sharp[n]
            return if (ok) all[n] else first[n]
        }
    }

    private class ResumeCase(val a: Int, val b: Int, val k: Int, val off: Int)
    private class ProbeResult(val completed: Boolean, val hit: Boolean, val bad: Boolean)

    private inner class PetReplay(
        private val all: List<List<CardLook>?>,
        private val first: List<List<CardLook>?>,
        private val sharp: List<Boolean>
    ) {
        val look = listOf(3f to 7f, 38.6f to 42f, 73f to 76.4f, 105.2f to 108.5f, 147.3f to 150.6f)
        val end = listOf(28f, 64f, 96f, 132f, 176f)
        val truth = look.map { (a, b) ->
            (petFrame(a)..petFrame(b)).mapNotNull { n -> all[n]?.let { PetMemory.allPairs(it)?.toList() } }.groupingBy {
                it
            }.eachCount().maxByOrNull {
                it.value
            }!!.key
        }
        val back = PetMemory.commonBack(all.subList(petFrame(43.2f), petFrame(43.4f)).first { it != null }!!)!!
        var lost = 0; var wrong = 0; var early = 0; val wait = ArrayList<Float>(); var runs = 0; var stale = 0

        private fun wrongPairs(s: PetMemory.State, r: Int) = s.pair.indices.any {
            s.pair[it] >= 0 && s.pair[truth[r][it]] != s.pair[it]
        }

        private inner class Pass(val step: Int) {
            val m = PetMemory()
            val eye = Eye(all, first, sharp)
            val got = HashMap<Pair<Int, Int>, Int>()
            val low = IntArray(5)
            val seen = BooleanArray(5)

            fun sample(n: Int) {
                val s = m.onReading(eye.see(n))
                val r = look.indices.lastOrNull { n >= petFrame(look[it].first) }
                if (r != null) observe(r, n, s)
                checkStale(n, s)
            }

            private fun observe(r: Int, n: Int, s: PetMemory.State) {
                if (n <= petFrame(look[r].second)) {
                    if (s.known == 6 && s.phase == PetMemory.Phase.LOOK) seen[r] = true
                } else if (n < petFrame(end[r]) && seen[r]) {
                    if (s.known < 6 && s.phase != PetMemory.Phase.COVERED) low[r]++
                    if (wrongPairs(s, r)) wrong++
                    for (i in s.done) got.putIfAbsent(r to i, n)
                }
            }

            private fun stalePhase(s: PetMemory.State): Boolean =
                s.phase != PetMemory.Phase.WAITING && s.phase != PetMemory.Phase.COVERED

            private fun checkStale(n: Int, s: PetMemory.State) {
                // Pladen er tom mellem runderne.
                val emptyNow = all[n]?.all { it.flat } == true
                val emptyBefore = all.getOrNull(n - 2 * step)?.all { it.flat } == true
                if (emptyNow && emptyBefore && stalePhase(s)) stale++
            }

            fun finish(off: Int) {
                for (r in look.indices) {
                    if (seen[r]) {
                        runs++
                        if (low[r] > 0) { lost++; println("REPLAY pets glemt runde ${r + 1} step=$step off=$off") }
                        recordWaits(r)
                    }
                }
            }

            private fun clearAt(k: Int, i: Int, j: Int): Boolean =
                (k..k + 2).all { q -> all[q]?.let { c -> !c[i].same(back) && !c[j].same(back) } == true }

            private fun recordWaits(r: Int) {
                for (i in 0 until 12) {
                    if (i < truth[r][i]) {
                        val j = truth[r][i]
                        val up = (petFrame(look[r].second) + 20 until petFrame(end[r]))
                            .firstOrNull { k -> clearAt(k, i, j) }
                        if (up != null) recordWait(r, i, up)
                    }
                }
            }

            private fun recordWait(r: Int, i: Int, up: Int) {
                got[r to i]?.let { if (it < up - 8) early++ else wait += (it - up) / FPS.toFloat() }
            }
        }

        /**
         * Hele optagelsen i ét stræk, i flere hastigheder: hver runde skal huskes, og intet må hænge ved fra den
         * forrige.
         */
        fun analyze() {
            for (step in listOf(10, 11, 13, 16, 22, 33)) for (off in 0 until step) {
                val pass = Pass(step)
                var n = off
                while (n < all.size) {
                    pass.sample(n)
                    n += step
                }
                pass.finish(off)
            }
            wait.sort()
            println(
                "REPLAY pets runder=$runs glemt=$lost forkerte=$wrong for tidligt=$early gamle=$stale ventetid " +
                    "median=${wait[wait.size / 2]} 90%=${wait[wait.size * 9 / 10]} max=${wait.last()}"
            )
        }

        private fun resumeCases(): List<ResumeCase> =
            look.indices.flatMap { a ->
                look.indices.flatMap { b ->
                    listOf(0, 2, 4, 8).flatMap { k ->
                        (0 until 11 step 2).map { off -> ResumeCase(a, b, k, off) }
                    }
                }
            }

        private fun probe(c: ResumeCase): ProbeResult {
            val m = PetMemory(); val eye = Eye(all, first, sharp)
            var n = petFrame(look[c.a].first) + c.off; var s = m.onReading(eye.see(n))
            while (n < petFrame(end[c.a]) && (n < petFrame(look[c.a].second) + 20 || s.done.size < c.k)) {
                s = m.onReading(eye.see(n))
                n += 11
            }
            if (n >= petFrame(end[c.a]) - 150) return ProbeResult(false, false, false)
            m.resumed()
            n = if (c.a == c.b) n + 60 else petFrame(look[c.b].second) + 20
            var hit = false; var bad = false
            while (n < petFrame(end[c.b])) {
                s = m.onReading(eye.see(n)); if (s.known == 6 && !wrongPairs(s, c.b)) hit = true
                if (wrongPairs(s, c.b) && !bad) {
                    bad = true
                    println(
                        "REPLAY pets forkert: billede $n ${s.phase} par=${s.pair} " +
                            "fundet=${s.done} rigtigt=${truth[c.b]}"
                    )
                }
                n += 11
            }
            return ProbeResult(true, hit, bad)
        }

        /** Væk midt i runden, og tilbage i samme runde eller i en anden. */
        fun resumeCheck(): Int {
            var again = 0; var never = 0; var mixedUp = 0; var other = 0
            for (c in resumeCases()) {
                val p = probe(c)
                if (!p.completed) continue
                if (c.a == c.b) {
                    if (p.hit) again++ else {
                        never++
                        println("REPLAY pets ikke husket igen: runde ${c.a + 1} par=${c.k / 2} off=${c.off}")
                    }
                } else other++
                if (p.bad) {
                    mixedUp++
                    println("REPLAY pets blandet: ${c.a + 1} -> ${c.b + 1} par=${c.k / 2} off=${c.off}")
                }
            }
            println("REPLAY pets efter pause: husket igen=$again aldrig=$never, anden runde=$other, forkerte=$mixedUp")
            return mixedUp
        }
    }

    /**
     * [first] er læst på det sted, værktøjet startede med, og [all] på det bedste. Appen skifter, når den ser kortene
     * skarpt ([sharp]).
     */
    private fun petRounds(first: List<List<CardLook>?>, all: List<List<CardLook>?>, sharp: List<Boolean>) {
        val replay = PetReplay(all, first, sharp)
        replay.analyze()
        val mixedUp = replay.resumeCheck()
        assertEquals("glemte runder", 0, replay.lost)
        assertEquals("forkerte par", 0, replay.wrong)
        assertEquals("talt for tidligt", 0, replay.early)
        assertEquals("gammel visning", 0, replay.stale)
        assertEquals("forkerte efter pause", 0, mixedUp)
        assertEquals("ventetid ${replay.wait[replay.wait.size / 2]}", true, replay.wait[replay.wait.size / 2] <= 0.5f)
    }

    private companion object { const val FPS = 30; const val RUNS = 2000 }
}
