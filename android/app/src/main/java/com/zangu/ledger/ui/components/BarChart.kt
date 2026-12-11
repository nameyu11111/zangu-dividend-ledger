package com.zangu.ledger.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zangu.ledger.ui.Fmt
import com.zangu.ledger.ui.theme.Palette

/** 月度收息柱状图：浅色轨道 + 主色柱，最高月份用金色强调。列宽不足时隐藏金额标签防重叠。 */
@Composable
fun MonthBarChart(data: List<Pair<String, Double>>, barHeight: Int = 86) {
    if (data.isEmpty()) return
    val max = (data.maxOfOrNull { it.second } ?: 0.0).coerceAtLeast(1.0)
    val maxIndex = data.indices.maxByOrNull { data[it].second } ?: -1
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val spacing = 6.dp
        val colWidth = (maxWidth - spacing * (data.size - 1)) / data.size
        val showValue = colWidth >= 22.dp
        val compactMonth = colWidth < 22.dp
        Row(
            Modifier
                .fillMaxWidth()
                .height((barHeight + 39).dp),
            horizontalArrangement = Arrangement.spacedBy(spacing),
            verticalAlignment = Alignment.Bottom
        ) {
            data.forEachIndexed { index, (label, value) ->
                val ratio = (value / max).toFloat().coerceIn(0f, 1f)
                Column(
                    Modifier.weight(1f).fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom
                ) {
                    Text(
                        if (showValue && value > 0) Fmt.yuan(value) else "",
                        fontSize = 8.5.sp,
                        color = Palette.Sub,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                        lineHeight = 11.sp
                    )
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Palette.Panel),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    if (value > 0) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .fillMaxHeight(ratio.coerceAtLeast(0.045f))
                                .background(
                                    if (index == maxIndex) Palette.Gold else Palette.Primary.copy(alpha = 0.78f)
                                )
                        )
                    }
                }
                Spacer(Modifier.height(7.dp))
                Text(
                    if (compactMonth) label.removeSuffix("月") else label,
                    fontSize = 9.5.sp,
                    color = Palette.Sub,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
        }
    }
}
