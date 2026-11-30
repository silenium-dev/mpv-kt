package dev.silenium.libs.mpv.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import dev.silenium.mpv.Mpv
import org.slf4j.LoggerFactory

class VideoPlayer internal constructor(val mpv: Mpv, val onDispose: (Mpv) -> Unit) : AutoCloseable {
    override fun close() {
        log.debug("disposing mpv")
        try {
            onDispose(mpv)
        } finally {
            mpv.close()
            log.debug("disposed mpv")
        }
    }

    companion object {
        private val log = LoggerFactory.getLogger(VideoPlayer::class.java)
    }
}

@Composable
fun rememberVideoPlayer(
    preInit: Mpv.() -> Unit = {},
    onDispose: (Mpv) -> Unit = {},
): Result<VideoPlayer> {
    val player = remember {
        runCatching {
            Mpv().apply {
                preInit()
                initialize().getOrThrow()
            }
        }.map { VideoPlayer(it, onDispose) }
    }
    DisposableEffect(Unit) {
        onDispose {
            player.onSuccess(VideoPlayer::close)
        }
    }
    return player
}

@Composable
fun rememberMpv(initializer: Mpv.() -> Unit, errorHandler: (Throwable) -> Unit) {

    DisposableEffect(Unit) {
        onDispose {
            mpv.close()
        }
    }
}
