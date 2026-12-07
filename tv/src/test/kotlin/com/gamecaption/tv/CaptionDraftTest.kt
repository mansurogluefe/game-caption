package com.gamecaption.tv

import org.java_websocket.enums.HandshakeState
import org.java_websocket.handshake.HandshakeImpl1Client
import kotlin.test.Test
import kotlin.test.assertEquals

class CaptionDraftTest {
    @Test
    fun acceptsRfc6455ClientWithoutSubprotocol() {
        val handshake = HandshakeImpl1Client().apply {
            setResourceDescriptor("/")
            put("Upgrade", "websocket")
            put("Connection", "Upgrade")
            put("Sec-WebSocket-Version", "13")
            put("Sec-WebSocket-Key", "dGhlIHNhbXBsZSBub25jZQ==")
        }
        assertEquals(HandshakeState.MATCHED, captionDraft().acceptHandshakeAsServer(handshake))
    }
}
