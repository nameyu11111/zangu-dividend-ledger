package com.zangu.ledger.ui.components

import androidx.compose.animation.*
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zangu.ledger.ui.theme.Palette

/** 两个并列视图的选择器。滑块的尺寸跟随字体和可用宽度。 */
@Composable
internal fun SectionSwitch(first: String, second: String, onSecond: Boolean, select: (Boolean) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().background(Palette.Line, RoundedCornerShape(15.dp)).padding(4.dp)) {
        val half = maxWidth / 2
        val left by animateDpAsState(if (onSecond) half else 0.dp, tween(200), label = "分段滑块")
        Box(Modifier.matchParentSize().offset { androidx.compose.ui.unit.IntOffset(left.roundToPx(), 0) }) {
            Spacer(Modifier.width(half).fillMaxHeight().background(Palette.Card, RoundedCornerShape(11.dp)))
        }
        Row(Modifier.fillMaxWidth().selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
            listOf(first, second).forEachIndexed { index, label ->
                val active = onSecond == (index == 1)
                val color by animateColorAsState(if (active) Palette.Primary else Palette.Sub,
                    tween(175), label = "分段标签")
                Box(Modifier.weight(1f).heightIn(min = 42.dp).clip(RoundedCornerShape(11.dp))
                    .selectable(active, role = Role.Tab, onClick = { select(index == 1) })
                    .padding(horizontal = 6.dp, vertical = 7.dp), contentAlignment = Alignment.Center) {
                    Text(label, color = color, fontSize = 14.sp, lineHeight = 20.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
internal fun SectionPages(second: Boolean, modifier: Modifier = Modifier, content: @Composable (Boolean) -> Unit) {
    AnimatedContent(targetState = second, modifier = modifier, label = "分段内容",
        transitionSpec = {
            val direction = if (targetState) 1 else -1
            (fadeIn(tween(165, 35)) + slideInHorizontally(tween(210)) { direction * it / 12 })
                .togetherWith(fadeOut(tween(105)) + slideOutHorizontally(tween(165)) { -direction * it / 12 })
        }) { page -> content(page) }
}
