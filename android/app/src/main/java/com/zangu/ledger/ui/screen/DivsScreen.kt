package com.zangu.ledger.ui.screen

import com.zangu.ledger.domain.model.Exchange
import com.zangu.ledger.ui.components.LocalExchange
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zangu.ledger.domain.calc.Calc
import com.zangu.ledger.domain.model.Dividend
import com.zangu.ledger.domain.model.ForecastEvent
import com.zangu.ledger.ui.Fmt
import com.zangu.ledger.ui.components.*
import com.zangu.ledger.ui.theme.NumStyle
import com.zangu.ledger.ui.theme.Palette
import com.zangu.ledger.ui.vm.LedgerViewModel
import com.zangu.ledger.ui.vm.UiState
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * S5 分红页（对齐网页版 viewDivs）：
 * 三个可点 KPI（今年已收 / 明年预估 / 累计已收）→ 下钻（按年 → 按标的 → 逐笔）
 * 年份切换 + 12 月柱状图 + 明细（可编辑/删除）+ 记一笔 + 从东方财富拉取。
 *
 * 版式约定：页面和弹层里不放灰色的解释 / 引导小字，只留数据、标签和操作。
 */
@Composable
fun DivsScreen(vm: LedgerViewModel) {
    val st by vm.state.collectAsState()
    val thisYear = remember { Calendar.getInstance().get(Calendar.YEAR) }
    val nextYear = thisYear + 1
    val years = remember(st.dividends) {
        val ys = st.dividends.map { it.payDate.take(4).toIntOrNull() ?: thisYear }.distinct().sorted()
        (ys + thisYear).distinct().sorted()
    }
    var year by rememberSaveable { mutableIntStateOf(thisYear) }
    var showAdd by remember { mutableStateOf(false) }
    var editTarget by remember { mutableStateOf<Dividend?>(null) }
    var drill by remember { mutableStateOf<Drill?>(null) }

    val ofYear = st.dividends.filter { it.payDate.startsWith(year.toString()) }
    val series = remember(ofYear, year) {
        (1..12).map { m ->
            val key = String.format(Locale.US, "%d-%02d", year, m)
            (m.toString() + "月") to ofYear.filter { it.payDate.startsWith(key) }.sumOf { it.net }
        }
    }
    val total = series.sumOf { it.second }

    // 明年预估：逐笔推算落在明年的派息，按「派息日当天各批次持有天数」扣税（对齐网页版 nextYearData）
    val nextEvents = remember(st.items, st.dividends, st.divHist) {
        st.items.flatMap { Calc.forecastInYear(it, st.dividends, st.divHist[it.code] ?: emptyList(), nextYear) }
    }
    // 最近一笔预估到账（历史节奏推算，不是公告）
    val upcoming = remember(st.items, st.dividends, st.divHist) {
        Calc.upcomingDividends(st.items, st.dividends, st.divHist).firstOrNull()
    }

    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)) {
            // 三个 KPI（可点下钻）：>=360dp 一行三列，窄屏两列 + 第三张整行，避免 360dp 截断。
            // 注意 BoxWithConstraints 是 Box，窄屏分支必须显式用 Column 垂直排列，否则三张卡会互相覆盖。
            item {
                BoxWithConstraints {
                    if (maxWidth >= 348.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            KpiCell(
                                "$thisYear 已收", Fmt.yuan(st.totals.paidThisYear), LocalExchange.current.unit,
                                valueSize = 17.sp,
                                modifier = Modifier.weight(1f),
                                note = "查看明细 ›",
                                onClick = { drill = Drill.ThisYear }
                            )
                            KpiCell(
                                "$nextYear 预估",
                                if (nextEvents.isEmpty()) "—" else Fmt.yuan(nextEvents.sumOf { it.net }),
                                if (nextEvents.isEmpty()) "" else LocalExchange.current.unit,
                                valueSize = 17.sp,
                                modifier = Modifier.weight(1f),
                                note = "历史推算 ›",
                                onClick = { drill = Drill.Forecast }
                            )
                            KpiCell(
                                "累计已收", Fmt.yuan(st.totals.paidAll), LocalExchange.current.unit,
                                valueSize = 17.sp,
                                modifier = Modifier.weight(1f),
                                note = "查看明细 ›",
                                onClick = { drill = Drill.AllYears }
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                KpiCell(
                                    "$thisYear 已收", Fmt.yuan(st.totals.paidThisYear), LocalExchange.current.unit,
                                    valueSize = 17.sp,
                                    modifier = Modifier.weight(1f),
                                    note = "查看明细 ›",
                                    onClick = { drill = Drill.ThisYear }
                                )
                                KpiCell(
                                    "$nextYear 预估",
                                    if (nextEvents.isEmpty()) "—" else Fmt.yuan(nextEvents.sumOf { it.net }),
                                    if (nextEvents.isEmpty()) "" else LocalExchange.current.unit,
                                    valueSize = 17.sp,
                                    modifier = Modifier.weight(1f),
                                    note = "历史推算 ›",
                                    onClick = { drill = Drill.Forecast }
                                )
                            }
                            KpiCell(
                                "累计已收", Fmt.yuan(st.totals.paidAll), LocalExchange.current.unit,
                                valueSize = 17.sp,
                                modifier = Modifier.fillMaxWidth(),
                                note = "查看明细 ›",
                                onClick = { drill = Drill.AllYears }
                            )
                        }
                    }
                }
            }

            item {
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    Button(
                        onClick = { showAdd = true },
                        modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 9.dp),
                        shape = RoundedCornerShape(9.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Palette.Primary)
                    ) { Text("＋ 记一笔分红", fontSize = 13.sp) }
                    OutlinedButton(
                        onClick = { if (st.exchange == Exchange.CN) vm.autoRecordDividends(false, vm::toast) else vm.syncDivHist(vm::toast) },
                        modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 9.dp),
                        shape = RoundedCornerShape(9.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Palette.Ink2),
                        border = BorderStroke(1.dp, Palette.Line2)
                    ) { Text(if (st.exchange == Exchange.CN) "从东方财富拉取" else "同步派息史", fontSize = 13.sp) }
                }
            }

            upcoming?.let { next ->
                item {
                    SectionHead("下一笔预估到账") {
                        Text(
                            "历史推算",
                            fontSize = 10.5.sp,
                            color = Palette.GoldDeep,
                            modifier = Modifier
                                .background(Palette.GoldSoft, RoundedCornerShape(6.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    CardBox {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(next.name, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Palette.Ink)
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    "${next.code} · ${next.event.date}",
                                    style = NumStyle.copy(fontSize = 11.5.sp),
                                    color = Palette.Sub
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    Fmt.moneyInt(next.event.net) + " ${LocalExchange.current.unit}",
                                    style = NumStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold),
                                    color = Palette.PrimaryDeep
                                )
                                Text("税后", fontSize = 10.5.sp, color = Palette.Sub)
                            }
                        }
                    }
                }
            }

            item {
                SectionHead("收息日历") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { years.filter { it < year }.maxOrNull()?.let { year = it } },
                            enabled = years.any { it < year },
                            modifier = Modifier.size(48.dp)
                        ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "上一年") }
                        Text("$year 年", fontSize = 12.5.sp, color = Palette.Sub)
                        IconButton(
                            onClick = { years.filter { it > year }.minOrNull()?.let { year = it } },
                            enabled = years.any { it > year },
                            modifier = Modifier.size(48.dp)
                        ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "下一年") }
                    }
                }
                CardBox {
                    key(year) { MonthBarChart(series) }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier.fillMaxWidth().background(Palette.Panel, RoundedCornerShape(9.dp)).padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("$year 年合计 · ${ofYear.size} 笔", fontSize = 12.sp, color = Palette.Sub,
                            modifier = Modifier.weight(1f).padding(end = 6.dp))
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                            Amount(Fmt.money(total) + " ${LocalExchange.current.unit}", size = 14, color = Palette.PrimaryDeep)
                        }
                    }
                }
            }

            item { SectionHead("分红明细") }

            if (ofYear.isEmpty()) {
                item { CardBox { EmptyHint("暂无记录") } }
            } else {
                items(ofYear, key = { it.id }) { d ->
                    CardBox(Modifier.padding(bottom = 9.dp), onClick = { editTarget = d }) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(d.name, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Palette.Ink)
                                    Text(d.code, fontSize = 11.sp, color = Palette.Sub, modifier = Modifier.padding(start = 7.dp))
                                    if (d.source == "eastmoney") {
                                        Text(
                                            "自动", fontSize = 9.5.sp, color = Palette.GoldDeep,
                                            modifier = Modifier.padding(start = 6.dp)
                                                .background(Palette.GoldSoft, RoundedCornerShape(3.dp))
                                                .padding(horizontal = 4.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "${d.payDate} · 每股 ${Fmt.price(d.perShare)} × ${Fmt.shares(d.shares)} 股 · " +
                                            if (d.taxRate > 0) "税 ${Fmt.inputNum(d.taxRate)}%" else "免税",
                                    fontSize = 11.sp, color = Palette.Sub
                                )
                            }
                            Text(
                                Fmt.money(d.net),
                                style = NumStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold),
                                color = Palette.Ink
                            )
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(70.dp)) }
        }
    }

    if (showAdd) AddDividendSheet(vm) { showAdd = false }

    editTarget?.let { d -> EditDividendSheet(vm, d) { editTarget = null } }

    drill?.let { mode ->
        DrillSheet(vm, mode, thisYear) { drill = null }
    }
}

// ===================== 编辑分红（对齐网页版 editDiv） =====================

@Composable
private fun EditDividendSheet(vm: LedgerViewModel, d: Dividend, onClose: () -> Unit) {
    var payDate by remember(d.id) { mutableStateOf(d.payDate) }
    var perShare by remember(d.id) { mutableStateOf(Fmt.inputNum(d.perShare)) }
    var shares by remember(d.id) { mutableStateOf(Fmt.inputNum(d.shares)) }
    var tax by remember(d.id) { mutableStateOf(if (d.taxRate > 0) Fmt.inputNum(d.taxRate) else "") }
    // 除权日与到账日相同就不回填，留空表示「同到账日期」
    var exDate by remember(d.id) { mutableStateOf(if (d.exDate.isBlank() || d.exDate == d.payDate) "" else d.exDate) }
    var confirmDelete by remember { mutableStateOf(false) }

    val ps = Fmt.toNum(perShare) ?: 0.0
    val sh = Fmt.toNum(shares) ?: 0.0
    val t = Fmt.toNum(tax) ?: 0.0
    val payOk = Calc.isValidDate(Fmt.date(payDate))
    val exOk = exDate.isBlank() || Calc.isValidDate(Fmt.date(exDate))
    val ok = ps > 0 && sh > 0 && payOk && exOk

    BottomSheet(
        title = "编辑分红 · ${d.name}", confirmText = "保存", confirmEnabled = ok,
        onDismiss = onClose,
        onConfirm = {
            val pay = Fmt.date(payDate)
            val ex = Fmt.date(exDate).ifBlank { pay }
            vm.updateDividend(d, pay, ex, ps, sh, t) {
                vm.toast("已保存")
                onClose()
            }
        }
    ) {
        SheetScroll {
            Field("到账日期", payDate, { payDate = it })
            Field("每股派息（${LocalExchange.current.unit}）", perShare, { perShare = it }, numeric = true)
            Field("计息股数", shares, { shares = it }, numeric = true)
            Field("红利税率（%）", tax, { tax = it }, numeric = true)
            Field("除权除息日", exDate, { exDate = it }, placeholder = "同到账日期")
            if (ok) {
                Text(
                    "税后到账 ${Fmt.money(ps * sh * (1 - t / 100))} ${LocalExchange.current.unit}",
                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Palette.PrimaryDeep
                )
            }
            Spacer(Modifier.height(6.dp))
            TextButton(onClick = { confirmDelete = true }) {
                Text("删除这笔", fontSize = 12.5.sp, color = Palette.Up)
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除这笔分红？", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = { Text("删除后不可恢复。", fontSize = 13.sp, lineHeight = 19.sp) },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteDividend(d) { vm.toast("已删除这笔分红") }
                    onClose()
                }) { Text("删除", color = Palette.Up) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("取消", color = Palette.Sub) }
            },
            containerColor = Palette.Card
        )
    }
}

// ===================== 下钻 =====================

private sealed class Drill {
    object ThisYear : Drill()      // 今年已收 → 按标的（已收 + 剩余预估）
    object Forecast : Drill()      // 明年预估 → 按标的 → 逐笔
    object AllYears : Drill()      // 累计已收 → 按年
}

/** 每只标的落在某一年的逐笔预估：code → 事件列表 */
private fun forecastByCode(st: UiState, year: Int): Map<String, List<ForecastEvent>> =
    st.items.associate { it.code to Calc.forecastInYear(it, st.dividends, st.divHist[it.code] ?: emptyList(), year) }

@Composable
private fun DrillSheet(vm: LedgerViewModel, mode: Drill, thisYear: Int, onClose: () -> Unit) {
    val st by vm.state.collectAsState()
    var level2 by remember { mutableStateOf<String?>(null) }   // 年 或 标的代码

    val title = when {
        level2 != null && mode is Drill.AllYears -> "$level2 年 · 各只已收"
        level2 != null && mode is Drill.ThisYear ->
            (st.items.firstOrNull { it.code == level2 }?.name ?: "某只") + " · $thisYear 收息"
        level2 != null && mode is Drill.Forecast ->
            (st.items.firstOrNull { it.code == level2 }?.name ?: "某只") + " · ${thisYear + 1} 预估"
        mode is Drill.ThisYear -> "$thisYear 年 · 已收明细"
        mode is Drill.Forecast -> "${thisYear + 1} 年 · 预估明细"
        else -> "累计已收 · 按年份"
    }

    val thisFc = remember(st.items, st.dividends, st.divHist) { forecastByCode(st, thisYear) }
    val nextFc = remember(st.items, st.dividends, st.divHist) { forecastByCode(st, thisYear + 1) }

    // 下钻到第二层时，系统返回键先回上一层，再关弹层
    BackHandler(enabled = level2 != null) { level2 = null }

    BottomSheet(
        title = title,
        confirmText = "关闭",
        onDismiss = onClose,
        onConfirm = onClose
    ) {
        if (level2 != null) {
            TextButton(onClick = { level2 = null }, contentPadding = PaddingValues(0.dp)) {
                Text("‹ 返回", fontSize = 12.5.sp, color = Palette.Primary)
            }
        }
        SheetScroll {
            when {
                mode is Drill.AllYears && level2 == null -> AllYearsList(st, onPick = { level2 = it })
                mode is Drill.AllYears && level2 != null -> YearStocksList(st, level2!!)
                mode is Drill.ThisYear && level2 == null ->
                    ThisYearByStock(st, thisYear, thisFc, onPick = { level2 = it })
                mode is Drill.ThisYear && level2 != null ->
                    StockDetail(st, level2!!, thisYear, actual = true, fc = thisFc)
                mode is Drill.Forecast && level2 == null ->
                    ForecastByStock(st, nextFc, onPick = { level2 = it })
                mode is Drill.Forecast && level2 != null ->
                    StockDetail(st, level2!!, thisYear + 1, actual = false, fc = nextFc)
            }
        }
    }
}

@Composable
private fun AllYearsList(st: UiState, onPick: (String) -> Unit) {
    val byYear = st.dividends.groupBy { it.payDate.take(4) }.toSortedMap(compareByDescending { it })
    if (byYear.isEmpty()) {
        EmptyHint("还没有任何分红记录")
        return
    }
    byYear.forEach { (y, list) ->
        RowItem(
            title = "${y} 年",
            sub = "${list.size} 笔",
            value = Fmt.moneyInt(list.sumOf { it.net }),
            tail = "各只 ›",
            onClick = { onPick(y) }
        )
    }
    Spacer(Modifier.height(8.dp))
    TotalLine("累计合计（${st.dividends.size} 笔）", st.dividends.sumOf { it.net })
}

@Composable
private fun YearStocksList(st: UiState, year: String) {
    val list = st.dividends.filter { it.payDate.startsWith(year) }
    val byCode = list.groupBy { it.code }
    if (byCode.isEmpty()) {
        EmptyHint("这一年没有记录")
        return
    }
    byCode.entries.sortedByDescending { it.value.sumOf { d -> d.net } }.forEach { (code, ds) ->
        RowItem(
            title = ds.first().name,
            sub = code + " · ${ds.size} 笔 · 最近 " + (ds.maxOfOrNull { it.payDate }?.take(10)?.drop(5) ?: ""),
            value = Fmt.moneyInt(ds.sumOf { it.net }),
            tail = "逐笔 ›",
            onClick = null
        )
        ds.sortedByDescending { it.payDate }.forEach { d -> DividendLine(d) }
    }
    Spacer(Modifier.height(8.dp))
    TotalLine("$year 年合计（${list.size} 笔）", list.sumOf { it.net })
}

/** 今年已收 → 按标的：已收 = 实际入账；剩余 = 按派息史推算今年还没到的那几笔（对齐网页版 showRecvDetail） */
@Composable
private fun ThisYearByStock(
    st: UiState, year: Int, fc: Map<String, List<ForecastEvent>>, onPick: (String) -> Unit
) {
    val rows = st.items.map { item ->
        val recv = st.dividends.filter { it.code == item.code && it.payDate.startsWith(year.toString()) }
            .sumOf { it.net }
        Triple(item, recv, fc[item.code] ?: emptyList())
    }.filter { it.second > 0.5 || it.third.isNotEmpty() }
    if (rows.isEmpty()) {
        EmptyHint("还没有今年的数据")
        return
    }
    rows.sortedByDescending { r -> r.second + r.third.sumOf { it.net } }.forEach { (item, recv, left) ->
        RowItem(
            title = item.name,
            sub = "${item.code} · 已收 ${Fmt.moneyInt(recv)} · 剩余 ${Fmt.moneyInt(left.sumOf { it.net })}" +
                    if (left.isNotEmpty()) "（${left.size} 笔）" else "",
            value = Fmt.moneyInt(recv + left.sumOf { it.net }),
            tail = "全年 ›",
            onClick = { onPick(item.code) }
        )
    }
    Spacer(Modifier.height(8.dp))
    val r = rows.sumOf { it.second }
    val l = rows.sumOf { row -> row.third.sumOf { it.net } }
    TotalLine("全年合计", r + l, sub = "已收 ${Fmt.moneyInt(r)} · 剩余 ${Fmt.moneyInt(l)}")
}

/** 明年预估 → 按标的（对齐网页版 showEstDetail） */
@Composable
private fun ForecastByStock(st: UiState, fc: Map<String, List<ForecastEvent>>, onPick: (String) -> Unit) {
    val rows = fc.filter { it.value.isNotEmpty() }
    if (rows.isEmpty()) {
        EmptyHint("还估不出来")
        return
    }
    rows.entries.sortedByDescending { it.value.sumOf { e -> e.net } }.forEach { (code, evs) ->
        val gross = evs.sumOf { it.gross }
        val net = evs.sumOf { it.net }
        val tax = gross - net
        RowItem(
            title = st.items.firstOrNull { it.code == code }?.name ?: code,
            sub = "$code · ${evs.size} 笔 · 毛 ${Fmt.moneyInt(gross)}" +
                    if (tax > 0.5) " · 扣税 ${Fmt.moneyInt(tax)}" else " · 免税",
            value = Fmt.moneyInt(net),
            tail = "到手 ›",
            onClick = { onPick(code) }
        )
    }
    Spacer(Modifier.height(8.dp))
    val all = rows.values.flatten()
    TotalLine("预估合计（${all.size} 笔 · ${rows.size} 只）", all.sumOf { it.net },
        sub = "毛 ${Fmt.moneyInt(all.sumOf { it.gross })} · 扣税 ${Fmt.moneyInt(all.sumOf { it.tax })}")
}

/**
 * 单只标的的明细。
 * actual = true：今年的「已收」逐笔 + 「剩下预估」逐笔；
 * actual = false：明年预估逐笔（日期、每股派息、税档、到手）。
 */
@Composable
private fun StockDetail(
    st: UiState, code: String, year: Int, actual: Boolean, fc: Map<String, List<ForecastEvent>>
) {
    val item = st.items.firstOrNull { it.code == code }
    val evs = fc[code] ?: emptyList()
    if (!actual) {
        if (item == null || evs.isEmpty()) {
            EmptyHint("没有可推算的数据")
            return
        }
        evs.forEachIndexed { i, e -> ForecastEventRow(e, tail = "到手", divider = i < evs.lastIndex) }
        val gross = evs.sumOf { it.gross }
        val net = evs.sumOf { it.net }
        Spacer(Modifier.height(8.dp))
        TotalLine(
            "${item.name} 合计（${evs.size} 笔）", net,
            sub = "毛 ${Fmt.moneyInt(gross)} · 扣税 ${Fmt.moneyInt(gross - net)}"
        )
        return
    }

    val ds = st.dividends.filter { it.code == code && it.payDate.startsWith(year.toString()) }
        .sortedByDescending { it.payDate }
    val r = ds.sumOf { it.net }
    val l = evs.sumOf { it.net }

    SheetLabel(if (ds.isEmpty()) "已收 · 今年还没有记录" else "已收（${ds.size} 笔）　${Fmt.moneyInt(r)} ${LocalExchange.current.unit}")
    ds.forEachIndexed { i, d ->
        val gross = d.perShare * d.shares
        RowItem(
            title = d.payDate.drop(5) + " · 每股 " + Fmt.price(d.perShare) + " ${LocalExchange.current.unit}",
            sub = "× ${Fmt.shares(d.shares)} 股 = 毛 ${Fmt.moneyInt(gross)} · " +
                    if (d.taxRate > 0) "扣税 ${Fmt.moneyInt(gross - d.net)}" else "免税",
            value = Fmt.moneyInt(d.net),
            tail = "已到账",
            onClick = null,
            divider = i < ds.lastIndex
        )
    }
    Spacer(Modifier.height(8.dp))
    SheetLabel(if (evs.isEmpty()) "剩下预估 · 今年没有更多派息" else "剩下预估（${evs.size} 笔）　${Fmt.moneyInt(l)} ${LocalExchange.current.unit}")
    evs.forEachIndexed { i, e -> ForecastEventRow(e, tail = "预估到手", divider = i < evs.lastIndex) }
    Spacer(Modifier.height(8.dp))
    TotalLine("${item?.name ?: code} $year 全年", r + l, sub = "已收 ${Fmt.moneyInt(r)} · 剩余 ${Fmt.moneyInt(l)}")
}

/** 弹层里的小节标签（不是说明文字，是一段的标题） */
@Composable
private fun SheetLabel(text: String) {
    Text(
        text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Palette.Ink2,
        modifier = Modifier.padding(top = 2.dp, bottom = 7.dp)
    )
}

/** 一笔推算出来的派息：日期 · 每 10 股派多少 / 每股 × 股数 = 毛 / 税档 → 扣税 */
@Composable
private fun ForecastEventRow(e: ForecastEvent, tail: String, divider: Boolean = false) {
    val parts = listOfNotNull(
        if (e.buckets.short > 0) "${Fmt.shares(e.buckets.short)} 股×20%" else null,
        if (e.buckets.mid > 0) "${Fmt.shares(e.buckets.mid)} 股×10%" else null,
        if (e.buckets.long > 0) "${Fmt.shares(e.buckets.long)} 股免税" else null
    )
    RowItem(
        title = e.date.drop(5) + " · 每 10 股派 " + Fmt.money(e.perShare * 10) + " ${LocalExchange.current.unit}",
        sub = "每股 ${Fmt.price(e.perShare)} ${LocalExchange.current.unit} × " +
                (if (e.perShare > 0) Fmt.shares(Math.round(e.gross / e.perShare).toDouble()) else "—") +
                " 股 = 毛 ${Fmt.moneyInt(e.gross)}",
        sub2 = if (LocalExchange.current != Exchange.CN) "预计扣税 ${Fmt.money(e.tax)} ${LocalExchange.current.unit}" else "税档：" + (if (parts.isEmpty()) "—" else parts.joinToString(" · ")) +
                if (e.tax > 0.5) " → 扣税 ${Fmt.moneyInt(e.tax)}" else " → 免税",
        value = Fmt.moneyInt(e.net),
        tail = tail,
        onClick = null,
        divider = divider
    )
}

@Composable
private fun RowItem(
    title: String, sub: String, value: String, tail: String,
    onClick: (() -> Unit)?,
    sub2: String? = null,
    divider: Boolean = false
) {
    Row(
        Modifier.fillMaxWidth()
            .background(Palette.Card, RoundedCornerShape(9.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 11.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = Palette.Ink)
            Spacer(Modifier.height(2.dp))
            Text(sub, fontSize = 11.sp, color = Palette.Sub, lineHeight = 15.sp)
            if (sub2 != null) {
                Spacer(Modifier.height(2.dp))
                Text(sub2, fontSize = 11.sp, color = Palette.Sub, lineHeight = 15.sp)
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(value, style = NumStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold), color = Palette.Ink)
            Text(tail, fontSize = 10.5.sp, color = Palette.Sub)
        }
    }
    // 逐笔明细里连续多行同是白底，行间补一条细线才分得开
    if (divider) HorizontalDivider(color = Palette.Line.copy(alpha = 0.7f), modifier = Modifier.padding(start = 11.dp))
    Spacer(Modifier.height(5.dp))
}

@Composable
private fun DividendLine(d: Dividend) {
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(d.payDate.drop(5) + " · 每股 " + Fmt.price(d.perShare), fontSize = 11.sp, color = Palette.Sub)
        Text(Fmt.moneyInt(d.net), style = NumStyle.copy(fontSize = 11.5.sp), color = Palette.Ink2)
    }
}

@Composable
private fun TotalLine(label: String, value: Double, sub: String? = null) {
    Row(
        Modifier.fillMaxWidth().background(Palette.Panel, RoundedCornerShape(9.dp)).padding(12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Text(label, fontSize = 12.sp, color = Palette.Sub)
            if (sub != null) {
                Spacer(Modifier.height(2.dp))
                Text(sub, fontSize = 10.5.sp, color = Palette.Sub)
            }
        }
        Text(
            Fmt.moneyInt(value) + " ${LocalExchange.current.unit}",
            style = NumStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold),
            color = Palette.PrimaryDeep
        )
    }
}

// ===================== 记一笔 =====================

@Composable
private fun AddDividendSheet(vm: LedgerViewModel, onClose: () -> Unit) {
    val st by vm.state.collectAsState()
    var code by remember { mutableStateOf(st.items.firstOrNull()?.code ?: "") }
    var perShare by remember { mutableStateOf("") }
    var shares by remember { mutableStateOf(st.items.firstOrNull()?.shares?.let { Fmt.inputNum(it) } ?: "") }
    var tax by remember { mutableStateOf(if (st.taxDefault > 0) Fmt.inputNum(st.taxDefault) else "") }
    var date by remember { mutableStateOf(SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())) }
    val item = st.items.firstOrNull { it.code == code }
    val ps = Fmt.toNum(perShare) ?: 0.0
    val sh = Fmt.toNum(shares) ?: 0.0
    val t = Fmt.toNum(tax) ?: 0.0
    val ok = ps > 0 && sh > 0 && code.isNotBlank() && Calc.isValidDate(Fmt.date(date))

    BottomSheet(
        title = "记一笔分红", confirmText = "记入账本", confirmEnabled = ok,
        onDismiss = onClose,
        onConfirm = {
            vm.addDividend(code, item?.name ?: code, Fmt.date(date), ps, sh, t) {
                vm.toast("已记录 ${Fmt.money(ps * sh * (1 - t / 100))} ${st.exchange.unit}（税后）")
                onClose()
            }
        }
    ) {
        SheetScroll {
            if (st.items.isEmpty()) {
                EmptyHint("还没有持仓")
                return@SheetScroll
            }
            Text("标的", fontSize = 11.5.sp, color = Palette.Sub, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(6.dp))
            st.items.forEach { it ->
                Row(
                    Modifier.fillMaxWidth()
                        .background(if (it.code == code) Palette.PanelWarm else Palette.Card, RoundedCornerShape(8.dp))
                        .clickable { code = it.code; shares = Fmt.inputNum(it.shares) }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(it.name, fontSize = 13.5.sp, color = Palette.Ink, modifier = Modifier.weight(1f))
                    Text(it.code, fontSize = 11.sp, color = Palette.Sub)
                    if (it.code == code) {
                        Spacer(Modifier.width(8.dp))
                        Text("✓", fontSize = 13.sp, color = Palette.Primary)
                    }
                }
                Spacer(Modifier.height(5.dp))
            }
            Spacer(Modifier.height(7.dp))
            Field("到账日期", date, { date = it })
            Field("每股派息（${LocalExchange.current.unit}）", perShare, { perShare = it }, numeric = true, placeholder = "如 0.306")
            Field("持有股数", shares, { shares = it }, numeric = true)
            Field("红利税率（%）", tax, { tax = it }, numeric = true)
            if (ok) {
                Text(
                    "税后到账 ${Fmt.money(ps * sh * (1 - t / 100))} ${LocalExchange.current.unit}",
                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Palette.PrimaryDeep
                )
            }
        }
    }
}
