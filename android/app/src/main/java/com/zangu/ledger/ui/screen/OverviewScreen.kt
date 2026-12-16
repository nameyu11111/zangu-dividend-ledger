package com.zangu.ledger.ui.screen

import com.zangu.ledger.ui.components.LocalExchange
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material3.IconButton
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
fun OverviewScreen(vm: LedgerViewModel, onGoHoldings: () -> Unit = {}) {
    val st by vm.state.collectAsState()
    val scroll = rememberScrollState()
    var showHits by remember { mutableStateOf(false) }
    var addTarget by remember { mutableStateOf<Pair<String, Double>?>(null) }

    var firstItem by remember { mutableStateOf(false) }
    if (!st.loading && !st.hasData && st.dividends.isEmpty()) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 16.dp)) {
            OverviewHero(st)
            Spacer(Modifier.height(14.dp))
            CardBox {
                Column(Modifier.fillMaxWidth().padding(vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Outlined.AccountBalanceWallet, null, tint = Palette.Primary, modifier = Modifier.size(32.dp))
                    Spacer(Modifier.height(12.dp))
                    Text("记下第一笔持仓", fontSize = 18.sp, color = Palette.Ink, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(20.dp))
                    ScreenshotEntry(vm, st, false)
                    TextButton(onClick = { firstItem = true }) { Text("手动添加持仓") }
                }
            }
        }
        if (firstItem) ItemFormSheet(vm, null) { firstItem = false }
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

        Spacer(Modifier.height(12.dp))
        KpiGridCard(st)
        if (st.monthGoal > 0 || st.annualExpense > 0) {
            Spacer(Modifier.height(12.dp))
            CardBox {
                if (st.monthGoal > 0) GoalLine("月收息目标", st.totals.annualIncomeNet / 12, st.monthGoal, Palette.Primary)
                if (st.annualExpense > 0) {
                    if (st.monthGoal > 0) Spacer(Modifier.height(14.dp))
                    GoalLine("年度支出覆盖", st.totals.annualIncomeNet, st.annualExpense, Palette.Gold)
                }
            }
        }

        if (st.hits.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            InlineNotice(
                "股息率达标 ${st.hits.size} 只  ·  " + st.hits.take(2).joinToString("、") {
                    "${it.name} ${Fmt.pct(it.currentYield)}"
                } + (if (st.hits.size > 2) " 等" else ""),
                onClick = { showHits = true }
            )
        }

        val series = remember(st.dividends) { Calc.monthlySeries(st.dividends, 12) }
        SectionHead("近 12 个月收息") {
            Text("税后 · ${LocalExchange.current.unit}", fontSize = 12.sp, color = Palette.Sub)
        }
        CardBox { MonthBarChart(series) }

        val top = st.items.filter { it.isHolding }.map { item ->
            val dps = Calc.annualDps(item.code, st.dividends, st.divHist[item.code] ?: emptyList())
            Triple(item, dps * item.shares * Calc.afterTaxFactor(item), dps)
        }.sortedByDescending { it.second }.take(3)
        if (top.any { it.second > 0 }) {
            SectionHead("收息贡献") { Text("年化税后", color = Palette.Sub, fontSize = 12.sp) }
            CardBox {
                val sum = st.totals.annualIncomeNet.takeIf { it > 0 } ?: 1.0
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
                                "年化 ${Fmt.moneyInt(income)} ${LocalExchange.current.unit} · 成本股息率 ${Fmt.pct(if (item.cost > 0) dps / item.cost else null)}",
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

        if (st.items.any { it.isHolding }) {
            SectionHead("持仓成本分布") {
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
    if (cost <= 0 || (st.divHist.isEmpty() && st.dividends.isEmpty())) return null
    val income = st.items.sumOf { item ->
        val dps = Calc.annualDps(item.code, st.dividends, st.divHist[item.code] ?: emptyList())
        dps * item.shares
    }
    return income / cost
}

/** 带符号的缩位金额：+1.23万 / -5,200 */
private fun signedYuan(v: Double): String =
    (if (v >= 0) "+" else "-") + Fmt.yuan(kotlin.math.abs(v))

@Composable
private fun KpiGridCard(st: UiState) {
    CardBox {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            KpiGridCell("今年已收", st.totals.paidThisYear, Modifier.weight(1f))
            KpiGridCell("近 12 个月已收", st.totals.paidLast365, Modifier.weight(1f))
        }
        HorizontalDivider(Modifier.padding(vertical = 13.dp), color = Palette.Line)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            KpiGridCell("年化收息 · 税后", st.totals.annualIncomeNet, Modifier.weight(1f), Palette.Primary)
            KpiGridCell("月均收息 · 税后", st.totals.annualIncomeNet / 12, Modifier.weight(1f), Palette.Primary)
        }
    }
}

@Composable
private fun KpiGridCell(label: String, value: Double, modifier: Modifier, color: Color = Palette.Ink) {
    Column(modifier) {
        Text(label, fontSize = 12.sp, color = Palette.Sub)
        Spacer(Modifier.height(4.dp))
        Amount("${LocalExchange.current.sign}${Fmt.money(value)}", size = 19, color = color)
    }
}

/** 主卡右上角使用静态日出线稿，和行情曲线区分。 */
@Composable
private fun Horizon(modifier: Modifier) {
    Canvas(modifier) {
        drawCircle(Palette.GoldOnDark, radius = size.height * .115f,
            center = Offset(size.width * .66f, size.height * .32f))
        repeat(8) { i ->
            val y = size.height * (.57f + i * .046f)
            val path = Path().apply {
                moveTo(0f, y)
                cubicTo(size.width * .3f, y - size.height * .38f, size.width * .49f,
                    y + size.height * .36f, size.width, y - size.height * .18f)
            }
            drawPath(path, Palette.OnPrimaryDim.copy(alpha = .34f - i * .037f), style = Stroke(width = .9.dp.toPx()))
        }
    }
}

@Composable
private fun OverviewHero(st: UiState) {
    val total = st.totals
    val held = st.items.filter { it.isHolding }
    val live = held.count { (st.quotes[it.code]?.price ?: 0.0) > 0 || (it.manualPrice ?: 0.0) > 0 }
    val full = live == held.size
    val manual = held.any { (st.quotes[it.code]?.price ?: 0.0) <= 0 && (it.manualPrice ?: 0.0) > 0 }
    val narrow = LocalDensity.current.fontScale > 1.2f
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Palette.PrimaryDeep)) {
        Horizon(Modifier.width(if (narrow) 78.dp else 106.dp).height(72.dp).align(Alignment.TopEnd))
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 17.dp)) {
            Text(when {
                full && manual -> "组合估值 · 含备用价（${LocalExchange.current.unit}）"
                full -> "组合总市值（${LocalExchange.current.unit}）"
                live == 0 -> "组合估值 · 按成本（${LocalExchange.current.unit}）"
                else -> "组合估值 · 部分按成本（${LocalExchange.current.unit}）"
            }, fontSize = 12.sp, color = Palette.OnPrimaryDim)
            Spacer(Modifier.height(5.dp))
            AnimatedContent(total.marketValue, label = "组合市值更新") { value ->
                Amount(Fmt.money(value), modifier = Modifier.fillMaxWidth(.76f), size = 32, color = Color.White)
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                val date = Fmt.dayLabelOf(st.quoteTime.takeIf { it > 0 })
                HeroPnl(if (date == "涨跌") "日涨跌" else "$date 涨跌", total.dayPnl, Modifier.weight(1f))
                HeroPnl("持仓浮盈亏", total.pnl.takeIf { live > 0 }, Modifier.weight(1.3f),
                    total.pnlPct.takeIf { live > 0 })
            }
            HorizontalDivider(Modifier.padding(vertical = 14.dp), color = Palette.OnPrimaryLine)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MiniStat("总成本", Fmt.yuan(total.costValue), Modifier.weight(1f))
                MiniStat("累计已收", Fmt.yuan(total.paidAll), Modifier.weight(1f))
                MiniStat("成本股息率", Fmt.pct(avgYieldOnCost(st)), Modifier.weight(1f))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeroPnl(label: String, value: Double?, modifier: Modifier, ratio: Double? = null) {
    val tint = when {
        value == null || value == 0.0 -> Palette.OnPrimaryDim
        value > 0 -> Palette.UpOnDark
        else -> Palette.DownOnDark
    }
    Column(modifier) {
        Text(label, fontSize = 12.sp, color = Palette.OnPrimarySub)
        Spacer(Modifier.height(4.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Amount(when (value) { null -> "—"; 0.0 -> "0"; else -> signedYuan(value) }, size = 17, color = tint)
            if (ratio != null) Text(if (ratio == 0.0) "0.00%" else Fmt.signedPct(ratio), fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold, color = tint, modifier = Modifier.align(Alignment.CenterVertically))
        }
    }
}

@Composable
private fun MiniStat(label: String, value: String, modifier: Modifier) {
    Column(modifier) {
        Text(label, fontSize = 11.5.sp, color = Palette.OnPrimarySub)
        Spacer(Modifier.height(4.dp))
        Amount(value, size = 15, color = Color.White, weight = FontWeight.SemiBold)
    }
}

@Composable
private fun GoalLine(title: String, value: Double, goal: Double, tint: Color) {
    val progress = (value / goal).coerceIn(0.0, 1.0)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = Palette.Ink2, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        Text("${Fmt.yuan(value)} / ${Fmt.yuan(goal)} ${LocalExchange.current.unit}", fontSize = 12.sp, color = Palette.Sub)
        Spacer(Modifier.width(10.dp))
        Text(Fmt.pct(progress, 1), color = if (tint == Palette.Gold) Palette.GoldDeep else Palette.Primary,
            fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
    Spacer(Modifier.height(7.dp))
    ThinProgress(progress.toFloat(), tint)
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
