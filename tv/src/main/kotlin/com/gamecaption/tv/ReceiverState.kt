package com.gamecaption.tv

import com.gamecaption.shared.CaptionMessage
import com.gamecaption.shared.DEFAULT_FONT_SIZE
import kotlinx.coroutines.flow.MutableStateFlow

internal enum class CaptionPosition(val label: String) {
    BOTTOM("Alt"), CENTER("Orta"), TOP("Üst");

    fun next() = entries[(ordinal + 1) % entries.size]
}

internal object ReceiverState {
    val code = MutableStateFlow("----")
    val address = MutableStateFlow<String?>(null)
    val status = MutableStateFlow("Alıcı başlatılıyor…")
    val caption = MutableStateFlow<CaptionMessage?>(null)
    val fontSize = MutableStateFlow(DEFAULT_FONT_SIZE)
    val opacity = MutableStateFlow(.8f)
    val position = MutableStateFlow(CaptionPosition.BOTTOM)
    val overlay = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)
}
