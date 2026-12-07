package com.gamecaption.phone

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import com.gamecaption.shared.DEFAULT_FONT_SIZE
import com.gamecaption.shared.DEFAULT_PORT
import com.gamecaption.shared.FontSize
import com.gamecaption.shared.Hello
import com.gamecaption.shared.Message
import com.gamecaption.shared.Paired
import com.gamecaption.shared.Protocol
import com.gamecaption.shared.SERVICE_TYPE
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

internal data class Receiver(val name: String, val host: String, val port: Int)

internal class TvLink(context: Context) {
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val http = OkHttpClient.Builder().pingInterval(15, TimeUnit.SECONDS).build()
    val receivers = MutableStateFlow<List<Receiver>>(emptyList())
    val status = MutableStateFlow("Bağlı değil")
    val paired = MutableStateFlow(false)
    val fontSize = MutableStateFlow(DEFAULT_FONT_SIZE)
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
                webSocket.send(Protocol.encode(Hello(code)))
                main.postDelayed({
                    if (socket === webSocket && !paired.value) {
                        disconnect()
                        status.value = "TV eşleştirme isteğini yanıtlamadı."
                    }
                }, 5_000)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (runCatching { Protocol.decode(text) }.getOrNull() != Paired) return
                main.post {
                    if (socket !== webSocket) return@post
                    paired.value = true
                    status.value = "TV bağlandı"
                    send(FontSize(fontSize.value))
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
                    status.value = label
                }
            }
        })
    }

    fun disconnect() {
        socket?.cancel()
        socket = null
        paired.value = false
        status.value = "Bağlı değil"
    }

    fun setFontSize(size: Int) {
        fontSize.value = size
        send(FontSize(size))
    }

    fun send(message: Message) {
        if (paired.value) socket?.send(Protocol.encode(message))
    }
}
