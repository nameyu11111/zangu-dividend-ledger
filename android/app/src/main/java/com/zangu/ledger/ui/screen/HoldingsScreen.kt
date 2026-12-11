package com.zangu.ledger.ui.screen

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.zangu.ledger.domain.calc.Calc
import com.zangu.ledger.domain.calc.Fee
import com.zangu.ledger.domain.model.Candidate
import com.zangu.ledger.domain.model.ItemStats
import com.zangu.ledger.domain.model.LedgerItem
import com.zangu.ledger.ui.Fmt
import com.zangu.ledger.ui.components.*
import com.zangu.ledger.ui.theme.NumStyle
import com.zangu.ledger.ui.theme.Palette
import com.zangu.ledger.ui.vm.LedgerViewModel
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.YearMonth
import java.util.Date
import java.util.Locale

/**
 * S4 持仓页（对齐网页版 viewHoldings）：
 * - 卡片：名称/代码、成本(含成本股息率)、现价(含现价股息率)、持有天数、市值、盈亏、攒股进度
 * - 展开：10 项 KPI + 红利税分档 + 加仓/减仓/拉分红/编辑
 * - 顶部：＋添加持仓
 */
@Composable
fun HoldingsScreen(vm: LedgerViewModel) {
    val st by vm.state.collectAsState()
    var expanded by remember { mutableStateOf<Set<String>>(emptySet()) }
    var sheet by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Spacer(Modifier.weight(1f))
            Button(
                onClick = { sheet = "new" },
                modifier = Modifier.height(40.dp),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Palette.Primary)
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("添加", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        if (st.items.isEmpty() && !st.loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                CardBox(Modifier.padding(horizontal = 14.dp)) {
                    EmptyHint("持仓是空的")
                    Button(
                        onClick = { sheet = "new" },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Palette.Primary)
                    ) { Text("添加第一只持仓", fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                }
            }
        } else {
            LazyColumn(
                Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(st.items, key = { it.id }) { item ->
                    val stats = Calc.stats(
                        item, st.quotes[item.code], st.dividends,
                        st.divHist[item.code] ?: emptyList(), Date()
                    )
                    val open = item.id in expanded
                    HoldingCard(
                        item = item, stats = stats, open = open,
                        trades = st.trades.filter { it.code == item.code },
                        onToggle = {
                            expanded = if (open) expanded - item.id else expanded + item.id
                        },
                        onAdd = { sheet = "add:${item.id}" },
                        onReduce = { sheet = "reduce:${item.id}" },
                        onPull = { vm.autoRecordDividends(silent = false) { m -> vm.toast(m) } },
                        onEdit = { sheet = "edit:${item.id}" }
                    )
                }
                if (st.logs.isNotEmpty()) {
                    item {
                        SectionHead("最近操作")
                        CardBox {
                            st.logs.forEachIndexed { i, l ->
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 7.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        l.text, fontSize = 12.sp, color = Palette.Ink2,
                                        modifier = Modifier.weight(1f), lineHeight = 17.sp
                                    )
                                    Text(
                                        Fmt.date(l.date).take(10).drop(5),
                                        style = NumStyle.copy(fontSize = 11.sp), color = Palette.Sub
                                    )
                                }
                                if (i < st.logs.size - 1) HorizontalDivider(color = Palette.Line.copy(alpha = 0.7f))
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(70.dp)) }
            }
        }
    }

    when {
        sheet == "new" -> ItemFormSheet(vm, null) { sheet = null }
        sheet?.startsWith("add:") == true ->
            st.items.firstOrNull { it.id == sheet!!.removePrefix("add:") }
                ?.let { AddPositionSheet(it, vm) { sheet = null } }
        sheet?.startsWith("reduce:") == true ->
            st.items.firstOrNull { it.id == sheet!!.removePrefix("reduce:") }
                ?.let { ReducePositionSheet(it, vm) { sheet = null } }
        sheet?.startsWith("edit:") == true ->
            st.items.firstOrNull { it.id == sheet!!.removePrefix("edit:") }
                ?.let { ItemFormSheet(vm, it) { sheet = null } }
    }
}

@Composable
private fun HoldingCard(
    item: LedgerItem,
    stats: ItemStats,
    trades: List<com.zangu.ledger.data.local.TradeEntity>,
    open: Boolean,
    onToggle: () -> Unit,
    onAdd: () -> Unit,
    onReduce: () -> Unit,
    onPull: () -> Unit,
    onEdit: () -> Unit
) {
    val pnlColor = if (stats.pnl >= 0) Palette.Up else Palette.Down
    CardBox(onClick = onToggle) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        item.name, fontSize = 15.5.sp, fontWeight = FontWeight.Bold, color = Palette.Ink,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        item.code,
                        fontSize = 10.5.sp,
                        color = Palette.Sub,
                        modifier = Modifier
                            .padding(start = 7.dp)
                            .background(Palette.Panel, RoundedCornerShape(5.dp))
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
                if (item.targetShares <= 0) {
                    Spacer(Modifier.height(4.dp))
                    Text("${Fmt.shares(item.shares)} 股", style = NumStyle.copy(fontSize = 11.5.sp), color = Palette.Sub)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "成本 ${Fmt.price(item.cost)}" + (if (stats.yieldOnCost != null) "（${Fmt.pct(stats.yieldOnCost, 2)}）" else ""),
                    style = NumStyle.copy(fontSize = 11.5.sp), color = Palette.Sub
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    "现价 " + when (stats.priceSource) {
                        "行情" -> Fmt.price(stats.price) +
                                (if (stats.yieldOnPrice != null) "（${Fmt.pct(stats.yieldOnPrice, 2)}）" else "")
                        "手动" -> Fmt.price(stats.price) + "（手动" +
                                (if (stats.yieldOnPrice != null) "，${Fmt.pct(stats.yieldOnPrice, 2)}" else "") + "）"
                        else -> "—"
                    },
                    style = NumStyle.copy(fontSize = 11.5.sp), color = Palette.Sub
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                stats.holdDays?.let {
                    Text(
                        if (it <= 0) "今天" else "持有 $it 天",
                        fontSize = 10.5.sp,
                        color = Palette.PrimaryDeep,
                        modifier = Modifier
                            .padding(bottom = 5.dp)
                            .background(Palette.PrimarySoft, RoundedCornerShape(7.dp))
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
                Text(
                    Fmt.moneyInt(stats.marketValue),
                    style = NumStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold), color = Palette.Ink
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    Fmt.signed(stats.pnl),
                    style = NumStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                    color = pnlColor,
                    modifier = Modifier
                        .background(if (stats.pnl >= 0) Palette.UpSoft else Palette.DownSoft, RoundedCornerShape(7.dp))
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                )
                Icon(
                    Icons.Filled.KeyboardArrowDown,
                    contentDescription = if (open) "收起" else "展开",
                    tint = Palette.Sub,
                    modifier = Modifier.padding(top = 3.dp).size(17.dp).rotate(if (open) 180f else 0f)
                )
            }
        }

        if (item.targetShares > 0) {
            Spacer(Modifier.height(9.dp))
            ThinProgress((stats.progress ?: 0.0).toFloat())
            Spacer(Modifier.height(5.dp))
            Text(
                "攒股 ${Fmt.shares(item.shares)} / ${Fmt.shares(item.targetShares)} 股（${Fmt.pct(stats.progress, 0)}）",
                style = NumStyle.copy(fontSize = 11.5.sp), color = Palette.Sub
            )
        }

        if (open) {
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = Palette.Line)
            Spacer(Modifier.height(12.dp))

            // 10 项 KPI（对齐网页版 grid2）
            val cells = listOf(
                "现价" to Fmt.price(stats.price),
                "持仓市值" to Fmt.moneyInt(stats.marketValue),
                "浮动盈亏" to Fmt.signed(stats.pnl),
                "盈利率" to Fmt.signedPct(stats.pnlPct),
                "每股年派息" to (if (stats.dps > 0) Fmt.price(stats.dps) else "—"),
                "成本股息率" to Fmt.pct(stats.yieldOnCost),
                "年化收息" to Fmt.moneyInt(stats.annualIncomeNet) + " 税后",
                "今年已收" to Fmt.moneyInt(stats.paidThisYear),
                "持有天数" to (stats.holdDays?.let { if (it <= 0) "今天" else "$it 天" } ?: "—"),
                "累计已收" to Fmt.money(stats.paidTotal),
                "已实现盈亏" to Fmt.signed(realizedPnl(trades)),
                "累计手续费" to Fmt.money(trades.sumOf { it.fee })
            )
            cells.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { (t, v) ->
                        Column(
                            Modifier.weight(1f)
                                .background(Palette.Panel, RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 11.dp)
                        ) {
                            Text(t, fontSize = 10.5.sp, color = Palette.Sub)
                            Spacer(Modifier.height(3.dp))
                            Text(v, style = NumStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold), color = Palette.Ink)
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }

            // 红利税分档
            TaxBuckets(item)

            if (item.note.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(item.note, fontSize = 11.5.sp, color = Palette.Sub, lineHeight = 17.sp)
            }

            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                listOf(
                    "加仓" to onAdd, "减仓" to onReduce, "拉分红" to onPull, "编辑" to onEdit
                ).forEach { (label, act) ->
                    if (label == "加仓") {
                        Button(
                            onClick = act, modifier = Modifier.weight(1f).height(42.dp),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(0.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Palette.Primary)
                        ) { Text(label, fontSize = 12.5.sp) }
                    } else {
                        OutlinedButton(
                            onClick = act, modifier = Modifier.weight(1f).height(42.dp),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(0.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Palette.Ink2),
                            border = BorderStroke(1.dp, Palette.Line2)
                        ) { Text(label, fontSize = 12.5.sp) }
                    }
                }
            }
        }
    }
}

/** 已实现盈亏：卖出净回款 - 卖出股数 × 卖出时成本价 */
private fun realizedPnl(trades: List<com.zangu.ledger.data.local.TradeEntity>): Double =
    trades.filter { it.side == "sell" }.sumOf { it.netAmount - it.costPrice * it.qty }

/** 红利税分档：三段显示股数与税率（对齐网页版 taxBlock） */
@Composable
private fun TaxBuckets(item: LedgerItem) {
    val now = Date()
    var s = 0.0; var m = 0.0; var l = 0.0
    item.lots.forEach { lot ->
        val d = Calc.daysBetween(lot.date, now) ?: 0
        when {
            d <= 30 -> s += lot.qty
            d <= 365 -> m += lot.qty
            else -> l += lot.qty
        }
    }
    val total = s + m + l
    if (total <= 0) return
    Spacer(Modifier.height(12.dp))
    Text("红利税分档", fontSize = 11.5.sp, color = Palette.Sub)
    Spacer(Modifier.height(6.dp))
    listOf(
        Triple("≤ 1 个月", s, "20%"),
        Triple("1 个月 ~ 1 年", m, "10%"),
        Triple("超过 1 年", l, "免征")
    ).forEachIndexed { idx, (label, q, rate) ->
        Row(
            Modifier.fillMaxWidth().padding(vertical = 5.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, fontSize = 12.5.sp, color = Palette.Sub)
            Row {
                Text(
                    "${Fmt.shares(q)} 股",
                    style = NumStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold),
                    color = if (q > 0) Palette.Ink else Palette.Sub
                )
                Spacer(Modifier.width(8.dp))
                Text(rate, fontSize = 11.sp, color = Palette.Sub)
            }
        }
        // 解释文字去掉后，末行下面不再画分隔线（否则卡片底部多出一条孤零零的线）
        if (idx < 2) HorizontalDivider(color = Palette.Line.copy(alpha = 0.6f))
    }
}

private fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

/** 加仓间隔选择：外观与 Field 一致，点开是下拉列表（对齐网页版 <select id="fiEvery">） */
@Composable
private fun IntervalPicker(value: Int, onChange: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column {
        Text("加仓间隔", fontSize = 11.5.sp, color = Palette.Sub, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        Box {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .background(Palette.Card, RoundedCornerShape(12.dp))
                    .border(1.dp, Palette.Line2, RoundedCornerShape(9.dp))
                    .clickable { open = true }
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "每 $value 个月" + when (value) { 1 -> "（每月）"; 12 -> "（每年）"; else -> "" },
                    fontSize = 15.sp, color = Palette.Ink, modifier = Modifier.weight(1f)
                )
                Text("▾", fontSize = 12.sp, color = Palette.Sub)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                (1..12).forEach { n ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                "每 $n 个月" + when (n) { 1 -> "（每月）"; 12 -> "（每年）"; else -> "" },
                                fontSize = 14.sp
                            )
                        },
                        onClick = { onChange(n); open = false }
                    )
                }
            }
        }
    }
}

/** 下拉菜单固定显示约 5 行，超出部分在菜单内滚动；打开时定位到当前值 */
@Composable
private fun MenuList(initialIndex: Int = 0, content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    val itemPx = with(LocalDensity.current) { 48.dp.toPx() }
    LaunchedEffect(initialIndex, scroll.maxValue) {
        if (scroll.maxValue > 0) {
            val target = (initialIndex * itemPx - itemPx * 2).coerceIn(0f, scroll.maxValue.toFloat())
            scroll.scrollTo(target.toInt())
        }
    }
    Column(
        Modifier
            .heightIn(max = 240.dp)
            .verticalScroll(scroll),
        content = content
    )
}

/** 始终向下展开的菜单，避免在底部弹层里向上翻 */
@Composable
private fun BelowDropdown(
    expanded: Boolean,
    anchorWidthPx: Int = 0,
    initialIndex: Int = 0,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    if (!expanded) return
    Popup(
        popupPositionProvider = object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize
            ): IntOffset {
                val x = anchorBounds.left.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
                val below = anchorBounds.bottom + 4
                val y = if (below + popupContentSize.height <= windowSize.height) {
                    below
                } else {
                    (windowSize.height - popupContentSize.height - 8).coerceAtLeast(8)
                }
                return IntOffset(x, y)
            }
        },
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true)
    ) {
        val density = LocalDensity.current
        Surface(
            modifier = if (anchorWidthPx > 0) {
                Modifier.width(with(density) { anchorWidthPx.toDp() })
            } else {
                Modifier.widthIn(min = 140.dp, max = 260.dp)
            },
            shape = RoundedCornerShape(12.dp),
            color = Palette.Card,
            tonalElevation = 3.dp,
            shadowElevation = 8.dp
        ) {
            MenuList(initialIndex = initialIndex, content = content)
        }
    }
}

/** 年/月/日三下拉，保证日期始终合法 */
@Composable
private fun DatePartPicker(
    options: List<Int>,
    value: Int,
    suffix: String,
    modifier: Modifier = Modifier,
    onChange: (Int) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    var widthPx by remember { mutableStateOf(0) }
    Box(modifier.onSizeChanged { widthPx = it.width }) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(52.dp)
                .background(Palette.Card, RoundedCornerShape(12.dp))
                .border(1.dp, Palette.Line2, RoundedCornerShape(9.dp))
                .clickable { open = true }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("$value$suffix", fontSize = 14.5.sp, color = Palette.Ink, modifier = Modifier.weight(1f))
            Text("▾", fontSize = 11.sp, color = Palette.Sub)
        }
        BelowDropdown(
            expanded = open,
            anchorWidthPx = widthPx,
            initialIndex = options.indexOf(value).coerceAtLeast(0),
            onDismiss = { open = false }
        ) {
            options.forEach { n ->
                val selected = n == value
                DropdownMenuItem(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (selected) Palette.PrimarySoft else Palette.Card),
                    text = {
                        Text(
                            "$n$suffix",
                            fontSize = 14.sp,
                            color = if (selected) Palette.PrimaryDeep else Palette.Ink,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                        )
                    },
                    onClick = { onChange(n); open = false }
                )
            }
        }
    }
}

/** 开始持有日期：年 / 月 / 日下拉，不再手输 */
@Composable
private fun StartDateDropdown(startDate: String, onChange: (String) -> Unit) {
    val d = runCatching { LocalDate.parse(startDate) }.getOrElse { LocalDate.now() }
    val currentYear = LocalDate.now().year
    val years = remember(currentYear, d.year) {
        ((currentYear - 30)..currentYear).plus(d.year).distinct().sortedDescending()
    }
    val months = remember { (1..12).toList() }
    val days = remember(d.year, d.monthValue) {
        (1..YearMonth.of(d.year, d.monthValue).lengthOfMonth()).toList()
    }

    fun emit(y: Int, m: Int, day: Int) {
        val maxDay = YearMonth.of(y, m).lengthOfMonth()
        onChange(LocalDate.of(y, m, day.coerceAtMost(maxDay)).toString())
    }

    Column(Modifier.padding(bottom = 13.dp)) {
        Text("开始持有日期 *", fontSize = 12.sp, color = Palette.Ink2, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(7.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DatePartPicker(years, d.year, " 年", Modifier.weight(1.15f)) {
                emit(it, d.monthValue, d.dayOfMonth)
            }
            DatePartPicker(months, d.monthValue, " 月", Modifier.weight(0.8f)) {
                emit(d.year, it, d.dayOfMonth)
            }
            DatePartPicker(days, d.dayOfMonth, " 日", Modifier.weight(0.8f)) {
                emit(d.year, d.monthValue, it)
            }
        }
    }
}

/** 新增 / 编辑持仓（对齐网页版 itemForm 全字段） */
@Composable
private fun ItemFormSheet(vm: LedgerViewModel, item: LedgerItem?, onClose: () -> Unit) {
    val isNew = item == null
    var code by remember { mutableStateOf(item?.code ?: "") }
    var name by remember { mutableStateOf(item?.name ?: "") }
    var market by remember { mutableStateOf(item?.market ?: 1) }
    var shares by remember { mutableStateOf(item?.shares?.let { Fmt.inputNum(it) } ?: "") }
    var cost by remember { mutableStateOf(item?.cost?.let { if (it > 0) Fmt.inputNum(it) else "" } ?: "") }
    var startDate by remember { mutableStateOf(item?.startDate?.ifBlank { today() } ?: today()) }
    var manualPrice by remember { mutableStateOf(item?.manualPrice?.let { Fmt.inputNum(it) } ?: "") }
    var target by remember { mutableStateOf(item?.targetShares?.let { if (it > 0) Fmt.inputNum(it) else "" } ?: "") }
    var addShares by remember { mutableStateOf(item?.addShares?.let { if (it > 0) Fmt.inputNum(it) else "" } ?: "") }
    var planEvery by remember { mutableStateOf(item?.planEvery ?: 1) }
    var note by remember { mutableStateOf(item?.note ?: "") }
    var addYield by remember { mutableStateOf(item?.addYield?.let { if (it > 0) Fmt.inputNum(it) else "" } ?: "") }
    var confirmDelete by remember { mutableStateOf(false) }
    var nameEdited by remember { mutableStateOf(false) }
    var nameSuggestions by remember { mutableStateOf(emptyList<Candidate>()) }
    var showNameMenu by remember { mutableStateOf(false) }
    var nameFieldWidth by remember { mutableStateOf(0) }

    // 输入名称时联想：只在用户手动编辑名称时查，代码自动补名不弹
    LaunchedEffect(name, nameEdited) {
        if (!nameEdited || name.trim().length < 2) {
            nameSuggestions = emptyList()
            showNameMenu = false
            return@LaunchedEffect
        }
        kotlinx.coroutines.delay(220)
        vm.searchNames(name) { list ->
            nameSuggestions = list
            showNameMenu = list.isNotEmpty()
        }
    }

    val codeOk = Regex("^\\d{6}$").matches(code.trim())
    val nameOk = name.trim().isNotEmpty()
    val sharesOk = (Fmt.toNum(shares) ?: 0.0) > 0
    val costOk = (Fmt.toNum(cost) ?: 0.0) > 0
    val startDateOk = Calc.isValidDate(Fmt.date(startDate))
    val canSave = codeOk && nameOk && sharesOk && costOk && startDateOk

    BottomSheet(
        title = if (isNew) "添加持仓" else "编辑持仓",
        confirmText = if (isNew) "添加" else "保存",
        confirmEnabled = canSave,
        onDismiss = onClose,
        onConfirm = {
            val c = code.trim()
            val sh = Fmt.toNum(shares) ?: 0.0
            val cst = Fmt.toNum(cost) ?: 0.0
            val tg = Fmt.toNum(target) ?: 0.0
            val ad = Fmt.toNum(addShares) ?: 0.0
            val ay = Fmt.toNum(addYield) ?: 0.0
            val mp = Fmt.toNum(manualPrice)
            if (isNew) {
                vm.createItem(c, name.trim(), market, sh, cst, startDate.trim(), mp, tg, ad, planEvery, note.trim(), ay) {
                    vm.toast("已添加")
                    onClose()
                }
            } else {
                vm.updateItem(item!!, name.trim().ifBlank { item.name }, cst, tg, ay, note.trim(), startDate.trim()) {
                    vm.toast("已保存")
                    onClose()
                }
            }
        }
    ) {
        SheetScroll {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) {
                    Field("代码 *", code, {
                        code = it
                        val c = it.trim()
                        if (Regex("^\\d{6}$").matches(c)) {
                            market = if (c.first() in "659") 1 else 0
                            // 自动补名称与现价
                            vm.fillByCode(c) { nm, px ->
                                if (nm.isNotBlank() && nm != c) {
                                    name = nm
                                    nameEdited = false
                                }
                                if (manualPrice.isBlank() && px > 0) manualPrice = Fmt.inputNum(px)
                            }
                        }
                    }, numeric = true, placeholder = "600900", enabled = isNew)
                }
                Box(Modifier.weight(1f).onSizeChanged { nameFieldWidth = it.width }) {
                    Field("名称 *", name, {
                        name = it
                        nameEdited = true
                        if (it.trim().length < 2) {
                            nameSuggestions = emptyList()
                            showNameMenu = false
                        }
                    }, placeholder = "输入名称或代码")
                    BelowDropdown(
                        expanded = showNameMenu && nameSuggestions.isNotEmpty(),
                        anchorWidthPx = nameFieldWidth,
                        onDismiss = { showNameMenu = false }
                    ) {
                        nameSuggestions.forEach { c ->
                            DropdownMenuItem(
                                text = { Text(c.name, fontSize = 14.sp) },
                                onClick = {
                                    name = c.name
                                    code = c.code
                                    market = c.market
                                    nameEdited = false
                                    showNameMenu = false
                                    vm.fillByCode(c.code) { _, px ->
                                        if (manualPrice.isBlank() && px > 0) manualPrice = Fmt.inputNum(px)
                                    }
                                }
                            )
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) {
                    Field("持有股数 *", shares, { shares = it }, numeric = true)
                }
                Box(Modifier.weight(1f)) {
                    Field("成本价 *", cost, { cost = it }, numeric = true)
                }
            }
            StartDateDropdown(startDate) { startDate = it }
            Text(
                "选填",
                fontSize = 11.5.sp,
                color = Palette.Sub,
                modifier = Modifier.padding(top = 2.dp, bottom = 7.dp)
            )
            Field("手动现价（留空用行情）", manualPrice, { manualPrice = it }, numeric = true)
            Field("目标股数", target, { target = it }, numeric = true, placeholder = "50000")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                Box(Modifier.weight(1f)) {
                    IntervalPicker(planEvery) { planEvery = it }
                }
                Box(Modifier.weight(1f)) {
                    Field("每次攒多少股", addShares, { addShares = it }, numeric = true, placeholder = "500")
                }
            }
            Field("加仓阈值（%）", addYield, { addYield = it }, numeric = true)
            Field("备注", note, { note = it }, placeholder = "分红再投 / 底仓不动")
        }
        if (!isNew) {
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = { confirmDelete = true }) {
                Text("删除这只持仓", fontSize = 12.5.sp, color = Palette.Up)
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除这只持仓？", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = { Text("删除后不可恢复。", fontSize = 13.sp, lineHeight = 19.sp) },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteItem(item!!.id) { vm.toast("已删除 ${item.name}") }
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

// ---------- 加仓 ----------
/**
 * 加仓弹层。总览页「达到加仓条件」弹层也会打开它，所以是 internal。
 * @param initialPrice 预填的买入价（从达标弹层进来时带现价），不传则留空
 */
@Composable
internal fun AddPositionSheet(
    item: LedgerItem, vm: LedgerViewModel,
    initialPrice: Double? = null, onClose: () -> Unit
) {
    var price by remember { mutableStateOf(initialPrice?.takeIf { it > 0 }?.let { Fmt.inputNum(it) } ?: "") }
    var qty by remember { mutableStateOf(if (item.addShares > 0) Fmt.inputNum(item.addShares) else "") }
    var date by remember { mutableStateOf(today()) }
    var feeTouched by remember { mutableStateOf(false) }
    var fee by remember {
        val q0 = item.addShares.takeIf { it > 0 } ?: 0.0
        val p0 = initialPrice?.takeIf { it > 0 } ?: 0.0
        mutableStateOf(if (p0 > 0 && q0 > 0) Fmt.inputNum(Fee.estimate(p0 * q0, false, Fee.isEtf(item.code))) else "")
    }
    val p = Fmt.toNum(price) ?: 0.0
    val q = Fmt.toNum(qty) ?: 0.0
    val f = Fmt.toNum(fee) ?: 0.0
    val dateOk = Calc.isValidDate(Fmt.date(date))
    val ok = p > 0 && q > 0 && dateOk

    BottomSheet(
        title = "加仓 · ${item.name}", confirmText = "记录加仓", confirmEnabled = ok,
        onDismiss = onClose,
        onConfirm = {
            vm.addPosition(item, p, q, date, f) {
                vm.toast("已加仓 " + Fmt.shares(q) + " 股 @" + Fmt.price(p) +
                        (if (f > 0) "，手续费 " + Fmt.money(f) else ""))
                onClose()
            }
        }
    ) {
        Field("买入价格", price, {
            price = it
            if (!feeTouched) {
                val qq = Fmt.toNum(qty) ?: 0.0
                val pp = Fmt.toNum(it) ?: 0.0
                if (pp > 0 && qq > 0) fee = Fmt.inputNum(Fee.estimate(pp * qq, isSell = false, isEtf = Fee.isEtf(item.code)))
            }
        }, numeric = true, placeholder = "如 5.62")
        Field("数量（股）", qty, {
            qty = it
            if (!feeTouched) {
                val qq = Fmt.toNum(it) ?: 0.0
                val pp = Fmt.toNum(price) ?: 0.0
                if (pp > 0 && qq > 0) fee = Fmt.inputNum(Fee.estimate(pp * qq, isSell = false, isEtf = Fee.isEtf(item.code)))
            }
        }, numeric = true)
        Field("成交日期", date, { date = it })
        if (!dateOk) {
            Text("日期无效", fontSize = 11.sp, color = Palette.Up, modifier = Modifier.padding(bottom = 10.dp))
        }
        Field(
            "手续费（元）", fee,
            { fee = it; feeTouched = true },
            numeric = true, placeholder = "佣金 + 过户费"
        )
        val amount = p * q
        val total = amount + f
        val newShares = item.shares + q
        val newCost = if (newShares > 0 && q > 0 && p > 0) (item.cost * item.shares + total) / newShares else null
        Text(
            if (newCost != null) {
                "加仓后：${Fmt.shares(newShares)} 股 · 成本 ${Fmt.price(newCost)}"
            } else {
                "当前 ${Fmt.shares(item.shares)} 股 · 成本 ${Fmt.price(item.cost)}"
            } + (if (item.addShares > 0) "（计划每次 ${Fmt.shares(item.addShares)} 股）" else ""),
            fontSize = 11.5.sp, color = Palette.Sub, lineHeight = 17.sp
        )
    }
}

// ---------- 减仓 ----------
@Composable
private fun ReducePositionSheet(item: LedgerItem, vm: LedgerViewModel, onClose: () -> Unit) {
    var price by remember { mutableStateOf("") }
    var qty by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(today()) }
    var fee by remember { mutableStateOf("") }
    var feeTouched by remember { mutableStateOf(false) }

    val p = Fmt.toNum(price) ?: 0.0
    val q = Fmt.toNum(qty) ?: 0.0
    val f = Fmt.toNum(fee) ?: 0.0
    val dateOk = Calc.isValidDate(Fmt.date(date))
    val ok = p > 0 && q > 0 && q <= item.shares && dateOk

    val amount = p * q
    val net = amount - f
    val realized = net - item.cost * q

    BottomSheet(
        title = "减仓 · " + item.name, confirmText = "确认卖出", confirmEnabled = ok,
        onDismiss = onClose,
        onConfirm = {
            vm.reducePosition(item, p, q, date, f) { r ->
                vm.toast("已卖出 " + Fmt.shares(q) + " 股，已实现 " + Fmt.signed(Math.round(r).toDouble()) + " 元")
                onClose()
            }
        }
    ) {
        Field("卖出价格", price, {
            price = it
            if (!feeTouched) {
                val qq = Fmt.toNum(qty) ?: 0.0
                val pp = Fmt.toNum(it) ?: 0.0
                if (pp > 0 && qq > 0) fee = Fmt.inputNum(Fee.estimate(pp * qq, isSell = true, isEtf = Fee.isEtf(item.code)))
            }
        }, numeric = true, placeholder = "如 56.20")
        Field("卖出数量（股）", qty, {
            qty = it
            if (!feeTouched) {
                val qq = Fmt.toNum(it) ?: 0.0
                val pp = Fmt.toNum(price) ?: 0.0
                if (pp > 0 && qq > 0) fee = Fmt.inputNum(Fee.estimate(pp * qq, isSell = true, isEtf = Fee.isEtf(item.code)))
            }
        }, numeric = true, placeholder = "最多 " + Fmt.inputNum(item.shares))
        Field("卖出日期", date, { date = it })
        if (!dateOk) {
            Text("日期无效", fontSize = 11.sp, color = Palette.Up, modifier = Modifier.padding(bottom = 10.dp))
        }
        Field(
            "手续费（元）", fee,
            { fee = it; feeTouched = true },
            numeric = true, placeholder = "佣金 + 印花税 + 过户费"
        )

        if (q > item.shares) {
            Spacer(Modifier.height(4.dp))
            Text("卖出数量不能超过持仓 " + Fmt.shares(item.shares) + " 股", fontSize = 11.5.sp, color = Palette.Up)
        }

        if (ok) {
            Spacer(Modifier.height(6.dp))
            Column(
                Modifier.fillMaxWidth().background(Palette.Panel, RoundedCornerShape(9.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("卖出金额", fontSize = 11.5.sp, color = Palette.Sub)
                    Text(Fmt.money(amount), style = NumStyle.copy(fontSize = 12.5.sp), color = Palette.Ink2)
                }
                Spacer(Modifier.height(3.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("扣手续费后回款", fontSize = 11.5.sp, color = Palette.Sub)
                    Text(Fmt.money(net), style = NumStyle.copy(fontSize = 12.5.sp), color = Palette.Ink2)
                }
                Spacer(Modifier.height(3.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("已实现盈亏", fontSize = 11.5.sp, color = Palette.Sub)
                    Text(
                        Fmt.signed(Math.round(realized).toDouble()),
                        style = NumStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                        color = if (realized >= 0) Palette.Up else Palette.Down
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "当前持有 " + Fmt.shares(item.shares) + " 股，成本价 " + Fmt.price(item.cost),
            fontSize = 11.sp, color = Palette.Sub, lineHeight = 16.sp
        )
    }
}
