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
data class AbiUpdates(val phone: AppUpdate, val tv: AppUpdate) {
    fun valid() = phone.valid() && tv.valid()
}

@Serializable
data class UpdateManifest(val phone: AppUpdate? = null, val tv: AppUpdate? = null,
    val byAbi: Map<String, AbiUpdates> = emptyMap()) {
    fun select(tv: Boolean, supportedAbis: List<String>): AppUpdate? {
        if (byAbi.isEmpty()) return if (tv) this.tv else phone
        val match = supportedAbis.firstNotNullOfOrNull(byAbi::get) ?: return null
        return if (tv) match.tv else match.phone
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun parse(text: String) = json.decodeFromString<UpdateManifest>(text).also {
            if (it.byAbi.isEmpty()) require(it.phone?.valid() == true && it.tv?.valid() == true)
            else require(it.byAbi.values.all(AbiUpdates::valid))
        }
    }
}

fun httpsUrl(value: String): Boolean = value.length <= 2048 && runCatching {
    val uri = URI(value)
    uri.scheme.equals("https", ignoreCase = true) && uri.host != null && uri.userInfo == null && uri.fragment == null
}.getOrDefault(false)
