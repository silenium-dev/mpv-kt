package dev.silenium.mpv.core

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.onClosed
import kotlinx.coroutines.channels.onFailure
import org.slf4j.Logger

internal fun <T> Channel<T>.trySendOrLog(element: T, logger: Logger) {
    trySend(element).onClosed {
        logger.debug("Trigger channel already closed", it)
        return
    }.onFailure {
        logger.error("Failed to trigger event", it)
        return
    }
}
