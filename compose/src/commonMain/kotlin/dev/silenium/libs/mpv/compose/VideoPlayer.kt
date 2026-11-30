package dev.silenium.libs.mpv.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import dev.silenium.mpv.Mpv
import dev.silenium.mpv.MpvApi
import org.slf4j.LoggerFactory

class VideoPlayer private constructor(private val mpv: MpvApi.Initialized, val onDispose: (MpvApi.Initialized) -> Unit) :
    MpvApi.Initialized by mpv {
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

        internal operator fun invoke(setupMpv: MpvApi.() -> Unit, onDispose: (MpvApi.Initialized) -> Unit): Result<VideoPlayer> {
            return Mpv()
                .apply(setupMpv)
                .initialize()
                .map { VideoPlayer(it, onDispose) }
        }
    }
}

@Composable
fun rememberVideoPlayer(
    onDispose: (MpvApi.Initialized) -> Unit = {},
    setupMpv: MpvApi.() -> Unit = {},
): VideoPlayer {
    val player = remember {
        VideoPlayer(setupMpv, onDispose).getOrThrow()
    }
    DisposableEffect(Unit) {
        onDispose {
            player.close()
        }
    }
    return player
}
