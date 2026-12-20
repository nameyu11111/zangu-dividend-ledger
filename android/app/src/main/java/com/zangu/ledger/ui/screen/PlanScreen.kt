package com.zangu.ledger.ui.screen

import com.zangu.ledger.ui.components.LocalExchange
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.zangu.ledger.domain.calc.Calc
import com.zangu.ledger.domain.model.Candidate
import com.zangu.ledger.ui.Fmt
import com.zangu.ledger.ui.components.*
import com.zangu.ledger.ui.theme.NumStyle
import com.zangu.ledger.ui.theme.Palette
import com.zangu.ledger.ui.vm.LedgerViewModel
import androidx.compose.runtime.saveable.rememberSaveable
import com.zangu.ledger.ui.vm.UiState
import java.util.Locale

/** 以年化税后收息估算目标本金。 */
@Composable
private fun GoalCard(vm: LedgerViewModel, st: UiState) {
    var edit by remember { mutableStateOf(false) }
    val mv = st.totals.marketValue
    val monthly = st.totals.annualIncomeNet / 12
    val netYield = if (mv > 0) st.totals.annualIncomeNet / mv else null
    val need: Double? = if (st.monthGoal > 0 && netYield != null && netYield > 0) {
        (st.monthGoal * 12) / netYield
    } else null

    CardBox {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text("月收息目标 · 税后", fontSize = 12.sp, color = Palette.Sub)
                Spacer(Modifier.height(4.dp))
                Amount(if (st.monthGoal > 0) Fmt.money(st.monthGoal) + " ${LocalExchange.current.unit}" else "未设置",
                    size = 22, color = Palette.PrimaryDeep)
            }
            OutlinedButton(
                onClick = { edit = true },
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Palette.Ink2),
                border = androidx.compose.foundation.BorderStroke(1.dp, Palette.Line2)
            ) { Text(if (st.monthGoal > 0) "修改目标" else "设置目标", fontSize = 13.sp) }
        }
        if (st.monthGoal > 0) {
            val ratio = monthly / st.monthGoal
            Spacer(Modifier.height(12.dp))
            ThinProgress(ratio.toFloat(), color = if (ratio >= 1) Palette.Gold else Palette.Primary, height = 7)
            Spacer(Modifier.height(7.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (ratio >= 1) "已达成月目标" else "每月还差 ${Fmt.money(st.monthGoal - monthly)} ${LocalExchange.current.unit}",
                    modifier = Modifier.weight(1f), fontSize = 12.sp, color = Palette.Sub)
                Text(Fmt.pct(ratio, 1), style = NumStyle.copy(fontWeight = FontWeight.Bold, fontSize = 14.sp),
                    color = if (ratio >= 1) Palette.GoldDeep else Palette.Primary)
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MiniKpi("预计月均收息", Fmt.moneyInt(monthly) + " ${LocalExchange.current.unit}", Modifier.weight(1f))
            MiniKpi("组合税后股息率", Fmt.pct(netYield), Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MiniKpi("预计所需本金", need?.let { Fmt.yuan(it) } ?: "—", Modifier.weight(1f))
            MiniKpi("预计还差本金", need?.let { Fmt.yuan((it - mv).coerceAtLeast(0.0)) } ?: "—", Modifier.weight(1f))
        }
    }
    Spacer(Modifier.height(6.dp))

    if (edit) {
        var v by remember { mutableStateOf(if (st.monthGoal > 0) Fmt.inputNum(st.monthGoal) else "") }
        val value = if (v.isBlank()) 0.0 else Fmt.toNum(v)?.takeIf { it >= 0 }
        BottomSheet(
            title = "设置月收息目标",
            confirmEnabled = value != null,
            onDismiss = { edit = false },
            onConfirm = {
                if (value != null) vm.saveCfg(monthGoal = value)
                vm.toast("已保存")
                edit = false
            }
        ) {
            Field("每月希望收多少（${LocalExchange.current.unit}）", v, { v = it }, numeric = true, placeholder = "填 0 或留空取消目标")
            if (value == null) Text("请输入有效的非负数", color = Palette.Up, fontSize = 12.sp)
        }
    }
}

@Composable
private fun MiniKpi(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .background(Palette.Panel, RoundedCornerShape(9.dp))
            .padding(horizontal = 10.dp, vertical = 9.dp)
    ) {
        Text(label, fontSize = 10.5.sp, color = Palette.Sub)
        Spacer(Modifier.height(3.dp))
        Amount(value, size = 13, weight = FontWeight.SemiBold)
    }
}

/** 阈值区一行（持仓 + 观望统一结构） */
private data class ThresholdRow(
    val id: String,
    val code: String,
    val name: String,
    val isWatch: Boolean,
    val price: Double,
    val dps: Double,
    val threshold: Double,
    val addYieldLabel: String
) {
    val yieldOnPrice: Double? get() = if (price > 0 && dps > 0) dps / price else null
    val buyPrice: Double? get() = if (threshold > 0 && dps > 0) dps / (threshold / 100) else null
    val hit: Boolean get() = threshold > 0 && (yieldOnPrice ?: 0.0) * 100 >= threshold
}

/** 进度和提醒独立滚动，通知入口可以直接跳到阈值。 */
@Composable
fun PlanScreen(vm: LedgerViewModel, openThresholds: Boolean, onShown: () -> Unit, onGoSettings: () -> Unit) {
    val st by vm.state.collectAsState()
    var thresholds by rememberSaveable { mutableStateOf(openThresholds) }
    val planScroll = rememberScrollState()
    val alertScroll = rememberScrollState()
    LaunchedEffect(openThresholds) {
        if (openThresholds) {
            thresholds = true
            alertScroll.scrollTo(0)
            onShown()
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        SectionSwitch("攒股进度", "股息率提醒", thresholds) { thresholds = it }
        Spacer(Modifier.height(10.dp))
        SectionPages(thresholds, Modifier.weight(1f).fillMaxWidth()) { alerts ->
            val scroll = if (alerts) alertScroll else planScroll
            Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(bottom = 26.dp)) {
                if (alerts) ThresholdList(vm, st) else ProgressList(vm, st)
                PlanSettings(onGoSettings)
            }
        }
    }
}

@Composable
private fun ProgressList(vm: LedgerViewModel, st: UiState) {
    GoalCard(vm, st)

    SectionHead("持仓计划") {
        Text("${st.items.count { it.isHolding }} 只", fontSize = 11.sp, color = Palette.Sub)
    }
    if (st.items.none { it.isHolding }) {
        CardBox { EmptyHint("还没有持仓") }
    } else {
        st.items.filter { it.isHolding }.forEach { item ->
            val dps = Calc.annualDps(item.code, st.dividends, st.divHist[item.code] ?: emptyList())
            val prog = if (item.targetShares > 0) (item.shares / item.targetShares).coerceAtMost(1.0) else 0.0
            val remain = (item.targetShares - item.shares).coerceAtLeast(0.0)
            val every = item.planEvery.coerceIn(1, 12)
            val times = if (item.addShares > 0 && item.targetShares > 0) kotlin.math.ceil(remain / item.addShares) else null
            val months = times?.let { (it * every).toInt() }
            val eta = months?.let {
                val c = java.util.Calendar.getInstance()
                c.add(java.util.Calendar.MONTH, it)
                String.format(Locale.US, "%d-%02d", c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1)
            }
            CardBox(Modifier.padding(bottom = 10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(item.name, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = Palette.Ink)
                            Text(item.code, fontSize = 11.sp, color = Palette.Sub, modifier = Modifier.padding(start = 6.dp))
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(
                            "现持 ${Fmt.shares(item.shares)} 股 · 目标 " +
                                    (if (item.targetShares > 0) Fmt.shares(item.targetShares) + " 股" else "未设") +
                                    (if (item.addShares > 0) " · 每 ${every} 月加 ${Fmt.shares(item.addShares)} 股" else ""),
                            style = NumStyle.copy(fontSize = 11.5.sp), color = Palette.Sub
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            if (item.targetShares > 0) Fmt.pct(prog, 0) else "—",
                            style = NumStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold),
                            color = Palette.Primary
                        )
                        Text("进度", fontSize = 10.sp, color = Palette.Sub)
                    }
                }
                Spacer(Modifier.height(9.dp))
                ThinProgress(prog.toFloat())
                Spacer(Modifier.height(11.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MiniKpi("还差", if (item.targetShares > 0) Fmt.shares(remain) + " 股" else "—", Modifier.weight(1f))
                    MiniKpi("按计划还需", months?.let { if (it > 0 && it % 12 == 0) "${it / 12} 年" else "$it 个月" } ?: "—", Modifier.weight(1f))
                    MiniKpi("预计达成", eta ?: "—", Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))
                if (item.targetShares > 0 && dps > 0) {
                    val after = item.targetShares * dps * Calc.afterTaxFactor(item)
                    Text("达标后预计年收息 ${Fmt.moneyInt(after)} ${LocalExchange.current.unit} · 税后",
                        fontSize = 12.sp, color = Palette.Sub, lineHeight = 17.sp)
                }
            }
        }
    }
}

@Composable
private fun PlanSettings(onGoSettings: () -> Unit) {
    // 底部入口卡（对齐网页版 viewPlan 末尾）
    Spacer(Modifier.height(14.dp))
    Row(
        Modifier.fillMaxWidth()
            .background(Palette.Panel, RoundedCornerShape(14.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("数据、税率、导出", fontSize = 11.5.sp, color = Palette.Sub)
        OutlinedButton(
            onClick = onGoSettings,
            shape = RoundedCornerShape(8.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Palette.Ink2),
            border = androidx.compose.foundation.BorderStroke(1.dp, Palette.Line2)
        ) { Text("设置 ›", fontSize = 12.5.sp) }
    }
}

@Composable
private fun ThresholdList(vm: LedgerViewModel, st: UiState) {
    var showAdd by remember { mutableStateOf(false) }

    // 阈值行：按 yieldOrder（sortIndex）排，未排过的接在后面
    val rows = remember(st.items, st.watch, st.dividends, st.divHist, st.quotes, st.yieldOrder) {
        buildRows(st)
    }
    var localRows by remember(rows) { mutableStateOf(rows) }

    var editingRow by remember { mutableStateOf<ThresholdRow?>(null) }
    var dragIndex by remember { mutableIntStateOf(-1) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    // 行高用 onSizeChanged 实测，文字换行导致行高变化时拖动换行阈值也跟着变
    var rowHeightPx by remember { mutableFloatStateOf(with(density) { 92.dp.toPx() }) }

    SectionHead("已设置 ${localRows.count { it.threshold > 0 }} / ${localRows.size} 只") {
        OutlinedButton(
            onClick = { showAdd = true },
            shape = RoundedCornerShape(8.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
        ) { Text("＋ 加入观望", fontSize = 12.5.sp, color = Palette.Ink2) }
    }

    if (localRows.isEmpty()) {
        CardBox { EmptyHint("还没有盯的标的") }
    } else {
        // 一张大卡片包住所有行（对齐网页版 .card.pad0），行间用分隔线
        Column(
            Modifier.fillMaxWidth().background(Palette.Card, RoundedCornerShape(18.dp))
                .border(1.dp, Palette.Line, RoundedCornerShape(18.dp))
        ) {
        localRows.forEachIndexed { idx, row ->
            val isDragging = dragIndex == idx
            Box(
                Modifier
                    .zIndex(if (isDragging) 1f else 0f)
                    .onSizeChanged { if (it.height > 0) rowHeightPx = it.height.toFloat() }
                    .graphicsLayer {
                        translationY = if (isDragging) dragOffset else 0f
                        shadowElevation = if (isDragging) 12f else 0f
                    }
            ) {
                ThresholdCard(
                    row = row,
                    dragging = isDragging,
                    onEdit = { editingRow = row },
                    modifier = Modifier.pointerInput(idx, localRows.size) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                dragIndex = idx
                                dragOffset = 0f
                            },
                            onDrag = { change, amount ->
                                change.consume()
                                dragOffset += amount.y
                                val cur = dragIndex
                                if (cur < 0) return@detectDragGesturesAfterLongPress
                                if (dragOffset > rowHeightPx / 2 && cur < localRows.size - 1) {
                                    localRows = localRows.toMutableList().also {
                                        val t = it[cur]; it[cur] = it[cur + 1]; it[cur + 1] = t
                                    }
                                    dragIndex = cur + 1
                                    dragOffset -= rowHeightPx
                                } else if (dragOffset < -rowHeightPx / 2 && cur > 0) {
                                    localRows = localRows.toMutableList().also {
                                        val t = it[cur]; it[cur] = it[cur - 1]; it[cur - 1] = t
                                    }
                                    dragIndex = cur - 1
                                    dragOffset += rowHeightPx
                                }
                            },
                            onDragEnd = {
                                dragIndex = -1
                                dragOffset = 0f
                                vm.reorder(localRows.map { it.code })
                            },
                            onDragCancel = {
                                dragIndex = -1
                                dragOffset = 0f
                                localRows = rows
                            }
                        )
                    }
                )
            }
            if (idx < localRows.size - 1) {
                HorizontalDivider(color = Palette.Line, modifier = Modifier.padding(start = 16.dp))
            }
        }
        }
    }

    editingRow?.let { r ->
        ThresholdSheet(vm, r) { editingRow = null }
    }
    if (showAdd) AddWatchSheet(vm) { showAdd = false }
}

private fun buildRows(st: UiState): List<ThresholdRow> {
    val held = st.items.filter { it.isHolding }.map { item ->
        ThresholdRow(
            id = item.id, code = item.code, name = item.name, isWatch = false,
            price = st.quotes[item.code]?.price ?: item.manualPrice ?: 0.0,
            dps = Calc.annualDps(item.code, st.dividends, st.divHist[item.code] ?: emptyList()),
            threshold = item.addYield, addYieldLabel = Fmt.threshold(item.addYield)
        )
    }
    val watch = st.watch.map { w ->
        ThresholdRow(
            id = w.id, code = w.code, name = w.name, isWatch = true,
            price = st.quotes[w.code]?.price ?: w.manualPrice ?: 0.0,
            dps = Calc.annualDps(w.code, st.dividends, st.divHist[w.code] ?: emptyList()),
            threshold = w.addYield, addYieldLabel = Fmt.threshold(w.addYield)
        )
    }
    val positions = st.yieldOrder.withIndex().associate { it.value to it.index }
    return (held + watch).sortedBy { positions[it.code] ?: Int.MAX_VALUE }
}

@Composable
private fun ThresholdCard(
    row: ThresholdRow,
    dragging: Boolean,
    onEdit: () -> Unit,
    modifier: Modifier
) {
    val compact = LocalConfiguration.current.screenWidthDp < 150 + 195 * LocalDensity.current.fontScale
    Row(
        Modifier
            .fillMaxWidth()
            .then(
                if (dragging) Modifier
                    .background(Palette.Panel)
                    .border(1.dp, Palette.Line2, RoundedCornerShape(12.dp))
                else Modifier
            )
            .clickable(onClick = onEdit)
            .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(row.name, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = Palette.Ink)
                if (row.isWatch) {
                    Text(
                        "观望", fontSize = 10.sp, color = Palette.GoldDeep,
                        modifier = Modifier
                            .padding(start = 6.dp)
                            .background(Palette.GoldSoft, RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
                if (!compact) Text(row.code, fontSize = 11.sp, color = Palette.Sub, modifier = Modifier.padding(start = 7.dp))
            }
            Spacer(Modifier.height(4.dp))
            val price = if (row.price > 0) Fmt.price(row.price) else "—"
            val bp = row.buyPrice
            val thresholdPrice = bp?.let { Fmt.price(it) } ?: "—"
            val yield = Fmt.pct(row.yieldOnPrice)
            val extra = if (row.price > 0 && bp != null && row.price > bp)
                " · 相差 " + Fmt.pct(1 - bp / row.price, 1) else ""
            val details = if (compact) listOf(
                "${row.code} · $price ${LocalExchange.current.unit}", "股息率 $yield", "提醒价 $thresholdPrice"
            ) else listOf("现价 $price · 股息率 $yield", "提醒价 $thresholdPrice$extra")
            details.forEach { line ->
                Text(line, style = NumStyle.copy(fontSize = 11.5.sp, lineHeight = 17.sp), color = Palette.Sub)
            }
        }
        Column(Modifier.widthIn(max = if (compact) 84.dp else 112.dp), horizontalAlignment = Alignment.End) {
            Amount(
                if (row.threshold > 0) "≥ ${row.addYieldLabel}%" else "未设阈值", size = 14,
                color = if (row.hit) Palette.PrimaryDeep else Palette.Ink2
            )
            Spacer(Modifier.height(3.dp))
            Text(
                if (row.threshold <= 0) "设置 ›" else if (row.hit) "已达标 ›" else "修改 ›",
                fontSize = 11.5.sp,
                fontWeight = if (row.hit) FontWeight.SemiBold else FontWeight.Normal,
                color = if (row.hit) Palette.Primary else Palette.Sub
            )
        }
        Box(
            modifier
                .size(44.dp)
                .semantics { contentDescription = "拖动排序" },
            contentAlignment = Alignment.Center
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                repeat(3) {
                    Box(Modifier.width(13.dp).height(1.6.dp).background(Palette.Sub.copy(alpha = 0.55f)))
                }
            }
        }
    }
}

/** 改阈值弹层（状态驱动：由编辑目标是否为 null 决定显隐） */
@Composable
private fun ThresholdSheet(vm: LedgerViewModel, row: ThresholdRow, onClose: () -> Unit) {
    var th by remember(row.code) {
        mutableStateOf(if (row.threshold > 0) Fmt.threshold(row.threshold) else "")
    }
    val threshold = if (th.isBlank()) 0.0 else Fmt.toNum(th)?.takeIf { it.isFinite() && it >= 0 }
    BottomSheet(
        title = "股息率提醒 · ${row.name}",
        onDismiss = onClose,
        confirmEnabled = threshold != null,
        onConfirm = {
            if (threshold != null) {
                vm.setThreshold(row.id, row.code, row.isWatch, threshold)
                onClose()
            }
        }
    ) {
        Field("股息率不低于（%）", th, { th = it }, numeric = true, placeholder = "填 0 或留空关闭提醒")
        if (threshold == null) Text("请输入有效的非负数", color = Palette.Up, fontSize = 12.sp)
        if (row.isWatch) {
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = {
                vm.deleteWatch(row.code) { vm.toast("已移除 ${row.name}") }
                onClose()
            }) { Text("从观望里移除", fontSize = 12.5.sp, color = Palette.Up) }
        }
        Text(
            "当前：现价 ${if (row.price > 0) Fmt.price(row.price) else "—"}，每股年派息 " +
                    (if (row.dps > 0) Fmt.price(row.dps) else "—") + "，现价股息率 ${Fmt.pct(row.yieldOnPrice)}" +
                    (threshold?.takeIf { it > 0.0 && row.dps > 0 }?.let { "。对应价格约 ${Fmt.price(row.dps * 100 / it)} ${LocalExchange.current.unit}" } ?: ""),
            fontSize = 11.5.sp, color = Palette.Sub, lineHeight = 17.sp
        )
    }
}

/** 添加观望：搜索 + 多选 + 统一阈值 */
@Composable
private fun AddWatchSheet(vm: LedgerViewModel, onClose: () -> Unit) {
    val st by vm.state.collectAsState()
    var keyword by remember { mutableStateOf("") }
    var th by remember { mutableStateOf("") }
    val target = if (th.isBlank()) 0.0 else Fmt.toNum(th)?.takeIf { it >= 0 }

    BottomSheet(
        title = "添加观望股" + if (st.selectedCodes.isNotEmpty()) "（已选 ${st.selectedCodes.size}）" else "",
        confirmText = if (st.selectedCodes.isEmpty()) "加入观望" else "加入观望（${st.selectedCodes.size}）",
        confirmEnabled = st.selectedCodes.isNotEmpty() && target != null,
        onDismiss = {
            vm.clearSearch()
            onClose()
        },
        onConfirm = {
            if (target != null) vm.addWatchSelected(target) { msg ->
                vm.toast(msg)
                onClose()
            }
        }
    ) {
        Field(
            "名称或代码", keyword,
            {
                keyword = it
                vm.search(it)
            },
            placeholder = "名称或代码，如 ${LocalExchange.current.example}"
        )

        if (st.searching) {
            Text("搜索中…", fontSize = 11.5.sp, color = Palette.Sub, modifier = Modifier.padding(bottom = 8.dp))
        }

        if (st.candidates.isNotEmpty()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                st.candidates.forEach { c ->
                    CandidateRow(c) { vm.toggleCandidate(c.code) }
                }
            }
            Spacer(Modifier.height(10.dp))
        } else if (!st.searching && keyword.isNotBlank()) {
            Text(
                "未找到匹配的${LocalExchange.current.title}标的，试试证券代码",
                fontSize = 11.5.sp, color = Palette.Sub
            )
            Spacer(Modifier.height(10.dp))
        }

        Field(
            "股息率不低于（%）", th, { th = it }, numeric = true, placeholder = "例如 5.5"
        )
        if (target == null) Text("请输入有效的非负数", color = Palette.Up, fontSize = 12.sp)
    }
}

@Composable
private fun CandidateRow(c: Candidate, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (c.selected) Palette.Panel else Palette.Card, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(18.dp)
                .background(
                    if (c.selected) Palette.Primary else Palette.Card,
                    RoundedCornerShape(5.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            if (c.selected) Text("✓", fontSize = 11.sp, color = androidx.compose.ui.graphics.Color.White)
            else Box(
                Modifier.fillMaxSize().background(
                    androidx.compose.ui.graphics.Color.Transparent,
                    RoundedCornerShape(5.dp)
                )
            )
        }
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(c.name, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = Palette.Ink)
                Text(c.code, fontSize = 11.sp, color = Palette.Sub, modifier = Modifier.padding(start = 6.dp))
            }
            Spacer(Modifier.height(2.dp))
            Text(
                "现价 " + (if (c.price > 0) Fmt.price(c.price) else if (c.loading) "…" else "—") +
                        " · 股息率 " + (if (c.loading) "…" else Fmt.pct(c.yieldOnPrice)),
                fontSize = 11.sp, color = Palette.Sub
            )
        }
        Text(
            c.typeLabel, fontSize = 10.sp, color = Palette.Sub,
            modifier = Modifier
                .background(Palette.Panel, RoundedCornerShape(4.dp))
                .padding(horizontal = 5.dp, vertical = 1.dp)
        )
    }
    Spacer(Modifier.height(4.dp))
}
