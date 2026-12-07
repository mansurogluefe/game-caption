package com.gamecaption.phone

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import com.gamecaption.shared.CaptionStyle
import com.gamecaption.shared.AppUpdate
import com.gamecaption.shared.DEFAULT_PORT
import com.gamecaption.shared.FontSize
import com.gamecaption.shared.Hello
import com.gamecaption.shared.Message
import com.gamecaption.shared.Paired
import com.gamecaption.shared.Protocol
import com.gamecaption.shared.PROTOCOL_VERSION
import com.gamecaption.shared.SERVICE_TYPE
import com.gamecaption.shared.StyleMessage
import com.gamecaption.shared.TranslatedRegions
import com.gamecaption.shared.LAN_UPDATE_CHUNK
import com.gamecaption.shared.TvUpdateFinish
import com.gamecaption.shared.TvUpdateOffer
import com.gamecaption.shared.TvUpdateStatus
import com.gamecaption.shared.TvUpdateSupport
import com.gamecaption.shared.TvUpdateTarget
import com.gamecaption.shared.TvRegions
import java.io.File
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.toByteString
import java.util.concurrent.TimeUnit

internal data class Receiver(val name: String, val host: String, val port: Int)

internal class TvLink(context: Context) {
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val http = OkHttpClient.Builder().pingInterval(15, TimeUnit.SECONDS).build()
    val receivers = MutableStateFlow<List<Receiver>>(emptyList())
    val status = MutableStateFlow("Bağlı değil")
    val paired = MutableStateFlow(false)
    val style = MutableStateFlow(CaptionStyle.classic)
    val supportsTvUpdate = MutableStateFlow(false)
    var tvUpdateTarget: TvUpdateTarget? = null
        private set
    val tvRegions = MutableStateFlow<TvRegions?>(null)
    private var updateReplies: Channel<String>? = null
    private var supportsV2 = false
    private val pending = ArrayDeque<NsdServiceInfo>()
    private var resolving = false
    private val names = mutableSetOf<String>()
    private var socket: WebSocket? = null
    private var discovery: NsdManager.DiscoveryListener? = null

    @Suppress("DEPRECATION")
    private fun resolveNext() {
        if (resolving || pending.isEmpty()) return
        val service = pending.removeFirst()
        resolving = true
        nsd.resolveService(service, object : NsdManager.ResolveListener {
            override fun onResolveFailed(info: NsdServiceInfo, error: Int) = done()
            override fun onServiceResolved(info: NsdServiceInfo) = done(info)

            private fun done(info: NsdServiceInfo? = null) {
                main.post {
                    val host = info?.host?.hostAddress
                    if (host != null && info.serviceName in names) {
                        receivers.value = receivers.value.filterNot { it.name == info.serviceName } +
                            Receiver(info.serviceName, host, info.port)
                    }
                    resolving = false
                    resolveNext()
                }
            }
        })
    }

    fun discover() {
        if (discovery != null) return
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onStopDiscoveryFailed(type: String, error: Int) = Unit
            override fun onStartDiscoveryFailed(type: String, error: Int) {
                main.post { if (discovery === this) stopDiscovery() }
            }
            override fun onServiceFound(info: NsdServiceInfo) {
                main.post {
                    if (discovery === this && names.add(info.serviceName)) {
                        pending.addLast(info)
                        resolveNext()
                    }
                }
            }
            override fun onServiceLost(info: NsdServiceInfo) {
                main.post {
                    if (discovery === this) {
                        names.remove(info.serviceName)
                        pending.removeAll { it.serviceName == info.serviceName }
                        receivers.value = receivers.value.filterNot { it.name == info.serviceName }
                    }
                }
            }
        }
        discovery = listener
        nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
    }

    fun stopDiscovery() {
        discovery?.let { runCatching { nsd.stopServiceDiscovery(it) } }
        discovery = null
        pending.clear()
        names.clear()
        receivers.value = emptyList()
    }

    fun connect(host: String, port: Int = DEFAULT_PORT, code: String) {
        val url = runCatching { HttpUrl.Builder().scheme("http").host(host.trim()).port(port).build() }
            .getOrNull()
        if (url == null || !code.matches(Regex("[0-9]{4}"))) {
            status.value = "TV adresini ve 4 haneli eşleştirme kodunu kontrol edin."
            return
        }
        disconnect()
        status.value = "Bağlanıyor…"
        socket = http.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(Protocol.encode(Hello(code, PROTOCOL_VERSION)))
                main.postDelayed({
                    if (socket === webSocket && !paired.value) {
                        disconnect()
                        status.value = "TV eşleştirme isteğini yanıtlamadı."
                    }
                }, 5_000)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val message = runCatching { Protocol.decode(text) }.getOrNull() ?: return
                main.post {
                    if (socket !== webSocket) return@post
                    when (message) {
                        Paired -> {
                            paired.value = true
                            status.value = "TV bağlandı"
                        }
                        is StyleMessage -> if (paired.value) {
                            supportsV2 = true
                            style.value = message.style.safe()
                        }
                        TvUpdateSupport -> if (paired.value) supportsTvUpdate.value = true
                        is TvUpdateTarget -> if (paired.value) tvUpdateTarget = message
                        is TvRegions -> if (paired.value && message.valid()) tvRegions.value = message
                        is TvUpdateStatus -> updateReplies?.trySend(message.stage)
                        else -> Unit
                    }
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(code, null)
                ended(webSocket, if (code == 1008) "TV eşleştirme kodunu kabul etmedi." else "TV bağlantısı kapandı.")
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                ended(webSocket, "TV’ye ulaşılamadı. Adresi ve yerel ağı kontrol edin.")
            }

            private fun ended(webSocket: WebSocket, label: String) {
                main.post {
                    if (socket !== webSocket) return@post
                    socket = null
                    paired.value = false
                    supportsTvUpdate.value = false
                    tvUpdateTarget = null
                    tvRegions.value = null
                    updateReplies?.close()
                    status.value = label
                }
            }
        })
    }

    fun disconnect() {
        socket?.cancel()
        socket = null
        paired.value = false
        supportsTvUpdate.value = false
        tvUpdateTarget = null
        tvRegions.value = null
        updateReplies?.close()
        supportsV2 = false
        status.value = "Bağlı değil"
    }

    fun setStyle(value: CaptionStyle) {
        val next = value.safe()
        style.value = next
        if (supportsV2) send(StyleMessage(next)) else send(FontSize(next.size))
    }

    fun send(message: Message) {
        if (paired.value && (message !is TranslatedRegions || supportsV2)) socket?.send(Protocol.encode(message))
    }

    fun setTvRegions(value: TvRegions) {
        if (!value.valid() || tvRegions.value == null) return
        tvRegions.value = value
        send(value)
    }

    suspend fun pushUpdate(update: AppUpdate, file: File) {
        val target = checkNotNull(socket)
        check(supportsTvUpdate.value && updateReplies == null)
        val replies = Channel<String>(2)
        updateReplies = replies
        var transferring = false
        try {
            check(target.send(Protocol.encode(TvUpdateOffer(update, file.length()))))
            check(withTimeout(10_000) { replies.receive() } == "ready")
            transferring = true
            withTimeout(150_000) {
                val input = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { file.inputStream().buffered() }
                input.use {
                    val bytes = ByteArray(LAN_UPDATE_CHUNK)
                    while (true) {
                        val count = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { input.read(bytes) }
                        if (count < 0) break
                        while (target.queueSize() > 256 * 1024) {
                            check(socket === target)
                            delay(15)
                        }
                        check(target.send(bytes.toByteString(0, count)))
                    }
                }
                check(target.send(Protocol.encode(TvUpdateFinish)))
                check(replies.receive() == "received")
                transferring = false
            }
        } finally {
            updateReplies = null
            replies.close()
            if (transferring && socket === target) disconnect()
        }
    }
}
