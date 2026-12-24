package dev.miyado.shogisupplement.engine

/**
 * 端末の物理メモリ量に応じたWASMエンジンの並列数と解放方針を決める。
 * 2GB以下の端末ではWebContentプロセスによるメモリ逼迫・GC停止を避けるため抑制する。
 */
object WasmMemoryPolicy {

    const val LOW_MEMORY_THRESHOLD_BYTES: Long = 2L * 1024L * 1024L * 1024L

    fun isLowMemoryDevice(physicalMemoryBytes: Long): Boolean =
        physicalMemoryBytes <= LOW_MEMORY_THRESHOLD_BYTES

    fun batchWorkerCount(physicalMemoryBytes: Long): Int =
        if (isLowMemoryDevice(physicalMemoryBytes)) 1 else 2

    fun shouldReleaseStudyHostOnQuit(physicalMemoryBytes: Long): Boolean =
        isLowMemoryDevice(physicalMemoryBytes)
}
