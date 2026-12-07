package com.gamecaption.tv

import android.content.Context
import com.gamecaption.shared.CaptionMessage
import com.gamecaption.shared.CaptionStyle
import com.gamecaption.shared.Protocol
import com.gamecaption.shared.StyleMessage
import com.gamecaption.shared.TranslatedRegions
import kotlinx.coroutines.flow.MutableStateFlow
import com.gamecaption.update.LocalUpdate

internal object ReceiverState {
    val code = MutableStateFlow("----")
    val address = MutableStateFlow<String?>(null)
    val status = MutableStateFlow("Alıcı başlatılıyor…")
    val caption = MutableStateFlow<CaptionMessage?>(null)
    val regions = MutableStateFlow<TranslatedRegions?>(null)
    val style = MutableStateFlow(CaptionStyle.classic)
    val update = MutableStateFlow<LocalUpdate?>(null)
    val overlay = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)
    var styleChanged: ((CaptionStyle) -> Unit)? = null

    fun loadStyle(context: Context) {
        val text = context.getSharedPreferences("receiver", Context.MODE_PRIVATE).getString("style", null) ?: return
        (runCatching { Protocol.decode(text) }.getOrNull() as? StyleMessage)?.let { style.value = it.style.safe() }
    }

    fun changeStyle(context: Context, newStyle: CaptionStyle, notifyPhone: Boolean = true) {
        val value = newStyle.safe()
        style.value = value
        context.getSharedPreferences("receiver", Context.MODE_PRIVATE).edit()
            .putString("style", Protocol.encode(StyleMessage(value))).apply()
        if (notifyPhone) styleChanged?.invoke(value)
    }

    fun clear() {
        caption.value = null
        regions.value = null
    }
}
