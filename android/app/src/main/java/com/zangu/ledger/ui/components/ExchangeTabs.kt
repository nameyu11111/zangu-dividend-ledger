package com.zangu.ledger.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zangu.ledger.domain.model.Exchange
import com.zangu.ledger.ui.theme.Palette

internal val LocalExchange = staticCompositionLocalOf { Exchange.CN }

/** 按报价币种查看，每次只在一个市场内合计。 */
@Composable
internal fun ExchangeTabs(selected: Exchange, onChange: (Exchange) -> Unit) {
    BoxWithConstraints(Modifier.widthIn(max = 640.dp).fillMaxWidth()
        .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
        .background(Palette.Line, RoundedCornerShape(14.dp)).padding(3.dp)) {
        val step = maxWidth / Exchange.entries.size
        val offset by animateDpAsState(step * selected.ordinal, tween(180), label = "选择市场")
        Box(Modifier.matchParentSize().offset { androidx.compose.ui.unit.IntOffset(offset.roundToPx(), 0) }) {
            Spacer(Modifier.width(step).fillMaxHeight().background(Palette.Card, RoundedCornerShape(11.dp)))
        }
        Row(Modifier.fillMaxWidth().selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
            Exchange.entries.forEach { market ->
                val active = selected == market
                val tint by animateColorAsState(if (active) Palette.Primary else Palette.Sub, tween(150), label = "市场")
                Row(Modifier.weight(1f).heightIn(min = 38.dp).clip(RoundedCornerShape(11.dp))
                    .selectable(active, role = Role.Tab, onClick = { onChange(market) }).padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    Text(market.title, color = tint, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(5.dp))
                    Text(market.currency, color = tint, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}
