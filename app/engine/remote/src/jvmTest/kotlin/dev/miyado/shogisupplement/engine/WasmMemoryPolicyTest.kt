package dev.miyado.shogisupplement.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** [WasmMemoryPolicy] の境界値テスト。 */
class WasmMemoryPolicyTest {

    @Test
    fun `物理メモリ2GB以下は低メモリ端末とみなし1並列かつ画面離脱時に解放する`() {
        val twoGb = 2L * 1024L * 1024L * 1024L
        assertTrue(WasmMemoryPolicy.isLowMemoryDevice(twoGb))
        assertEquals(1, WasmMemoryPolicy.batchWorkerCount(twoGb))
        assertTrue(WasmMemoryPolicy.shouldReleaseStudyHostOnQuit(twoGb))

        val ipad6thReported = 2_000_000_000L
        assertTrue(WasmMemoryPolicy.isLowMemoryDevice(ipad6thReported))
        assertEquals(1, WasmMemoryPolicy.batchWorkerCount(ipad6thReported))
        assertTrue(WasmMemoryPolicy.shouldReleaseStudyHostOnQuit(ipad6thReported))
    }

    @Test
    fun `物理メモリ2GB超は通常端末とみなし2並列かつ常駐を維持する`() {
        val justOverTwoGb = 2L * 1024L * 1024L * 1024L + 1L
        assertFalse(WasmMemoryPolicy.isLowMemoryDevice(justOverTwoGb))
        assertEquals(2, WasmMemoryPolicy.batchWorkerCount(justOverTwoGb))
        assertFalse(WasmMemoryPolicy.shouldReleaseStudyHostOnQuit(justOverTwoGb))

        val fourGb = 4L * 1024L * 1024L * 1024L
        assertFalse(WasmMemoryPolicy.isLowMemoryDevice(fourGb))
        assertEquals(2, WasmMemoryPolicy.batchWorkerCount(fourGb))
        assertFalse(WasmMemoryPolicy.shouldReleaseStudyHostOnQuit(fourGb))
    }
}
