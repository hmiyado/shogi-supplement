package dev.miyado.shogisupplement.ui

import dev.miyado.shogisupplement.util.LogSink

/**
 * Swift 側から `:analysis` モジュール全体を export せずに [LogSink.handler] を登録するための薄い入口。
 */
fun registerIosLogSinkHandler(handler: (String) -> Unit) {
    LogSink.handler = handler
}
