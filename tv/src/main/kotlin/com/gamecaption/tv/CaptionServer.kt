package com.gamecaption.tv

import android.os.Handler
import android.os.SystemClock
import android.util.Log
import com.gamecaption.shared.CaptionMessage
import com.gamecaption.shared.Clear
import com.gamecaption.shared.DEFAULT_PORT
import com.gamecaption.shared.FontSize
import com.gamecaption.shared.Hello
import com.gamecaption.shared.MAX_FONT_SIZE
import com.gamecaption.shared.MIN_FONT_SIZE
import com.gamecaption.shared.Paired
import com.gamecaption.shared.Ping
import com.gamecaption.shared.Protocol
import org.java_websocket.WebSocket
import org.java_websocket.drafts.Draft_6455
import org.java_websocket.handshake.ClientHandshake
import org.java_websocket.server.WebSocketServer
import java.net.InetSocketAddress

internal class CaptionServer(
    private val main: Handler,
    private val code: String,
    private val started: () -> Unit,
    private val failed: () -> Unit,
) : WebSocketServer(InetSocketAddress(DEFAULT_PORT), 2, listOf(captionDraft())) {
    private var paired: WebSocket? = null
    private var failures = 0
    private var windowStart = SystemClock.elapsedRealtime()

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
            if (!connection.isOpen) return@post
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
                    failures = 0
                    connection.send(Protocol.encode(Paired))
                    ReceiverState.status.value = "Telefon bağlandı"
                }
                return@post
            }
            when (message) {
                is CaptionMessage -> ReceiverState.caption.value = message
                is FontSize -> ReceiverState.fontSize.value = message.size.coerceIn(MIN_FONT_SIZE, MAX_FONT_SIZE)
                Clear -> ReceiverState.caption.value = null
                Ping -> connection.send(Protocol.encode(Ping))
                else -> Unit
            }
        }
    }

    override fun onClose(connection: WebSocket, code: Int, reason: String, remote: Boolean) {
        main.post {
            if (paired === connection) {
                paired = null
                ReceiverState.caption.value = null
                ReceiverState.status.value = "Telefon bekleniyor"
            }
        }
    }

    override fun onError(connection: WebSocket?, error: Exception) {
        if (connection == null) {
            Log.w("CaptionServer", "Yerel altyazı alıcısı hata verdi", error)
            main.post(failed)
        }
    }
}

internal fun captionDraft() = Draft_6455(emptyList(), 8192)
