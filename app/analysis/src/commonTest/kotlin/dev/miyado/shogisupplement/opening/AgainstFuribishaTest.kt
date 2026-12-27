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
        val result = black("7g7f 4c4d 2g2f 8b4b 2f2e 3c3d 2e2d 2c2d 2h2d 1c1d 5i6h 5a6b 6h7h 6b7b 8h7g")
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
}
