package com.gamecaption.shared

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

const val SERVICE_TYPE = "_gamecaption._tcp."
const val DEFAULT_PORT = 8756
const val MIN_FONT_SIZE = 18
const val MAX_FONT_SIZE = 64
const val DEFAULT_FONT_SIZE = 32

@Serializable
sealed interface Message

@Serializable
@SerialName("hello")
data class Hello(val code: String) : Message

@Serializable
@SerialName("paired")
data object Paired : Message

@Serializable
@SerialName("ping")
data object Ping : Message

@Serializable
@SerialName("clear")
data object Clear : Message

@Serializable
@SerialName("caption")
data class CaptionMessage(
    val id: String,
    val original: String,
    val translated: String,
    val timestamp: Long,
) : Message

@Serializable
@SerialName("font_size")
data class FontSize(val size: Int) : Message

object Protocol {
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(message: Message): String = json.encodeToString(Message.serializer(), message)

    fun decode(text: String): Message = json.decodeFromString(Message.serializer(), text)
}
