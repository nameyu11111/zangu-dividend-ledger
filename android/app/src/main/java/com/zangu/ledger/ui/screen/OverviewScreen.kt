package com.zangu.ledger.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zangu.ledger.domain.calc.Calc
import com.zangu.ledger.ui.Fmt
import com.zangu.ledger.ui.components.*
import com.zangu.ledger.ui.theme.NumStyle
import com.zangu.ledger.ui.theme.Palette
import com.zangu.ledger.ui.vm.LedgerViewModel
import com.zangu.ledger.ui.vm.UiState

/** 总览页：资产主卡、四项 KPI、目标进度、收息图表与持仓结构。 */
@Composable
fun OverviewScreen(vm: LedgerViewModel, onGoHoldings: () -> Unit = {}, onAddItem: () -> Unit = {}) {
    val st by vm.state.collectAsState()
    val scroll = rememberScrollState()
    var showHits by remember { mutableStateOf(false) }
    var addTarget by remember { mutableStateOf<Pair<String, Double>?>(null) }

    if (!st.loading && !st.hasData) {
        Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.TopCenter) {
            CardBox {
                EmptyHint("还没有持仓")
                Button(
                    onClick = onAddItem,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Palette.Primary)
                ) { Text("添加第一只持仓", fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
        return
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = 16.dp)
            .padding(bottom = 36.dp)
    ) {
        OverviewHero(st)

        Spacer(Modifier.height(14.dp))
        KpiGridCard(st)

        if (st.monthGoal > 0) {
            Spacer(Modifier.height(14.dp))
            GoalProgressCard(
                title = "月收息目标进度",
                amount = Fmt.moneyInt(st.totals.annualIncomeNet / 12) + " / " + Fmt.moneyInt(st.monthGoal) + " 元",
                progress = (Calc.goalProgress(st.totals.annualIncomeNet, st.monthGoal) ?: 0.0).toFloat(),
                color = Palette.Primary
            )
        }

        if (st.annualExpense > 0) {
            val cov = st.totals.annualIncome / st.annualExpense
            Spacer(Modifier.height(12.dp))
            GoalProgressCard(
                title = "股息覆盖年支出（FIRE 进度）",
                amount = Fmt.moneyInt(st.totals.annualIncome) + " / " + Fmt.moneyInt(st.annualExpense) + " 元",
                progress = cov.coerceIn(0.0, 1.0).toFloat(),
                color = Palette.Gold
            )
        }

        if (st.hits.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            InlineNotice(
                st.hits.take(2).joinToString("；") {
                    "${it.name}${if (it.isWatch) "（观望）" else ""} 现价 ${Fmt.price(it.price)}，股息率 ${Fmt.pct(it.currentYield)}"
                } + "，达到加仓条件",
                onClick = { showHits = true }
            )
        }

        val series = Calc.monthlySeries(st.dividends, 12)
        val maxM = series.maxOfOrNull { it.second } ?: 0.0
        SectionHead("近 12 个月收息") {
            Text("最高 ${Fmt.moneyInt(maxM)} 元", fontSize = 11.sp, color = Palette.Sub)
        }
        CardBox { MonthBarChart(series) }

        val top = st.items.map { item ->
            val dps = Calc.annualDps(item.code, st.dividends, st.divHist[item.code] ?: emptyList())
            Triple(item, dps * item.shares, dps)
        }.sortedByDescending { it.second }.take(3)
        if (top.any { it.second > 0 }) {
            SectionHead("谁在替你收息")
            CardBox {
                val sum = st.totals.annualIncome.takeIf { it > 0 } ?: 1.0
                top.forEachIndexed { index, (item, income, dps) ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RankBadge(index + 1)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    item.name,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Palette.Ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(item.code, fontSize = 11.sp, color = Palette.Sub, modifier = Modifier.padding(start = 6.dp))
                            }
                            Spacer(Modifier.height(3.dp))
                            Text(
                                "年化 ${Fmt.moneyInt(income)} 元 · 成本股息率 ${Fmt.pct(if (item.cost > 0) dps / item.cost else null)}",
                                fontSize = 11.sp,
                                color = Palette.Sub,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            Fmt.pct(income / sum, 0),
                            style = NumStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
                            color = Palette.PrimaryDeep
                        )
                    }
                }
            }
        }

        if (st.items.isNotEmpty()) {
            SectionHead("持仓结构") {
                TextButton(onClick = onGoHoldings, contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Text("查看持仓 ›", fontSize = 11.5.sp, color = Palette.Primary)
                }
            }
            CardBox { HoldingsWeight(st) }
        }
    }

    if (showHits) {
        HitsSheet(
            hits = st.hits, items = st.items,
            onClose = { showHits = false },
            onAdd = { item, price ->
                showHits = false
                addTarget = item.id to price
            }
        )
    }
    val addItem = st.items.firstOrNull { it.id == addTarget?.first }
    if (addTarget != null && addItem != null) {
        AddPositionSheet(addItem, vm, initialPrice = addTarget!!.second) { addTarget = null }
    }
}

private fun avgYieldOnCost(st: UiState): Double? {
    val cost = st.items.sumOf { it.cost * it.shares }
    if (cost <= 0) return null
    val income = st.items.sumOf { item ->
        val dps = Calc.annualDps(item.code, st.dividends, st.divHist[item.code] ?: emptyList())
        dps * item.shares
    }
    return income / cost
}

/** 带符号的缩位金额：+1.23万 / -5,200 */
private fun signedYuan(v: Double): String =
    (if (v >= 0) "+" else "-") + Fmt.yuan(kotlin.math.abs(v))

/** 四项 KPI 合并为一张白卡内 2×2 分格，格子间用细分割线，不再各自成卡。 */
@Composable
private fun KpiGridCard(st: UiState) {
    val line = Palette.Line.copy(alpha = 0.7f)
    CardBox {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            KpiGridCell("今年已收股息", Fmt.yuan(st.totals.paidThisYear), "元", Modifier.weight(1f))
            KpiGridVDiv()
            KpiGridCell("近 12 个月收息", Fmt.yuan(st.totals.paidLast365), "元", Modifier.weight(1f))
        }
        HorizontalDivider(color = line)
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            KpiGridCell("年化收息能力（税后）", Fmt.yuan(st.totals.annualIncomeNet), "元/年", Modifier.weight(1f))
            KpiGridVDiv()
            KpiGridCell("月均被动收入（税后）", Fmt.yuan(st.totals.annualIncomeNet / 12), "元/月", Modifier.weight(1f))
        }
    }
}

@Composable
private fun KpiGridCell(label: String, value: String, unit: String, modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = 14.dp, vertical = 13.dp)) {
        Text(label, fontSize = 11.sp, color = Palette.Sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                value,
                style = NumStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                color = Palette.Ink,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            if (unit.isNotBlank()) {
                Text(
                    unit,
                    fontSize = 10.sp,
                    color = Palette.Sub,
                    modifier = Modifier.padding(start = 3.dp, bottom = 1.dp),
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun KpiGridVDiv() {
    Box(Modifier.width(1.dp).fillMaxHeight().background(Palette.Line.copy(alpha = 0.7f)))
}

@Composable
private fun OverviewHero(st: UiState) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Palette.Primary)
            .padding(horizontal = 20.dp, vertical = 20.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("组合总市值", fontSize = 12.sp, color = Palette.OnPrimaryDim)
            Icon(Icons.Filled.PieChart, contentDescription = null, tint = Palette.OnPrimarySub, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.height(7.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text("¥", fontSize = 17.sp, color = Palette.OnPrimaryDim, modifier = Modifier.padding(bottom = 6.dp))
            Spacer(Modifier.width(4.dp))
            Text(
                Fmt.yuan(st.totals.marketValue),
                style = NumStyle.copy(fontSize = 30.sp, fontWeight = FontWeight.Bold),
                color = Color.White,
                maxLines = 1,
                softWrap = false
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HeroPnlChip(
                label = Fmt.dayLabelOf(if (st.quoteTime > 0) st.quoteTime else null),
                value = st.totals.dayPnl?.let { signedYuan(it) } ?: "—",
                positive = (st.totals.dayPnl ?: 0.0) >= 0,
                modifier = Modifier.weight(1f)
            )
            HeroPnlChip(
                label = "累计收益",
                value = signedYuan(st.totals.pnl) + "（" + Fmt.signedPct(st.totals.pnlPct) + "）",
                positive = st.totals.pnl >= 0,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            MiniStat("总成本", Fmt.yuan(st.totals.costValue), Modifier.weight(1f))
            HeroDivider()
            MiniStat("累计已收息", Fmt.yuan(st.totals.paidAll), Modifier.weight(1f))
            HeroDivider()
            MiniStat("成本股息率", Fmt.pct(avgYieldOnCost(st)), Modifier.weight(1f))
        }
    }
}

@Composable
private fun HeroPnlChip(label: String, value: String, positive: Boolean, modifier: Modifier = Modifier) {
    val color = if (positive) Palette.UpOnDark else Palette.DownOnDark
    Column(
        modifier
            .background(Palette.OnPrimaryPanel, RoundedCornerShape(13.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp)
    ) {
        Text(label, fontSize = 10.5.sp, color = Palette.OnPrimarySub)
        Spacer(Modifier.height(4.dp))
        Text(
            value,
            style = NumStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Bold),
            color = color,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun HeroDivider() {
    Box(Modifier.width(1.dp).height(30.dp).background(Palette.OnPrimaryLine))
}

@Composable
private fun MiniStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, fontSize = 10.5.sp, color = Palette.OnPrimarySub, maxLines = 1)
        Spacer(Modifier.height(4.dp))
        Text(
            value,
            style = NumStyle.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Bold),
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun GoalProgressCard(title: String, amount: String, progress: Float, color: Color) {
    CardBox {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 12.sp, color = Palette.Sub)
                Spacer(Modifier.height(5.dp))
                Text(
                    amount,
                    style = NumStyle.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold),
                    color = Palette.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                Fmt.pct(progress.toDouble(), 1),
                style = NumStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
                color = if (color == Palette.Gold) Palette.GoldDeep else Palette.PrimaryDeep,
                modifier = Modifier
                    .background(if (color == Palette.Gold) Palette.GoldSoft else Palette.PrimarySoft, RoundedCornerShape(9.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp)
            )
        }
        Spacer(Modifier.height(12.dp))
        ThinProgress(progress, color = color)
    }
}

@Composable
private fun RankBadge(rank: Int) {
    Box(
        Modifier.size(26.dp).background(if (rank == 1) Palette.GoldSoft else Palette.PrimarySoft, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            rank.toString(),
            style = NumStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
            color = if (rank == 1) Palette.GoldDeep else Palette.Primary
        )
    }
}

@Composable
private fun HoldingsWeight(st: UiState) {
    val rows = st.items.map { it to it.cost * it.shares }.filter { it.second > 0 }
    val total = rows.sumOf { it.second }
    if (total <= 0) {
        Text("暂无成本数据", fontSize = 12.sp, color = Palette.Sub)
        return
    }
    val colors = listOf(
        Palette.Structure1, Palette.Structure2, Palette.Structure3,
        Palette.Structure4, Palette.Structure5, Palette.Structure6
    )
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(Palette.Line)
        ) {
            rows.forEachIndexed { i, (_, cost) ->
                Box(
                    Modifier
                        .weight((cost / total).toFloat())
                        .fillMaxHeight()
                        .background(colors[i % colors.size])
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        rows.take(6).forEachIndexed { i, (item, cost) ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(8.dp).background(colors[i % colors.size], RoundedCornerShape(3.dp)))
                Spacer(Modifier.width(8.dp))
                Text(
                    item.name,
                    fontSize = 12.5.sp,
                    color = Palette.Ink,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(Fmt.pct(cost / total, 1), style = NumStyle.copy(fontSize = 12.sp), color = Palette.Sub)
            }
        }
        if (rows.size > 6) {
            Text("+${rows.size - 6} 只", fontSize = 11.sp, color = Palette.Sub, modifier = Modifier.padding(top = 3.dp))
        }
    }
}
