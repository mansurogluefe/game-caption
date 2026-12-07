package com.gamecaption.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.gamecaption.shared.AppUpdate
import com.gamecaption.shared.MAX_UPDATE_BYTES
import com.gamecaption.shared.UpdateManifest
import com.gamecaption.shared.httpsUrl
import java.io.File
import java.io.InputStream
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object UpdateFiles {
    @Suppress("DEPRECATION")
    fun installedVersion(context: Context): Int = context.packageManager.getPackageInfo(context.packageName, 0)
        .let { if (Build.VERSION.SDK_INT >= 28) it.longVersionCode.toInt() else it.versionCode }

    private fun <T> fetch(url: String, consume: (InputStream) -> T): T {
        var target = url
        repeat(6) {
            require(httpsUrl(target))
            val connection = URL(target).openConnection() as HttpsURLConnection
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            try {
                when (connection.responseCode) {
                    200 -> return connection.inputStream.use(consume)
                    301, 302, 303, 307, 308 -> target = URL(URL(target),
                        requireNotNull(connection.getHeaderField("Location"))).toString()
                    else -> error("HTTP ${connection.responseCode}")
                }
            } finally {
                connection.disconnect()
            }
        }
        error("Too many redirects")
    }

    fun manifest(url: String) = fetch(url) { input ->
        val data = java.io.ByteArrayOutputStream()
        copy(input, 32 * 1024L) { bytes, count -> data.write(bytes, 0, count) }
        UpdateManifest.parse(data.toString("UTF-8"))
    }

    fun download(context: Context, update: AppUpdate): File {
        val file = File.createTempFile("update-", ".apk", context.cacheDir)
        try {
            val hash = MessageDigest.getInstance("SHA-256")
            fetch(update.apkUrl) { input ->
                file.outputStream().use { output ->
                    copy(input, MAX_UPDATE_BYTES) { bytes, count ->
                        output.write(bytes, 0, count)
                        hash.update(bytes, 0, count)
                    }
                }
            }
            require(digestHex(hash).equals(update.sha256, ignoreCase = true))
            return file
        } catch (failure: Throwable) {
            file.delete()
            throw failure
        }
    }

    fun digestHex(digest: MessageDigest) = digest.digest().joinToString("") { "%02x".format(it) }

    private fun copy(input: InputStream, limit: Long, consume: (ByteArray, Int) -> Unit) {
        val buffer = ByteArray(64 * 1024)
        var size = 0L
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            size += count
            require(size <= limit)
            consume(buffer, count)
        }
    }

    @Suppress("DEPRECATION")
    fun validate(context: Context, file: File, current: Int, version: Int) {
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
            else PackageManager.GET_SIGNATURES
        val pm = context.packageManager
        val candidate = requireNotNull(pm.getPackageArchiveInfo(file.path, flags))
        val installed = pm.getPackageInfo(context.packageName, flags)
        val candidateSigners = if (Build.VERSION.SDK_INT >= 28) candidate.signingInfo?.apkContentsSigners else candidate.signatures
        val installedSigners = if (Build.VERSION.SDK_INT >= 28) installed.signingInfo?.apkContentsSigners else installed.signatures
        val actual = if (Build.VERSION.SDK_INT >= 28) candidate.longVersionCode else candidate.versionCode.toLong()
        require(candidate.packageName == context.packageName && actual == version.toLong() && version > current)
        require(!candidateSigners.isNullOrEmpty() && candidateSigners.toSet() == installedSigners?.toSet())
    }

    fun install(context: Context, file: File) {
        val installer = context.packageManager.packageInstaller
        val id = installer.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(file.length())
        })
        try {
            installer.openSession(id).use { session ->
                session.openWrite("base.apk", 0, file.length()).use { output ->
                    file.inputStream().use { it.copyTo(output) }
                    session.fsync(output)
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                val result = PendingIntent.getBroadcast(context, id, Intent(context, InstallResult::class.java), flags)
                session.commit(result.intentSender)
            }
        } catch (failure: Throwable) {
            runCatching { installer.abandonSession(id) }
            throw failure
        }
    }
}

class InstallResult : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> confirmation.value = intent.getParcelableExtra(Intent.EXTRA_INTENT)
            PackageInstaller.STATUS_SUCCESS -> Unit
            else -> failure.value = "Güncelleme kurulmadı. Android kurulum iznini ve imzayı kontrol edin."
        }
    }

    companion object {
        val confirmation = MutableStateFlow<Intent?>(null)
        val failure = MutableStateFlow<String?>(null)
    }
}

data class LocalUpdate(val file: File, val update: AppUpdate)

@Composable
fun UpdatePrompt(url: String, tv: Boolean, local: LocalUpdate? = null,
    clearLocal: () -> Unit = {}) {
    val context = LocalContext.current
    val current = remember(context) { UpdateFiles.installedVersion(context) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var online by remember { mutableStateOf<AppUpdate?>(null) }
    var dismissed by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var retry by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf<String?>(null) }
    val incoming = local?.update ?: online?.takeIf { it.versionCode != dismissed }
    LaunchedEffect(lifecycle, url, current) {
        if (!httpsUrl(url) || url.contains("/OWNER/REPOSITORY/")) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                try {
                    online = withContext(Dispatchers.IO) {
                        val manifest = UpdateFiles.manifest(url)
                        manifest.select(tv, Build.SUPPORTED_ABIS.toList())?.takeIf { it.versionCode > current }
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    // An unavailable update server must not block offline translation.
                }
                delay(6 * 60 * 60 * 1000L)
            }
        }
    }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            launch {
                InstallResult.confirmation.collect { intent ->
                    if (intent != null) {
                        InstallResult.confirmation.value = null
                        if (runCatching { context.startActivity(intent) }.isFailure) {
                            info = "Android kurulum ekranı açılamadı."
                        }
                    }
                }
            }
            launch {
                InstallResult.failure.collect { message ->
                    if (message != null) {
                        info = message
                        InstallResult.failure.value = null
                    }
                }
            }
        }
    }
    fun install() {
        val update = incoming ?: return
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val file = local?.file ?: UpdateFiles.download(context, update)
                    try {
                        UpdateFiles.validate(context, file, current, update.versionCode)
                        UpdateFiles.install(context, file)
                    } finally {
                        file.delete()
                    }
                }
                dismissed = update.versionCode
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                info = "Güncelleme doğrulanamadı veya indirilemedi. Aynı imzayla yayımlanan daha yeni APK gerekiyor."
            } finally {
                busy = false
                if (local != null) clearLocal()
            }
        }
    }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (retry && Build.VERSION.SDK_INT >= 26 && context.packageManager.canRequestPackageInstalls()) install()
        retry = false
    }
    if (incoming != null) {
        val cancel = {
            if (!busy) {
                if (local == null) dismissed = incoming.versionCode else clearLocal()
            }
        }
        val focus = remember { FocusRequester() }
        AlertDialog(onDismissRequest = cancel, title = { Text("Güncelleme var") },
            text = { Text(if (busy) "APK hazırlanıyor…" else "${incoming.versionName}\n${incoming.notes}".trim()) },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
                        retry = true
                        if (runCatching { settings.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:${context.packageName}"))) }.isFailure) {
                            retry = false
                            info = "Ayarlar’dan Game Caption için bilinmeyen uygulama yükleme iznini açın."
                        }
                    } else install()
                }) { Text(if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls())
                    "İzin ver ve güncelle" else "Güncelle") }
            }, dismissButton = {
                TextButton(onClick = cancel, enabled = !busy, modifier = Modifier.focusRequester(focus)) {
                    Text("Daha sonra")
                }
                LaunchedEffect(incoming.versionCode) { if (tv) focus.requestFocus() }
            })
    }
    info?.let { message ->
        AlertDialog(onDismissRequest = { info = null }, title = { Text("Güncelleme") },
            text = { Text(message) }, confirmButton = { TextButton(onClick = { info = null }) { Text("Tamam") } })
    }
}
