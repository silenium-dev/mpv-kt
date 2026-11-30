package dev.silenium.mpv

import dev.silenium.mpv.native_bindings.event.Event
import dev.silenium.mpv.native_bindings.node.Node
import dev.silenium.mpv.native_bindings.render.RenderParam
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import java.util.EnumSet

interface MpvApi : AutoCloseable {
    val events: SharedFlow<Event>
    fun initialize(): Result<Initialized>
    fun setProperty(name: String, value: Node): Result<Unit>
    fun getProperty(name: String): Result<Node>

    interface Initialized: MpvApi {
        suspend fun setPropertyAsync(name: String, value: Node): Result<Unit>
        suspend fun getPropertyAsync(name: String): Result<Node>
        fun observeProperty(name: String): Result<Flow<Node>>

        suspend fun commandAsync(vararg args: String): Result<Node> = commandAsync(args.toList())
        suspend fun commandAsync(args: List<String>): Result<Node>

        fun createRender(vararg params: RenderParam.Create<*>, updateCallback: () -> Unit = {}): Result<RenderApi>
    }

    interface RenderApi : AutoCloseable {
        enum class UpdateFlags(val value: ULong) {
            UpdateFrame(1UL shl 0),
        }

        fun update(): EnumSet<UpdateFlags>

        fun render(vararg params: RenderParam.Render<*>): Result<Unit>
        fun reportSwap()
    }
}
