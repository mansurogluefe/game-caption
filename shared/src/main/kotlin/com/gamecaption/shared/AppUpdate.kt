package com.gamecaption.shared

import java.net.URI
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

const val MAX_UPDATE_BYTES = 256L * 1024 * 1024

@Serializable
data class AppUpdate(val versionCode: Int, val versionName: String, val apkUrl: String,
    val sha256: String, val notes: String = "") {
    fun valid() = versionCode > 0 && versionName.length in 1..60 && notes.length <= 2000 &&
        sha256.matches(Regex("[0-9a-fA-F]{64}")) && httpsUrl(apkUrl)
}

@Serializable
data class UpdateManifest(val phone: AppUpdate, val tv: AppUpdate) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun parse(text: String) = json.decodeFromString<UpdateManifest>(text).also {
            require(it.phone.valid() && it.tv.valid())
        }
    }
}

fun httpsUrl(value: String): Boolean = value.length <= 2048 && runCatching {
    val uri = URI(value)
    uri.scheme.equals("https", ignoreCase = true) && uri.host != null && uri.userInfo == null && uri.fragment == null
}.getOrDefault(false)
