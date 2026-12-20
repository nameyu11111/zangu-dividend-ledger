package com.zangu.ledger.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zangu.ledger.ui.Fmt
import com.zangu.ledger.ui.theme.Palette

/** 月份整列可点，数值统一显示在图上方，避免细柱上金额被截断。 */
@Composable
fun MonthBarChart(data: List<Pair<String, Double>>, barHeight: Int = 86) {
    if (data.isEmpty()) return
    val peak = data.indices.maxByOrNull { data[it].second } ?: 0
    val max = data[peak].second
    if (max <= 0) {
        Text("暂无收息记录", color = Palette.Sub, fontSize = 14.sp, modifier = Modifier.padding(vertical = 14.dp))
        return
    }
    val unit = LocalExchange.current.unit
    var focus by rememberSaveable(data) { mutableIntStateOf(peak) }
    val active = focus.coerceIn(data.indices)
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { ready = true }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(data[active].first + if (active == peak) " · 最高" else " · 已收", fontSize = 13.sp,
            color = Palette.Primary, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            AnimatedContent(data[active].second, label = "选中月份的收息") { value ->
                Amount("${LocalExchange.current.sign}${Fmt.money(value)}", size = 17, color = Palette.PrimaryDeep)
            }
        }
    }
    Spacer(Modifier.height(14.dp))
    val scale = LocalDensity.current.fontScale
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        data.forEachIndexed { i, (label, value) ->
            val selected = i == active
            val ratio = if (value > 0) (value / max).toFloat().coerceIn(.035f, 1f) else 0f
            val fraction by animateFloatAsState(if (ready) ratio else 0f, tween(380, delayMillis = i * 13), label = "收息柱高")
            val color by animateColorAsState(if (selected) Palette.Primary else Palette.Structure3.copy(alpha = .7f),
                tween(170), label = "月份高亮")
            Column(Modifier.weight(1f).clip(RoundedCornerShape(6.dp))
                .selectable(selected, onClick = { focus = i })
                .semantics { contentDescription = "$label 收息 ${Fmt.money(value)} $unit" },
                horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.height(barHeight.dp).fillMaxWidth(.58f)
                    .clip(RoundedCornerShape(5.dp)).background(Palette.Panel),
                    contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.fillMaxWidth().fillMaxHeight(fraction).background(color, RoundedCornerShape(5.dp)))
                }
                Spacer(Modifier.height(7.dp))
                Text(label.removeSuffix("月"), color = if (selected) Palette.Primary else Palette.Sub,
                    fontSize = (if (scale > 1.15f) 9.5 else 11.0).sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
            }
        }
    }
}
