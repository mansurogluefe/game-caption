package com.gamecaption.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gamecaption.shared.CaptionStyle
import com.gamecaption.shared.TranslatedBox
import com.gamecaption.shared.TranslatedRegions
import com.gamecaption.shared.fitFontSize

@Composable
internal fun CaptionLayer(text: String?, style: CaptionStyle, regions: TranslatedRegions?, modifier: Modifier = Modifier) {
    Box(modifier.clipToBounds()) {
        if (regions != null && regions.boxes.isNotEmpty()) {
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val width = minOf(maxWidth, maxHeight * regions.aspectRatio)
                val height = minOf(maxHeight, maxWidth / regions.aspectRatio)
                Box(Modifier.size(width, height)) {
                    for (box in regions.boxes) {
                        val area = box.area
                        InPlaceText(box, Modifier.offset(width * area.left, height * area.top)
                            .size(width * (area.right - area.left), height * (area.bottom - area.top)))
                    }
                }
            }
        }
        if (!text.isNullOrBlank()) {
            Layout(
                modifier = Modifier.fillMaxSize(),
                content = {
                    Text(text, Modifier.background(Color(style.background).copy(alpha = style.opacity / 100f),
                        RoundedCornerShape(style.radius.dp)).padding(horizontal = 16.dp, vertical = 8.dp),
                        color = Color(style.foreground), fontSize = style.size.sp,
                        lineHeight = (style.size * 1.25f).sp, fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
                },
            ) { measurables, constraints ->
                val width = constraints.maxWidth
                val height = constraints.maxHeight
                val placeable = measurables.single().measure(Constraints(maxWidth = width * style.width / 100, maxHeight = height))
                layout(width, height) {
                    placeable.place((width - placeable.width) * style.x / 100, (height - placeable.height) * style.y / 100)
                }
            }
        }
    }
}

@Composable
private fun InPlaceText(box: TranslatedBox, modifier: Modifier) {
    BoxWithConstraints(modifier.background(Color(box.background)).clipToBounds().padding(1.dp), contentAlignment = Alignment.Center) {
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val limits = with(density) { Constraints(maxWidth = maxWidth.roundToPx(), maxHeight = maxHeight.roundToPx()) }
        val size = remember(measurer, limits, box.text) {
            fitFontSize(6, 72) { candidate ->
                !measurer.measure(AnnotatedString(box.text), TextStyle(fontSize = candidate.sp),
                    constraints = limits).hasVisualOverflow
            }
        }
        Text(box.text, color = Color(box.foreground), fontSize = size.sp, style = TextStyle.Default,
            textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
    }
}
