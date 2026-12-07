package com.gamecaption.tv

import android.content.Context
import android.os.Build
import com.gamecaption.shared.LAN_UPDATE_CHUNK
import com.gamecaption.shared.MAX_UPDATE_BYTES
import com.gamecaption.shared.TvUpdateOffer
import com.gamecaption.shared.TvUpdateTarget
import com.gamecaption.update.LocalUpdate
import com.gamecaption.update.UpdateFiles
import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest

internal class LanUpdate(private val context: Context) {
    val target = TvUpdateTarget(Build.SUPPORTED_ABIS.toList(), UpdateFiles.installedVersion(context))

    private data class Transfer(val offer: TvUpdateOffer, val file: File, val output: OutputStream,
        val digest: MessageDigest, var received: Long = 0)

    private var transfer: Transfer? = null

    @Synchronized
    fun begin(offer: TvUpdateOffer): Boolean {
        if (transfer != null || ReceiverState.update.value != null || !offer.update.valid() ||
            offer.update.versionCode <= target.versionCode || offer.size !in 1..MAX_UPDATE_BYTES ||
            offer.size > context.cacheDir.usableSpace) return false
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            val file = File.createTempFile("lan-update-", ".apk", context.cacheDir)
            try {
                transfer = Transfer(offer, file, file.outputStream().buffered(), digest)
            } catch (failure: Exception) {
                file.delete()
                throw failure
            }
        }.isSuccess
    }

    @Synchronized
    fun chunk(data: ByteBuffer): Boolean {
        val active = transfer ?: return false
        val size = data.remaining()
        if (size !in 1..LAN_UPDATE_CHUNK || size > active.offer.size - active.received) {
            abort()
            return false
        }
        val bytes = ByteArray(size)
        data.get(bytes)
        return runCatching {
            active.output.write(bytes)
            active.digest.update(bytes)
            active.received += size
        }.onFailure { abort() }.isSuccess
    }

    @Synchronized
    fun finish(): LocalUpdate? {
        val active = transfer ?: return null
        transfer = null
        return runCatching {
            active.output.close()
            require(active.offer.size == active.received)
            require(UpdateFiles.digestHex(active.digest).equals(active.offer.update.sha256, ignoreCase = true))
            LocalUpdate(active.file, active.offer.update)
        }.onFailure { active.file.delete() }.getOrNull()
    }

    @Synchronized
    fun abort(): Boolean {
        val active = transfer ?: return false
        transfer = null
        runCatching { active.output.close() }
        active.file.delete()
        return true
    }
}
