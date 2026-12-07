package com.gamecaption.tv

import android.os.Handler
import android.os.SystemClock
import android.util.Log
import com.gamecaption.shared.CaptionMessage
import com.gamecaption.shared.Clear
import com.gamecaption.shared.DEFAULT_PORT
import com.gamecaption.shared.FontSize
import com.gamecaption.shared.Hello
import com.gamecaption.shared.CaptionStyle
import com.gamecaption.shared.StyleMessage
import com.gamecaption.shared.TranslatedRegions
import com.gamecaption.shared.Paired
import com.gamecaption.shared.Ping
import com.gamecaption.shared.Protocol
import com.gamecaption.shared.TvUpdateFinish
import com.gamecaption.shared.TvUpdateOffer
import com.gamecaption.shared.TvUpdateStatus
import com.gamecaption.shared.TvUpdateSupport
import com.gamecaption.shared.TvRegions
import com.gamecaption.shared.TvRegionReference
import org.java_websocket.WebSocket
import org.java_websocket.drafts.Draft_6455
import org.java_websocket.handshake.ClientHandshake
import org.java_websocket.server.WebSocketServer
import java.net.InetSocketAddress
import java.nio.ByteBuffer

internal class CaptionServer(
    private val main: Handler,
    private val code: String,
    private val started: () -> Unit,
    private val failed: () -> Unit,
    private val setStyle: (CaptionStyle) -> Unit,
    private val updates: LanUpdate,
    private val setRegions: (TvRegions) -> Unit,
) : WebSocketServer(InetSocketAddress(DEFAULT_PORT), 2, listOf(captionDraft())) {
    @Volatile private var paired: WebSocket? = null
    private var version = 1
    private var closed = false
    private var failures = 0
    private var windowStart = SystemClock.elapsedRealtime()
    private val updateTimeout = Runnable {
        if (updates.abort()) paired?.takeIf { it.isOpen }?.let { updateReply(it, "rejected") }
    }

    init {
        setReuseAddr(true)
    }

    override fun onStart() { main.post(started) }

    override fun onOpen(connection: WebSocket, handshake: ClientHandshake) {
        if (handshake.hasFieldValue("Origin")) {
            connection.close(1008, "Native clients only")
            return
        }
        main.postDelayed({
            if (paired !== connection && connection.isOpen) connection.close(1008, "Pairing required")
        }, 5_000)
    }

    override fun onMessage(connection: WebSocket, text: String) {
        val message = runCatching { Protocol.decode(text) }.getOrNull()
        main.post {
            if (closed || !connection.isOpen) return@post
            if (paired !== connection) {
                val now = SystemClock.elapsedRealtime()
                if (now - windowStart >= 60_000) {
                    windowStart = now
                    failures = 0
                }
                if (paired != null || failures >= 8 || message !is Hello || message.code != code) {
                    if (paired == null && failures < 8) failures++
                    connection.close(1008, "Pairing rejected")
                } else {
                    paired = connection
                    version = message.version
                    failures = 0
                    connection.send(Protocol.encode(Paired))
                    publishStyle(ReceiverState.style.value)
                    if (version >= 3) connection.send(Protocol.encode(TvUpdateSupport))
                    if (version >= 5) connection.send(Protocol.encode(updates.target))
                    publishRegions(TvRegionState.config.value)
                    ReceiverState.status.value = "Telefon bağlandı"
                }
                return@post
            }
            when (message) {
                is CaptionMessage -> ReceiverState.caption.value = message
                is FontSize -> setStyle(ReceiverState.style.value.copy(size = message.size))
                is StyleMessage -> setStyle(message.style)
                is TranslatedRegions -> ReceiverState.regions.value = message.safe()
                is TvRegions -> if (version >= 4) setRegions(message)
                is TvRegionReference -> if (version >= 4 && TvRegionState.config.value.regions.any { it.id == message.id }) {
                    TvRegionState.reference.value = message.id
                }
                is TvUpdateOffer -> if (version >= 3) {
                    val accepted = updates.begin(message)
                    if (accepted) main.postDelayed(updateTimeout, 180_000)
                    updateReply(connection, if (accepted) "ready" else "rejected")
                }
                TvUpdateFinish -> if (version >= 3) {
                    main.removeCallbacks(updateTimeout)
                    val update = updates.finish()
                    if (update != null) ReceiverState.update.value = update
                    updateReply(connection, if (update != null) "received" else "rejected")
                }
                Clear -> ReceiverState.clear()
                Ping -> connection.send(Protocol.encode(Ping))
                else -> Unit
            }
        }
    }

    override fun onMessage(connection: WebSocket, bytes: ByteBuffer) {
        if (paired === connection && !updates.chunk(bytes)) connection.close(1008, "Invalid update stream")
    }

    private fun updateReply(connection: WebSocket, stage: String) {
        connection.send(Protocol.encode(TvUpdateStatus(stage)))
    }

    override fun onClose(connection: WebSocket, code: Int, reason: String, remote: Boolean) {
        main.post {
            if (!closed && paired === connection) {
                main.removeCallbacks(updateTimeout)
                updates.abort()
                paired = null
                ReceiverState.clear()
                ReceiverState.status.value = "Telefon bekleniyor"
            }
        }
    }

    fun publishStyle(style: CaptionStyle) {
        if (version >= 2) paired?.takeIf { it.isOpen }?.send(Protocol.encode(StyleMessage(style)))
    }

    fun publishRegions(regions: TvRegions) {
        if (version >= 4) paired?.takeIf { it.isOpen }?.send(Protocol.encode(regions))
    }

    fun shutDown() {
        closed = true
        paired = null
        main.removeCallbacks(updateTimeout)
        updates.abort()
        Thread { runCatching { stop(500) } }.start()
    }

    override fun onError(connection: WebSocket?, error: Exception) {
        if (connection == null) {
            Log.w("CaptionServer", "Yerel altyazı alıcısı hata verdi", error)
            main.post(failed)
        }
    }
}

internal fun captionDraft() = Draft_6455(emptyList(), 8192)
