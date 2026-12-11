package com.zangu.ledger.ui.screen

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zangu.ledger.domain.model.LedgerItem
import com.zangu.ledger.domain.model.YieldHit
import com.zangu.ledger.ui.Fmt
import com.zangu.ledger.ui.components.BottomSheet
import com.zangu.ledger.ui.components.SheetScroll
import com.zangu.ledger.ui.theme.NumStyle
import com.zangu.ledger.ui.theme.Palette

/**
 * 「达到加仓条件的标的」弹层（对齐网页版 showYieldTip）：
 * 每只一行 —— 现价、每股年派息、股息率 ≥ 阈值；已持仓的带「记录加仓」按钮，观望的没有。
 * 用户 2026-12-10 定：弹层里不放灰色的解释文字。
 */
@Composable
internal fun HitsSheet(
    hits: List<YieldHit>,
    items: List<LedgerItem>,
    onClose: () -> Unit,
    onAdd: (LedgerItem, Double) -> Unit
) {
    BottomSheet(
        title = "达到加仓条件的标的",
        confirmText = "关闭",
        onDismiss = onClose,
        onConfirm = onClose
    ) {
        SheetScroll {
            hits.forEach { h ->
                val item = if (h.isWatch) null else items.firstOrNull { it.code == h.code }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .border(BorderStroke(1.dp, Palette.Line), RoundedCornerShape(9.dp))
                        .padding(horizontal = 11.dp, vertical = 10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(h.name, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = Palette.Ink)
                                if (h.isWatch) {
                                    Text(
                                        "观望", fontSize = 10.sp, color = Palette.GoldDeep,
                                        modifier = Modifier
                                            .padding(start = 6.dp)
                                            .background(Palette.GoldSoft, RoundedCornerShape(4.dp))
                                            .padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                                Text(h.code, fontSize = 11.sp, color = Palette.Sub, modifier = Modifier.padding(start = 7.dp))
                            }
                            Spacer(Modifier.height(3.dp))
                            Text(
                                "现价 ${Fmt.price(h.price)} · 每股年派息 ${if (h.dps > 0) Fmt.price(h.dps) else "—"}",
                                style = NumStyle.copy(fontSize = 11.5.sp), color = Palette.Sub
                            )
                            Spacer(Modifier.height(2.dp))
                            val yCost = item?.takeIf { it.cost > 0 && h.dps > 0 }?.let { h.dps / it.cost }
                            Text(
                                "股息率 ${Fmt.pct(h.currentYield)} ≥ ${Fmt.threshold(h.threshold)}%" +
                                        (if (yCost != null) " · 成本股息率 ${Fmt.pct(yCost)}" else ""),
                                style = NumStyle.copy(fontSize = 11.5.sp), color = Palette.Sub
                            )
                        }
                        Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(start = 8.dp)) {
                            Text(
                                Fmt.pct(h.currentYield),
                                style = NumStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold),
                                color = Palette.Up
                            )
                            Text("现价股息率", fontSize = 10.5.sp, color = Palette.Sub)
                        }
                    }
                    if (item != null) {
                        Spacer(Modifier.height(9.dp))
                        Button(
                            onClick = { onAdd(item, h.price) },
                            modifier = Modifier.fillMaxWidth().height(36.dp),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(0.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Palette.Primary)
                        ) { Text("记录加仓", fontSize = 12.5.sp) }
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}
