package dev.silenium.mpv

import dev.silenium.mpv.MpvApi.RenderApi.UpdateFlags
import dev.silenium.mpv.core.Core
import dev.silenium.mpv.core.EventCallback
import dev.silenium.mpv.core.RenderCore
import dev.silenium.mpv.native_bindings.Error
import dev.silenium.mpv.native_bindings.LibMpvBindings
import dev.silenium.mpv.native_bindings.event.CommandReply
import dev.silenium.mpv.native_bindings.event.Event
import dev.silenium.mpv.native_bindings.event.Event.Id
import dev.silenium.mpv.native_bindings.event.EventProperty
import dev.silenium.mpv.native_bindings.event.LogMessage
import dev.silenium.mpv.native_bindings.event.LogMessage.Level
import dev.silenium.mpv.native_bindings.mpv
import dev.silenium.mpv.native_bindings.mpvFailure
import dev.silenium.mpv.native_bindings.node.Node
import dev.silenium.mpv.native_bindings.render.RenderParam
import kotlinx.atomicfu.atomic
import kotlinx.atomicfu.locks.ReentrantLock
import kotlinx.atomicfu.locks.withLock
import kotlinx.atomicfu.updateAndGet
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.slf4j.LoggerFactory
import java.util.*

class Mpv : MpvApi.Initialized, EventCallback {
    internal val core: Core = Core(this)
    private val requestIdCounter = atomic(0UL)
    private val _events = MutableSharedFlow<Event>(extraBufferCapacity = 4)
    private var render: Render? = null
    private val renderMutex = ReentrantLock()
    override val events = _events.asSharedFlow()

    private val logReceiver = CoroutineScope(Dispatchers.Default).launch {
        val ret = Core.mpv.mpv_request_log_messages(core.handle, Level.DEBUG)
        check(ret == Error.SUCCESS)
        events
            .filter { it.eventId == Id.LOG_MESSAGE }
            .map { it.data as LogMessage }
            .collect {
                mpvLog(it.prefix.replace("/", "."))
                    .atLevel(it.level.asSlf4j)
                    .log(it.text.trim())
            }
    }

    override fun initialize() =
        Result.mpv(Core.mpv.mpv_initialize(core.handle)).map { this }

    override fun setProperty(name: String, value: Node) =
        Result.mpv(Core.mpv.mpv_set_property(core.handle, name, value))

    override fun getProperty(name: String) =
        Core.mpv.mpv_get_property(core.handle, name)

    override suspend fun setPropertyAsync(name: String, value: Node): Result<Unit> =
        asyncRequest(Id.SET_PROPERTY_REPLY) {
            mpv_set_property_async(core.handle, it, name, value)
        }

    override suspend fun getPropertyAsync(name: String): Result<Node> =
        asyncRequest<EventProperty>(Id.GET_PROPERTY_REPLY) {
            mpv_get_property_async(core.handle, it, name)
        }.map(EventProperty::data)

    override fun observeProperty(name: String): Result<Flow<Node>> {
        val requestId = nextRequestId()
        val result = Core.mpv.mpv_observe_property(core.handle, requestId, name)
        return Result.mpv(result) {
            channelFlow {
                events
                    .filter { it.eventId == Id.PROPERTY_CHANGE && it.replyUserdata == requestId }
                    .collect { send((it.data as EventProperty).data) }
            }.onCompletion {
                val result = Core.mpv.mpv_unobserve_property(core.handle, requestId)
                if (result != Error.SUCCESS) {
                    log.error("Failed to unobserve property: {}", result)
                }
            }
        }
    }

    override suspend fun commandAsync(vararg args: String) = commandAsync(args.toList())
    override suspend fun commandAsync(args: List<String>) = asyncRequest<CommandReply>(Id.COMMAND_REPLY) {
        mpv_command_async(core.handle, it, args)
    }.map(CommandReply::node)

    @JvmName("asyncRequest")
    private suspend inline fun <reified ED> asyncRequest(
        eventId: Id,
        crossinline request: LibMpvBindings.(requestId: ULong) -> Error,
    ): Result<ED> = coroutineScope {
        val requestId = nextRequestId()
        val subscribed = CompletableDeferred<Unit>()
        val reply = async {
            events
                .onStart { subscribed.complete(Unit) }
                .first { it.eventId == eventId && it.replyUserdata == requestId }
        }

        subscribed.await()
        val ret = Core.mpv.request(requestId)
        if (ret != Error.SUCCESS) {
            reply.cancelAndJoin()
            Result.mpvFailure(ret)
        } else {
            val reply = reply.await()
            Result.mpv(reply.error) {
                reply.data as ED
            }
        }
    }

    @JvmName("asyncRequestUnit")
    private suspend fun asyncRequest(
        eventId: Id,
        request: LibMpvBindings.(requestId: ULong) -> Error,
    ): Result<Unit> = asyncRequest<Any?>(eventId, request).map {}

    private fun nextRequestId(): ULong = requestIdCounter.updateAndGet { it + 1u }

    override suspend fun onEvent(event: Event) = _events.emit(event)

    override fun close() {
        renderMutex.withLock {
            check(render == null) {
                "cannot close core when a renderer is still active"
            }
        }
        logReceiver.cancel()
        core.close()
    }

    override fun createRender(
        vararg params: RenderParam.Create<*>,
        updateCallback: () -> Unit,
    ): Result<Render> = renderMutex.withLock {
        if (render != null) {
            Result.failure(IllegalStateException("only one render context per mpv core permitted"))
        } else {
            RenderCore(core.handle, params.toList(), updateCallback).map {
                Render(
                    renderCore = it,
                    afterClose = { renderMutex.withLock { render = null } },
                )
            }.onSuccess {
                render = it
            }
        }
    }

    class Render internal constructor(private val renderCore: RenderCore, private val afterClose: () -> Unit) : MpvApi.RenderApi {
        override fun close() {
            try {
                renderCore.close()
            } finally {
                afterClose()
            }
        }

        override fun update(): EnumSet<UpdateFlags> {
            val raw = Core.mpv.mpv_render_context_update(renderCore.context)
            val result = EnumSet.noneOf(UpdateFlags::class.java)
            for (flag in UpdateFlags.entries) {
                if (raw and flag.value != 0UL) result.add(flag)
            }
            return result
        }

        override fun render(vararg params: RenderParam.Render<*>) =
            Core.mpv.mpv_render_context_render(renderCore.context, params.toList())

        override fun reportSwap() = Core.mpv.mpv_render_context_report_swap(renderCore.context)
    }

    companion object {
        private fun mpvLog(prefix: String) = LoggerFactory.getLogger("mpv.$prefix")
        private val log = LoggerFactory.getLogger(Mpv::class.java)
    }
}
