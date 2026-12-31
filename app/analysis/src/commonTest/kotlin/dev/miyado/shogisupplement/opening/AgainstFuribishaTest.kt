package dev.miyado.shogisupplement.opening

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AgainstFuribishaTest {
    private fun black(moves: String) = OpeningClassifier.classify(usi(moves)).black

    private fun sampleOf(slug: String) = OpeningClassifier.classify(
        AGAINST_FURIBISHA_DEFS.first { it.slug == slug }.samples.first { it.matches }.usiMoves,
    )

    @Test
    fun 金無双急戦とエルモ急戦は対振り急戦でも絞り込める() {
        listOf(
            "taifuri-kinmusou-kyusen" to "対振り金無双急戦",
            "elmo-kyusen" to "エルモ急戦",
        ).forEach { (slug, name) ->
            val result = sampleOf(slug).black
            assertEquals(name, result.style)
            assertTrue("対振り急戦" in result.tags, slug)
        }
    }

    @Test
    fun 対振りの戦型は振った側には付かない() {
        AGAINST_FURIBISHA_DEFS.forEach { def ->
            assertFalse(def.name in sampleOf(def.slug).white.tags, def.slug)
        }
    }

    @Test
    fun 駒を取り合ってから組んだ形は持久戦にしない() {
        val result = black("7g7f 4c4d 2g2f 8b4b 2f2e 3c3d 2e2d 2c2d 2h2d 1c1d 5i6h 5a6b 6h7h 6b7b 8h7g 7b8b 4i5h")
        assertFalse("対振り持久戦" in result.tags)
    }

    @Test
    fun 角交換と急戦の形が両方あれば角交換を代表にする() {
        val result = black(
            "7g7f 3c3d 3g3f 8b4b 8h2b+ 3a2b 5i6h 5a6b 6h7h 6b7b 3i3h 7b8b 3h3g 1c1d 3g4f",
        )
        assertTrue("対振り急戦" in result.tags)
        assertEquals("対角交換振り飛車", result.style)
    }

    @Test
    fun 早石田にもなった鬼殺しは早石田を代表にする() {
        val result = black("7g7f 3c3d 8i7g 8c8d 7f7e 8d8e 7g6e 6a6b 2h7h")
        assertEquals("早石田", result.style)
        assertTrue("鬼殺し" in result.tags)
    }

    @Test
    fun 後手が4四角のあと振れば振った戦型を代表にする() {
        val result = OpeningClassifier.classify(usi("2g2f 3c3d 2f2e 2b4d 7g7f 4a3b 3i4h 3d3e 4g4f 3b3c 4h4g 8b2b")).white
        assertEquals("向かい飛車", result.style)
        assertTrue("菜々河流△4四角" in result.tags)
    }

    @Test
    fun 角交換してから横歩を取った将棋は横歩取りにしない() {
        val result = black(
            "7g7f 3c3d 2g2f 8c8d 2f2e 8d8e 6i7h 4a3b 8h2b+ 3a2b 2e2d 2c2d 2h2d 9c9d 2d3d",
        )
        assertFalse("横歩取り" in result.tags)
    }

    @Test
    fun 銀の形は他に代表が無いときだけ選ぶ() {
        assertEquals("棒銀", black("2g2f 1c1d 2f2e 9c9d 3i3h 8c8d 3h2g 7c7d 2g2f 6c6d").style)
    }

    @Test
    fun 後手が同じ形に組んでも成立する() {
        val events = EVENT_STRATEGY_DEFS.filter { it.name == "対角交換振り飛車" || it.name == "鬼殺し" }
            .map { it.name to it.samples } + ("ひねり飛車" to listOf(OpeningSample("", usi(RAISED_ROOK), true)))
        val samples = AGAINST_FURIBISHA_DEFS.map { it.name to it.samples } + events
        samples.forEach { (name, list) ->
            val moves = usi("1g1f") + list.first { it.matches }.usiMoves.map(::rotated)
            assertTrue(name in OpeningClassifier.classify(moves).white.tags, name)
        }
    }

    @Test
    fun 手数の上限を過ぎてから組んだ形は成立しない() {
        fun tags(waits: Int, moves: String, start: String = "") = OpeningClassifier.classify(
            usi(start) + List(waits) { LANCE_WAITS[it % LANCE_WAITS.size] } + usi(moves),
        ).black.tags

        val oni = "7g7f 3c3d 8i7g 8c8d 7f7e 8d8e 7g6e"
        assertTrue("鬼殺し" in tags(2, oni))
        assertFalse("鬼殺し" in tags(4, oni))
        val exchange = "7g7f 3c3d 2g2f 8b4b 8h2b+ 3a2b"
        assertTrue("対角交換振り飛車" in tags(18, exchange))
        assertFalse("対角交換振り飛車" in tags(20, exchange))
        val quick = "5i6h 4c4d 6h7h 3c3d 3i3h 5a6b 3h3g 6b7b 3g4f"
        assertTrue("対振り急戦" in tags(28, quick, start = "3g3f 8b4b"))
        assertFalse("対振り急戦" in tags(30, quick, start = "3g3f 8b4b"))
        val (start, turn) = RAISED_ROOK.removeSuffix(" 2f7f") to "2f7f"
        assertTrue("ひねり飛車" in tags(28, turn, start))
        assertFalse("ひねり飛車" in tags(30, turn, start))
    }

    @Test
    fun 金が5八に無い形は持久戦にしない() {
        assertFalse("対振り持久戦" in black("7g7f 4c4d 5i6h 8b4b 6h7h 3c3d 8h7g 5a6b").tags)
    }

    @Test
    fun 浮いた飛車を回したあと振った将棋は振り飛車だけにする() {
        val result = black("$RAISED_ROOK 9c9d 7f7h")
        assertTrue("三間飛車" in result.tags)
        assertFalse("ひねり飛車" in result.tags)
    }

    @Test
    fun 飛車先の歩が無くなっても打ち直せば位置で見る() {
        val traded = "2g2f 3c3d 2f2e 4c4d 7g7f 8b4b 2e2d 2c2d 2h2d 5a6b 2d2f 6b7b 7f7e 7b8b"
        assertTrue("ひねり飛車" in black("$traded 2f7f").tags)
        assertFalse("ひねり飛車" in black("$traded P*2g 9c9d 2f7f").tags)
    }

    @Test
    fun 打った角を銀で取っても角換わりの取り返しとはみなさない() {
        val result = black("7g7f 3c3d 7i6h 2b8h+ 2g2f B*7g 6h7g 1c1d B*5e")
        assertFalse("角換わり" in result.tags)
    }

    private fun rotated(move: String) = move.map {
        when (it) {
            in '1'..'9' -> '0' + (10 - (it - '0'))
            in 'a'..'i' -> 'a' + ('i' - it)
            else -> it
        }
    }.joinToString("")

    private companion object {
        const val RAISED_ROOK = "2g2f 3c3d 2f2e 4c4d 7g7f 8b4b 2h2f 5a6b 7f7e 6b7b 2f7f"
        val LANCE_WAITS = usi("1i1h 1a1b 1h1i 1b1a")
    }
}
