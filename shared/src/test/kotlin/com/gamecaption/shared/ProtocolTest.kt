package com.gamecaption.shared

import kotlinx.serialization.SerializationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ProtocolTest {
    @Test
    fun messagesRoundTrip() {
        val messages = listOf(
            Hello("0123"), Paired, Ping, Clear, FontSize(40),
            CaptionMessage("id-1", "Let's go.", "Haydi gidelim.", 99L),
        )
        messages.forEach { assertEquals(it, Protocol.decode(Protocol.encode(it))) }
    }

    @Test
    fun futureFieldsAreIgnoredButUnknownMessagesFail() {
        assertEquals(Hello("0123"), Protocol.decode("""{"type":"hello","code":"0123","future":1}"""))
        assertFailsWith<SerializationException> { Protocol.decode("""{"type":"unknown"}""") }
    }
}
