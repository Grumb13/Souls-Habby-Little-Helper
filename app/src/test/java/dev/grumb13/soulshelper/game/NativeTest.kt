package dev.grumb13.soulshelper.game

import dev.grumb13.soulshelper.Slow
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.nio.ByteBuffer
import java.util.Random
import javax.imageio.ImageIO
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.experimental.categories.Category

/** Rust og Kotlin skal give præcis de samme svar, ikke kun næsten. */
class NativeTest {
    private val before = Native.on
    @Before fun library() {
        // Spring kun over, når -PnoRust udtrykkeligt er valgt. Ellers er manglende Rust en fejl.
        assumeTrue("Kotlin-only (-PnoRust)", System.getProperty("souls.noRust") != "true")
        assertTrue("Rust-biblioteket er ikke bygget; kør uden -PnoRust", Native.loaded)
    }
    @After fun restore() { Native.on = before }

    private fun <T> both(name: String, work: () -> T): T {
        Native.on = false; val kotlin = work()
        Native.on = true; val rust = work()
        assertEquals(name, kotlin, rust)
        return rust
    }

    private fun noise(w: Int, h: Int, r: Random, block: Int): Pixels {
        val cols = w / block + 1
        val c = IntArray(cols * (h / block + 1)) { r.nextInt() or (0xff shl 24) }
        return Pixels(w, h, IntArray(w * h) { c[it / w / block * cols + it % w / block] })
    }

    private fun sums(px: Pixels, target: Float) = SmallImage(px, target).let { s ->
        val r = Random(5)
        List(400) {
            val x = r.nextFloat() * s.w * 1.2f - 5
            val y = r.nextFloat() * s.h * 1.2f - 5
            s.mean(it % 3, x, y, x + r.nextFloat() * 60, y + r.nextFloat() * 60)
        }
    }

    private fun compare(name: String, px: Pixels) {
        both("$name 270") { sums(px, 270f) }
        both("$name 540") { sums(px, 540f) }
        both("$name lucky") { Calibrator.find(px) }
        both("$name lucky read") { Calibrator.find(px)?.let { Detector.read(px, it) } }
        both("$name pets") { PetScanner.bestFit(px) to PetScanner.find(px)?.first?.grid }
        both("$name bingo") { BingoScanner.bestFit(px) to BingoScanner.find(px)?.let { it.first.grid to it.second } }
        both("$name mimic") { MimicScanner.bestFit(px) to MimicScanner.find(px)?.let { it.first.grid to it.second } }
        both("$name sweet") {
            SweetGiftScanner.bestFit(px) to SweetGiftScanner.find(px)?.let { it.first.grid to it.second }
        }
        both("$name hero") { HeroScanner.find(px)?.let { it.table to it.hero } }
    }

    @Test fun sameOnRandomPictures() {
        val r = Random(1)
        for ((w, h) in listOf(
            1080 to 2400,
            1440 to 3120,
            541 to 1203,
            2076 to 2152,
            800 to 600
        )) for (block in listOf(1, 23))
            compare("$w x $h / $block", noise(w, h, r, block))
        compare("bitte", noise(3, 2, r, 1))
    }

    /** Alle gitre hver for sig, ikke kun vinderen. */
    @Test fun everyGridFitsTheSame() {
        val r = Random(2); val s = SmallImage(noise(1080, 2400, r, 9), 540f)
        // PetScanners fit ligger uden for objektet, og en internal funktion får modulets navn bag på sit eget.
        val pet = Class.forName("dev.grumb13.soulshelper.game.PetScannerKt")
        val objects = listOf(BingoScanner, MimicScanner, SweetGiftMeasure)
        val homes = listOf(pet to null) + objects.map { it.javaClass to it }
        val fits = homes.map { (home, o) ->
            val m = home.declaredMethods.first { it.name.substringBefore('$') == "fit" && it.parameterCount == 2 }
            m.isAccessible = true
            val make = m.parameterTypes[1].constructors.first { it.parameterCount == 3 }
            fun(x: Float, y: Float, k: Float) = m.invoke(o, s, make.newInstance(x, y, k)) as Float
        }
        for ((kind, fit) in fits.withIndex()) repeat(2000) {
            val x = r.nextFloat() * s.w; val y = r.nextFloat() * s.h; val k = 0.3f + r.nextFloat()
            val g = Grids().apply { add(x, y, k) }; val f = fit(x, y, k)
            assertEquals("$kind $x $y $k", -1, s.best(kind, g, f))
            assertEquals("$kind $x $y $k", 0, s.best(kind, g, Math.nextDown(f)))
        }
    }

    @Test fun sameOnRealBoards() = real(listOf(720, 1080, 1440)) {
        it.name in setOf(
            "board.png",
            "bingo_autumn_a.jpg",
            "mimic_t5.0.png",
            "sweetgift_0of2.png",
            "2026-12-25-pet-memory-main.png"
        )
    }

    @Category(Slow::class) @Test fun sameOnEveryPicture() = real(listOf(0, 1080)) { true }

    private fun real(widths: List<Int>, want: (File) -> Boolean) {
        val files = listOf("../../database/sources", "../../test-images").flatMap {
            File(it).listFiles()?.toList().orEmpty()
        }.filter {
            it.extension in setOf("png", "jpg") && want(it)
        }
        assumeTrue("skærmbilleder mangler", files.isNotEmpty())
        for (f in files) {
            val img = ImageIO.read(f) ?: continue
            for (w0 in widths) {
                val w = if (w0 == 0) img.width else w0; val h = img.height * w / img.width
                val o = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
                o.createGraphics().apply {
                    setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
                    drawImage(img, 0, 0, w, h, null)
                    dispose()
                }
                compare("${f.name} $w", Pixels(w, h, o.getRGB(0, 0, w, h, null, 0, w)))
            }
        }
        println("native: ${files.size} billeder")
    }

    /** Et genbrugt billede må ikke huske noget fra det forrige. */
    @Test fun reusedRoomGivesTheSame() {
        val r = Random(4); val room = PictureRoom()
        for (rust in listOf(
            false,
            true
        )) for ((w, h) in listOf(1080 to 2400, 1080 to 2400, 2400 to 1080, 540 to 1200)) {
            Native.on = rust
            val a = noise(w, h, r, 13); val arr = room.argb(w * h); a.argb.copyInto(arr)
            val b = Pixels(w, h, arr, room)
            assertEquals(PetScanner.bestFit(a), PetScanner.bestFit(b))
            assertEquals(BingoScanner.bestFit(a), BingoScanner.bestFit(b))
            assertEquals(MimicScanner.bestFit(a), MimicScanner.bestFit(b))
        }
    }

    @Test fun sameMimicFaces() {
        val r = Random(6); val s = SmallImage(noise(1080, 2400, r, 3), 540f)
        val m = MimicScanner.javaClass.declaredMethods.first { it.name == "mimic" }.apply { isAccessible = true }
        repeat(300) {
            val g = MimicGrid(r.nextFloat() * s.w, r.nextFloat() * s.h, 0.5f + r.nextFloat())
            both("$g") { m.invoke(MimicScanner, s, g) }
        }
        // Støj giver sjældent en vinder: tæl også selv.
        val out = IntArray(98)
        val g = MimicGrid(s.w / 2f, s.h / 2f, 1f)
        assertTrue(s.mimicFaces(g, out))
        assertTrue(out.any { it > 0 })
    }

    private fun luckyFile(target: Int) = File("src/main/assets/${LuckyTable.asset(target)}").readBytes()

    /** Alle slags farver og former, også uden for billedet. */
    @Test fun sameLuckyReadings() {
        val r = Random(10); val seen = HashSet<String>()
        // Spillets egne farver: uvendt, grøn visning, vores markering, hvid, blok, blok i Hold, mørk, ikon.
        val colours = intArrayOf(0x7a5b41, 0x42aa92, 0x707289, 0xf0f0f0, 0x3fe0c5, 0x56948f, 0x202020, 0xd05030)
        repeat(1500) { n ->
            val g = BoardGrid(80f + r.nextFloat() * 60, 300f + r.nextFloat() * 60, 40f + r.nextFloat() * 20)
            val w = if (n % 9 == 0) 200 else 420; val h = if (n % 11 == 0) 560 else 760
            val a = IntArray(w * h) { 0x484038 }
            fun fill(cx: Float, cy: Float, half: Float, c: Int, noise: Int) {
                for (y in (cy - half).toInt() until (cy +
                    half).toInt()) for (x in (cx - half).toInt() until (cx + half).toInt())
                    if (x in 0 until w && y in 0 until h)
                        a[y * w + x] = if (r.nextInt(100) < noise) colours[r.nextInt(8)] else c
            }
            val noise = r.nextInt(75)
            for (i in 0 until 25) fill(g.cx(i % 5), g.cy(i / 5), g.pitch / 2, colours[r.nextInt(8)], noise)
            for ((x, y, k) in listOf(Triple(270f, 930f, 28f), Triple(137.5f, 928f, 18f))) {
                val s = Shape.entries[r.nextInt(5)]
                val rows = s.pattern.maxOf { it.first } + 1
                val cols = s.pattern.maxOf { it.second } + 1
                val c = if (r.nextInt(6) == 0) colours[r.nextInt(8)] else colours[4 + r.nextInt(2)]
                for ((rr, cc) in s.pattern) fill(
                    g.refX(x + (cc - (cols - 1) / 2f) * k),
                    g.refY(y + (rr - (rows - 1) / 2f) * k),
                    k / 2 * g.scale,
                    c,
                    noise / 3
                )
            }
            val got = both("$n") { Detector.read(Pixels(w, h, a), g) }
            seen += "current ${got.current}"
            seen += "hold ${got.hold} ${got.holdUnknown}"
            if (got.preview != 0) seen += "preview"
        }
        assertTrue("$seen", seen.containsAll(Shape.entries.flatMap {
            listOf("current $it", "hold $it false")
        } + listOf("preview", "current null", "hold null true", "hold null false")))
    }

    @Test fun sameLuckyTablesAndAdvice() {
        for (target in listOf(20, 25)) {
            val file = luckyFile(target); val r = Random(target.toLong())
            spent.fill(0); slowest.fill(0)
            val tables = listOf(false, true).map { on -> Native.on = on; LuckyTable.read(file.inputStream()) }
            assertEquals(tables[0].fingerprint(), tables[1].fingerprint())
            val n = 300
            repeat(n) { i ->
                var m = 0; val many = i % 20
                while (Board.count(
                    m
                ) < many) m = Board.place(m, Shape.entries[r.nextInt(5)], r.nextInt(5), r.nextInt(5))
                if (i % 10 == 9) m = m xor (1 shl r.nextInt(25))   // et fejlaflæst felt
                val current = Shape.entries[r.nextInt(5)]; val hold = Shape.entries.getOrNull(r.nextInt(6))
                tables.forEach { it.forget() }
                solved("$target $m $current $hold") {
                    Solver.suggest(
                        m,
                        current,
                        hold,
                        target,
                        tables[if (Native.on) 1 else 0],
                        hold == null && i % 3 == 0
                    )
                }
                if (Board.count(m) >= 10) repeat(40) {
                    val after = m or r.nextInt(1 shl 25); val h = Shape.entries[r.nextInt(5)]
                    assertEquals("$target $m $after", tables[0].w(after, h), tables[1].w(after, h))
                }
            }
            report("Lucky Puzzle $target", n)
        }
        Native.on = true
        assertTrue(runCatching {
            LuckyTable.read(
                java.util.zip.DeflaterInputStream(
                    java.util.zip.InflaterInputStream(luckyFile(25).inputStream()).readBytes().copyOf(
                        4_000_000
                    ).inputStream()
                )
            )
        }.isFailure)
    }

    private var slowest = LongArray(2)
    private fun <T> solved(name: String, work: () -> T) {
        val got = listOf(false, true).map { on ->
            Native.on = on
            val t = System.nanoTime()
            work().also {
                val d = System.nanoTime() - t
                val i = if (on) 1 else 0
                spent[i] += d
                if (d > slowest[i]) slowest[i] = d
            }
        }
        assertEquals(name, got[0], got[1])
    }
    private val spent = LongArray(2)
    private fun report(
        name: String,
        n: Int
    ) = println(
        "native: $name, $n stillinger: Kotlin ${spent[0] / 1000 / n} us (værst ${slowest[0] / 1000}), Rust " +
            "${spent[1] / 1000 / n} us (værst ${slowest[1] / 1000})"
    )

    @Test fun sameBingoAdvice() {
        val r = Random(7)
        repeat(60) { n ->
            var m = 0; val k = if (n < 6) 4 else 4 + 2 * r.nextInt(6)
            while (Integer.bitCount(m) < k) m = m or (1 shl r.nextInt(25))
            for (goal in Bingo.Goal.entries) solved("$m $goal") { Bingo.advise(m, goal) }
        }
        report("Magic Bingo", 120)
        assertEquals(null, Bingo.advise(0b1111) { true })
    }

    @Test fun sameMimicAdvice() {
        val r = Random(8)
        repeat(400) { n ->
            var open = Mimic.ALL
            while (java.lang.Long.bitCount(
                open
            ) > Mimic.CELLS - Mimic.HOLES - n % 6) open = open and Mimic.bit(r.nextInt(49)).inv()
            val at = (0 until 49).filter {
                open and Mimic.bit(it) != 0L && Mimic.EDGE and Mimic.bit(it) == 0L
            }.randomOrNull(kotlin.random.Random(n)) ?: return@repeat
            solved("$open $at") { Mimic.advise(open, at, trust = n % 2 == 0) }
        }
        report("Mimic Capture", 400)
    }

    @Test fun sameSweetPlans() {
        val r = Random(9)
        repeat(300) { n ->
            val golden = n % 4 == 0
            val cells = (0 until 36).shuffled(r); val gates = if (golden) 0 else 2; val golds = 1 + r.nextInt(6)
            fun mask(l: List<Int>) = l.fold(0L) { m, i -> m or (1L shl i) }
            fun axis() = SweetGift.canonicalize(IntArray(6) { r.nextInt(4) })
            val b = SweetGift.Board(
                rowGroups = axis(),
                colGroups = axis(),
                gates = mask(cells.take(gates)),
                golds = mask(cells.drop(gates).take(golds)),
                isGolden = golden,
                bar = SweetGift.BarState.CAN_SWAP
            )
            for (goal in SweetGift.Goal.entries) solved("$b $goal") { SweetGift.solve(b, n % 3, goal, n % 5 != 0) }
            for (fav in cells.drop(gates).take(golds)) solved("$b fav=$fav") {
                SweetGift.solve(b, n % 3, allowCrossAxis = n % 5 != 0, favorite = fav)
            }
        }
        report("Sweet Gift", 600)
    }

    @Test fun framesAreCopiedTheSame() {
        val r = Random(3); val w = 360; val h = 801; val stride = (w + 24) * 4
        val b = ByteBuffer.allocateDirect(stride * (h - 1) + w * 4)
        while (b.hasRemaining()) b.put(r.nextInt().toByte())
        b.rewind()
        val out = listOf(false, true).map { on ->
            Native.on = on
            IntArray(w * h).also { FrameCopy().copy(b, stride, w, h, it) }
        }
        assertArrayEquals(out[0], out[1])
    }

    /** Forkerte størrelser afvises, i stedet for at appen lukker ned. */
    @Test fun wrongSizesAreRefused() {
        val a = IntArray(10)
        assertFalse(Native.shrink(a, 100, 100, 2, a, a, a))
        assertFalse(Native.shrink(a, 2, 5, 0, a, a, a))
        assertFalse(Native.shrink(a, -1, 5, 1, a, a, a))
        assertEquals(-2, Native.best(0, a, a, a, 100, 100, FloatArray(3), 1, 0f))
        assertEquals(-2, Native.best(9, a, a, a, 1, 1, FloatArray(3), 1, 0f))
        assertEquals(-2, Native.best(0, a, a, a, 1, 1, FloatArray(3), 2, 0f))
        assertFalse(Native.gapRuns(a, 100, 100, 2, a, a)); assertEquals(-2, Native.boxes(a, 2, 5, 0, 0, 3, 5, 1, 1, a))
        val f = FloatArray(10)
        assertFalse(Native.luckyRead(a, 100, 100, a, f, a))
        assertFalse(Native.luckyTable(ByteArray(3), 9, a, CharArray(5 * a.size)))
        assertFalse(Native.luckyEndgame(a, 1, a, f, 20, 25, 12, 0f, 0f, 0f, f))
        assertFalse(Native.picture(Any(), 2, 5, a)); assertFalse(Native.mimicFaces(a, a, a, 100, 100, 1f, 1f, 1f, a))
        assertEquals(-2, Native.bingo(a, 25, 12, false, { false }, a))
        assertEquals(-2, Native.mimic(1L, 49, 3, true, { false }, a))
        assertEquals(-2, Native.sweet(a, 0, 0, -1, false, 2, true, a))
        val six = IntArray(12); val five = IntArray(5)
        for (fav in listOf(-2, 0, 36)) assertEquals(-2, Native.sweet(six, 0, 2, fav, true, 2, true, five))
        assertFalse(Native.frame(ByteBuffer.allocateDirect(8), 40, 10, 1, a))
        assertFalse(Native.frame(ByteBuffer.allocate(40), 40, 10, 1, a))
    }

    @Test fun compareScreenAgrees() {
        val rows = Compare.run(1080, 2400, luckyFile(25), 3)
        rows.forEach { println("native: $it") }
        assertTrue(rows.all { it.same })
    }

    /** Compare må kun skifte motor på sin egen tråd og lade den globale indstilling være. */
    @Test fun compareDoesNotChangeGlobalEngine() {
        for (on in listOf(false, true)) {
            Native.on = on
            val rows = Compare.run(1080, 2400, luckyFile(25), 1)
            assertTrue(rows.all { it.same })
            assertEquals("Compare ændrede Native.on", on, Native.on)
        }
    }

    @Test fun engineOverrideIsThreadLocal() {
        val global = Native.on
        val other = java.util.concurrent.atomic.AtomicReference<Boolean>()
        Native.withEngine(!global) {
            assertEquals("overskrivningen virker ikke", !global, Native.on)
            Thread { other.set(Native.on) }.apply { start(); join() }
            assertEquals("overskrivningen forsvandt", !global, Native.on)
        }
        assertEquals("global indstilling blev ændret", global, Native.on)
        assertEquals("overskrivningen lækkede til en anden tråd", global, other.get())
    }
}
