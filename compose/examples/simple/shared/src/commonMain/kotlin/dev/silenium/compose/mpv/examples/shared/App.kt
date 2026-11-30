package dev.silenium.compose.mpv.examples.shared

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.Button
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.silenium.libs.mpv.compose.VideoSurface
import dev.silenium.libs.mpv.compose.rememberVideoPlayer
import dev.silenium.mpv.native_bindings.node.Node
import dev.silenium.mpv.native_bindings.render.RenderParam
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

@Composable
fun App(testVideo: File) =
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val mpv = rememberVideoPlayer(
            setupMpv = {
                setProperty("hwdec", Node.String("auto")).getOrThrow()
                setProperty("vo", Node.String("libmpv")).getOrThrow()
            },
        )
        val timestamp by remember {
            mpv.observeProperty("time-pos/full").getOrThrow()
                .map { (it as Node.Double).double.seconds }
        }.collectAsState(Duration.ZERO)
        val coroutineScope = rememberCoroutineScope()
        VideoSurface(
            mpv,
            Modifier.fillMaxSize(),
            additionalRenderParams = listOf(
                RenderParam.BlockForTargetTime(false),
            ),
            onInit = {
                coroutineScope.launch {
                    mpv.commandAsync("loadfile", testVideo.absolutePath).getOrThrow()
                    mpv.setPropertyAsync("loop-file", Node.String("inf")).getOrThrow()
                }
            },
        )
        Surface(
            color = Color.White.copy(alpha = 0.8f),
            shape = MaterialTheme.shapes.small,
        ) {
            Column {
                Text(
                    text = "Composable over Video Surface",
                    fontSize = 24.sp,
                    modifier = Modifier.padding(8.dp),
                )
                Text(
                    text = "Timestamp: %.3fs".format(timestamp.inWholeMilliseconds / 1000.0),
                    fontSize = 24.sp,
                    modifier = Modifier.padding(8.dp),
                )
                Button(
                    onClick = {
                        coroutineScope.launch {
                            mpv.commandAsync("cycle", "pause").getOrThrow()
                        }
                    },
                ) {
                    Text("Toggle Play/Pause")
                }
            }
        }
    }
