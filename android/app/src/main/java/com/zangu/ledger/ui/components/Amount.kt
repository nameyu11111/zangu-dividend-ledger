package com.zangu.ledger.ui.components

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import com.zangu.ledger.ui.theme.NumStyle
import com.zangu.ledger.ui.theme.Palette

/** 保留金额的全部位数。优先使用设定字号，特别长的金额才缩小，仍不够则允许换行。 */
@Composable
internal fun Amount(text: String, modifier: Modifier = Modifier, size: Int = 17,
                    color: Color = Palette.Ink, weight: FontWeight = FontWeight.Bold) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val width = constraints.maxWidth
        val style = remember(text, size, width, weight, measurer) {
            val base = NumStyle.copy(fontSize = size.sp, fontWeight = weight)
            val required = measurer.measure(text, base, softWrap = false).size.width
            val fit = (size * width.toFloat() / required.coerceAtLeast(1)).coerceIn(11f, size.toFloat())
            base.copy(fontSize = fit.sp, lineHeight = (fit * 1.28f).sp)
        }
        Text(text, style = style, color = color)
    }
}
