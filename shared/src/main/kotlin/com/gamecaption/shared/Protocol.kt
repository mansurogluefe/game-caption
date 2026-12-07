package com.gamecaption.shared

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

const val SERVICE_TYPE = "_gamecaption._tcp."
const val DEFAULT_PORT = 8756
const val PROTOCOL_VERSION = 5
const val LAN_UPDATE_CHUNK = 4096
const val MIN_FONT_SIZE = 18
const val MAX_FONT_SIZE = 64
const val DEFAULT_FONT_SIZE = 32

@Serializable
sealed interface Message

@Serializable
@SerialName("hello")
data class Hello(val code: String, val version: Int = 1) : Message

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

@Serializable
@SerialName("caption_style")
data class StyleMessage(val style: CaptionStyle) : Message

@Serializable
@SerialName("translated_regions")
data class TranslatedRegions(val aspectRatio: Float, val boxes: List<TranslatedBox>) : Message {
    fun safe() = copy(
        aspectRatio = aspectRatio.takeIf { it.isFinite() }?.coerceIn(.2f, 5f) ?: 1f,
        boxes = boxes.take(8).filter { it.area.valid() && it.text.isNotBlank() }
            .map { it.copy(text = it.text.take(240)) },
    )
}

@Serializable
data class TranslatedBox(val area: RegionBounds, val text: String, val foreground: Int, val background: Int)

@Serializable
@SerialName("tv_update_support")
data object TvUpdateSupport : Message

@Serializable
@SerialName("tv_update_target")
data class TvUpdateTarget(val supportedAbis: List<String>, val versionCode: Int) : Message

@Serializable
@SerialName("tv_update_offer")
data class TvUpdateOffer(val update: AppUpdate, val size: Long) : Message

@Serializable
@SerialName("tv_update_status")
data class TvUpdateStatus(val stage: String) : Message

@Serializable
@SerialName("tv_update_finish")
data object TvUpdateFinish : Message

object Protocol {
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(message: Message): String = json.encodeToString(Message.serializer(), message)

    fun decode(text: String): Message = json.decodeFromString(Message.serializer(), text)
}
