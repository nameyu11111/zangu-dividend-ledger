package com.zangu.ledger.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zangu.ledger.ui.theme.Palette

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SectionHead(title: String, action: (@Composable () -> Unit)? = null) {
    FlowRow(Modifier.fillMaxWidth().padding(top = 17.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween) {
        Text(title, fontSize = 16.sp, color = Palette.Ink, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.CenterVertically).semantics { heading() })
        if (action != null) Box(Modifier.align(Alignment.CenterVertically)) { action() }
    }
}

/**
 * 白卡容器。点击反馈刻意不用圆形涟漪，避免整宽卡片出现圆罩；
 * 裁剪 → 背景 → 边框 → 点击 → 内边距的顺序不要调整。
 */
@Composable
fun CardBox(
    modifier: Modifier = Modifier,
    color: Color = Palette.Card,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val bg = if (onClick != null && pressed) color.pressTint() else color
    val shape = RoundedCornerShape(18.dp)

    Column(
        Modifier
            .fillMaxWidth()
            .then(modifier)
            .clip(shape)
            .background(bg)
            .border(1.dp, if (color == Palette.Card) Palette.Line else color.pressTint(), shape)
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interaction,
                        indication = null,
                        onClick = onClick
                    )
                } else Modifier
            )
            .padding(16.dp),
        content = content
    )
}

private fun Color.pressTint(): Color =
    if (this == Palette.Card) Palette.CardPressed else Palette.PanelPressed

/** 指标卡；需要下钻时传 [onClick]，不要在外层 modifier 另加 clickable。 */
@Composable
fun KpiCell(
    label: String,
    value: String,
    unit: String,
    modifier: Modifier = Modifier,
    valueColor: Color = Palette.Ink,
    note: String? = null,
    valueSize: TextUnit = 19.sp,
    onClick: (() -> Unit)? = null
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (onClick != null && pressed) Palette.CardPressed else Palette.Card)
            .border(1.dp, Palette.Line, shape)
            .then(
                if (onClick != null) Modifier.clickable(
                    interactionSource = interaction,
                    indication = null,
                    onClick = onClick
                ) else Modifier
            )
            .padding(horizontal = 14.dp, vertical = 13.dp)
    ) {
        Text(
            label,
            fontSize = 11.5.sp,
            color = Palette.Sub,
            lineHeight = 16.sp
        )
        Spacer(Modifier.height(6.dp))
        Amount(value + if (unit.isBlank()) "" else " $unit", size = valueSize.value.toInt(), color = valueColor)
        if (note != null) {
            Spacer(Modifier.height(4.dp))
            Text(note, fontSize = 10.5.sp, color = Palette.PrimaryMuted, lineHeight = 14.sp)
        }
    }
}

/** 细进度条，用 Canvas 避免小数权重在部分组合下被算成 0 宽。 */
@Composable
fun ThinProgress(progress: Float, color: Color = Palette.Primary, height: Int = 6) {
    val target = if (progress.isFinite()) progress.coerceIn(0f, 1f) else 0f
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { started = true }
    val animated = animateFloatAsState(if (started) target else 0f, tween(420), label = "目标进度")
    Canvas(Modifier.fillMaxWidth().height(height.dp).semantics {
        progressBarRangeInfo = ProgressBarRangeInfo(target, 0f..1f)
    }) {
        val frac = animated.value
        val h = size.height
        val r = h / 2f
        drawRoundRect(
            color = Palette.Line,
            size = androidx.compose.ui.geometry.Size(size.width, h),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r)
        )
        if (frac > 0f) {
            drawRoundRect(
                color = color,
                size = androidx.compose.ui.geometry.Size(size.width * frac, h),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r)
            )
        }
    }
}

/** 空态只保留状态本身，不放解释或引导小字。 */
@Composable
fun EmptyHint(title: String) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 30.dp, horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Palette.Ink2)
    }
}

/** 达标提示条：金色只用于提醒，不与涨跌色混用。 */
@Composable
fun InlineNotice(text: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Palette.GoldSoft)
            .border(1.dp, Palette.Gold.copy(alpha = 0.18f), RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(4.dp).height(18.dp).background(Palette.Gold, RoundedCornerShape(2.dp)))
        Spacer(Modifier.width(10.dp))
        Text(text, fontSize = 12.5.sp, color = Palette.Ink2, modifier = Modifier.weight(1f), lineHeight = 18.sp)
        TextButton(onClick = onClick, modifier = Modifier.widthIn(min = 48.dp)) {
            Text("查看", fontSize = 12.sp, color = Palette.Primary, fontWeight = FontWeight.SemiBold)
        }
    }
}
