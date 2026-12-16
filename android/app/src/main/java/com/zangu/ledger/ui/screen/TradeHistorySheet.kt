package com.zangu.ledger.ui.screen

import com.zangu.ledger.ui.components.LocalExchange
import com.zangu.ledger.ui.vm.LedgerViewModel
import com.zangu.ledger.data.repo.TradeRemoval
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zangu.ledger.data.local.TradeEntity
import com.zangu.ledger.ui.Fmt
import com.zangu.ledger.ui.components.Amount
import androidx.compose.animation.AnimatedContent
import com.zangu.ledger.ui.theme.Palette

internal data class HistorySummary(
    val entries: List<TradeEntity>, val spent: Double, val received: Double, val fees: Double
)

internal fun tradeHistory(trades: List<TradeEntity>, query: String, side: String): HistorySummary {
    val terms = query.trim().split(Regex("\\s+")).filter(String::isNotEmpty)
    val entries = trades.filter { t ->
        (side.isEmpty() || t.side == side) && terms.all { term ->
            t.code.contains(term, ignoreCase = true) || t.name.contains(term, ignoreCase = true) ||
                t.date.contains(term.replace('/', '-'))
        }
    }
    return HistorySummary(entries,
        entries.sumOf { if (it.side == "buy") it.netAmount else 0.0 },
        entries.sumOf { if (it.side == "sell") it.netAmount else 0.0 },
        entries.sumOf { it.fee })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TradeHistorySheet(vm: LedgerViewModel, trades: List<TradeEntity>, close: () -> Unit) {
    var deleting by remember { mutableStateOf<TradeEntity?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(message) {
        if (message != null) {
            kotlinx.coroutines.delay(2400)
            message = null
        }
    }
    var query by rememberSaveable { mutableStateOf("") }
    var side by rememberSaveable { mutableStateOf("") }
    val summary = remember(trades, query, side) { tradeHistory(trades, query, side) }
    val days = remember(summary) { summary.entries.groupBy { it.date } }
    val list = rememberLazyListState()
    LaunchedEffect(query, side) { list.scrollToItem(0) }
    ModalBottomSheet(
        onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Palette.Card, shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
        dragHandle = null
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.9f).navigationBarsPadding().imePadding()
            .padding(horizontal = 18.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("成交流水", fontWeight = FontWeight.Bold, fontSize = 20.sp, color = Palette.Ink)
                Text("  ${summary.entries.size} 笔", fontSize = 13.sp, color = Palette.Sub)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = close) { Icon(Icons.Filled.Close, "关闭流水", tint = Palette.Sub) }
            }
            message?.let { Text(it, fontSize = 13.sp, color = Palette.Primary, modifier = Modifier.padding(bottom = 8.dp)) }
            if (trades.isEmpty()) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("还没有买卖流水", color = Palette.Ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(8.dp))
                        Text("截图记账或手动加减仓后，可在这里查账。", fontSize = 13.sp, color = Palette.Sub)
                        Spacer(Modifier.height(16.dp))
                        TextButton(onClick = close) { Text("返回持仓", color = Palette.Primary) }
                    }
                }
            } else {
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(query, { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    placeholder = { Text("名称、代码或日期", color = Palette.Sub, fontSize = 14.sp) },
                    leadingIcon = { Icon(Icons.Filled.Search, null, tint = Palette.Sub) },
                    trailingIcon = {
                        if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                            Icon(Icons.Filled.Close, "清除搜索", tint = Palette.Sub, modifier = Modifier.size(18.dp))
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = Palette.Line,
                        focusedBorderColor = Palette.Primary, unfocusedContainerColor = Palette.Bg))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("" to "全部", "buy" to "买入", "sell" to "卖出").forEach { (id, label) ->
                        FilterChip(selected = side == id, onClick = { side = id }, label = {
                            Text(label, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                        }, shape = RoundedCornerShape(10.dp),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Palette.Primary, selectedLabelColor = Palette.Card,
                                labelColor = Palette.Ink2))
                    }
                }
                LazyColumn(Modifier.fillMaxWidth().weight(1f), state = list, contentPadding = PaddingValues(bottom = 20.dp)) {
                    if (days.isEmpty()) {
                        item {
                            Column(Modifier.fillMaxWidth().padding(top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("没有符合条件的流水", color = Palette.Sub, fontSize = 14.sp)
                                TextButton(onClick = { query = ""; side = "" }) { Text("清除筛选", color = Palette.Primary) }
                            }
                        }
                    } else {
                        item {
                            Column(Modifier.fillMaxWidth().background(Palette.PrimarySoft, RoundedCornerShape(14.dp))
                                .padding(horizontal = 14.dp, vertical = 12.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (side != "sell") HistoryAmount("买入支出", summary.spent, Modifier.weight(1f))
                                    if (side != "buy") HistoryAmount("卖出到账", summary.received, Modifier.weight(1f))
                                }
                                Spacer(Modifier.height(7.dp))
                                Text("已含手续费 ${LocalExchange.current.sign}${Fmt.money(summary.fees)}", fontSize = 12.sp, color = Palette.Sub)
                            }
                        }
                        days.forEach { (date, entries) ->
                            item(key = "day_$date") {
                                Text("$date   ·   ${entries.size} 笔", color = Palette.Sub, fontSize = 12.sp,
                                    modifier = Modifier.padding(top = 18.dp, bottom = 5.dp))
                            }
                            items(entries, key = { it.id }) { trade ->
                                TradeHistoryRow(trade) { deleting = trade }
                                HorizontalDivider(color = Palette.Line)
                            }
                        }
                    }
                }
            }
        }
        deleting?.let { row ->
            DeleteTradeDialog(vm, row, dismiss = { deleting = null }) {
                message = "已删除这一笔流水"
                deleting = null
            }
        }
    }
}

@Composable
private fun HistoryAmount(label: String, amount: Double, modifier: Modifier) {
    Column(modifier) {
        Text(label, fontSize = 12.sp, color = Palette.Sub)
        Spacer(Modifier.height(3.dp))
        AnimatedContent(amount, label = "筛选合计") { value ->
            Amount("${LocalExchange.current.sign}${Fmt.money(value)}", size = 16, color = Palette.Primary)
        }
    }
}

@Composable
private fun TradeHistoryRow(t: TradeEntity, onDelete: () -> Unit) {
    val sell = t.side == "sell"
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (sell) "卖" else "买", fontSize = 12.sp, fontWeight = FontWeight.Bold,
                color = if (sell) Palette.Down else Palette.Up,
                modifier = Modifier.background(if (sell) Palette.DownSoft else Palette.UpSoft,
                    RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
            Spacer(Modifier.width(7.dp))
            Text(t.name, color = Palette.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text((if (sell) "+" else "−") + Fmt.money(t.netAmount), color = Palette.Ink,
                fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("${t.code}   ${Fmt.shares(t.qty)} 股 × ${Fmt.inputNum(t.price)}",
                modifier = Modifier.weight(1f), color = Palette.Ink2, fontSize = 12.sp)
            Text("手续费 ${Fmt.money(t.fee)}", color = Palette.Sub, fontSize = 12.sp)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(t.executionTime ?: t.date, color = Palette.Sub, fontSize = 12.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = onDelete, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = Modifier.heightIn(min = 40.dp)) {
                Text("删除", fontSize = 13.sp, color = Palette.Up, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun DeleteTradeDialog(vm: LedgerViewModel, row: TradeEntity, dismiss: () -> Unit, done: () -> Unit) {
    var preview by remember(row) { mutableStateOf<TradeRemoval?>(null) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var acknowledged by remember { mutableStateOf(false) }
    LaunchedEffect(row) {
        try {
            preview = vm.previewDeleteTrade(row)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            error = "无法核对这笔流水，请关闭后重试。"
        }
    }
    val plan = preview
    val unit = LocalExchange.current.unit
    AlertDialog(
        onDismissRequest = { if (!saving) dismiss() }, containerColor = Palette.Card,
        title = { Text("删除这笔交易？", fontSize = 19.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("${row.name}  ·  ${row.code}", fontWeight = FontWeight.SemiBold, color = Palette.Ink)
                Text(listOfNotNull(row.date, row.executionTime).joinToString("  ") + "  " +
                    (if (row.side == "sell") "卖出" else "买入") +
                    " ${Fmt.shares(row.qty)} 股 × ${Fmt.inputNum(row.price)} $unit",
                    fontSize = 13.sp, color = Palette.Ink2)
                when {
                    error != null -> Text(error.orEmpty(), fontSize = 13.sp, color = Palette.Up)
                    plan == null -> Text("正在核对持仓和批次…", color = Palette.Sub)
                    plan.historyOnly -> {
                        Text(plan.warning.orEmpty(), color = Palette.GoldDeep, fontSize = 13.sp)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(acknowledged, { acknowledged = it }, enabled = !saving)
                            Text("仅删除流水，保持持仓和成本不变", fontSize = 13.sp, color = Palette.Ink)
                        }
                    }
                    else -> {
                        Column(Modifier.fillMaxWidth().background(Palette.PrimarySoft, RoundedCornerShape(13.dp))
                            .padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("持仓   ${Fmt.shares(plan.previousShares ?: 0.0)} → ${Fmt.shares(plan.shares)} 股",
                                fontWeight = FontWeight.SemiBold, color = Palette.Ink, fontSize = 14.sp)
                            if (plan.removesPosition) {
                                Text(if (plan.restoresWatch) "移除这只持仓，恢复为观望" else "同时移除由本笔创建的持仓",
                                    fontSize = 13.sp, color = Palette.Ink2)
                            } else if (plan.shares > 0) {
                                Text("成本   ${Fmt.price(plan.previousCost ?: 0.0)} → ${Fmt.price(plan.cost ?: 0.0)} $unit",
                                    fontSize = 13.sp, color = Palette.Ink2)
                            }
                            if (plan.laterCount > 0) Text("将重算后续 ${plan.laterCount} 笔交易的成本和盈亏",
                                fontSize = 12.sp, color = Palette.Primary)
                        }
                        if (plan.legacy) Text("旧版流水按现有批次和历史成本反推，请核对以上结果。",
                            fontSize = 12.sp, color = Palette.GoldDeep)
                    }
                }
                Text("删除后无法恢复。已入账的分红会保留。", color = Palette.Sub, fontSize = 12.sp)
            }
        },
        confirmButton = {
            TextButton(enabled = !saving && error == null && plan != null && (!plan.historyOnly || acknowledged),
                onClick = {
                    if (plan != null && !saving) {
                        saving = true
                        vm.deleteTrade(plan, acknowledged) { reason ->
                            saving = false
                            if (reason == null) done() else error = reason
                        }
                    }
                }) {
                Text(if (saving) "正在删除…" else if (plan?.historyOnly == true) "仅删流水" else "永久删除",
                    color = if (saving || error != null || plan == null || (plan.historyOnly && !acknowledged))
                        Palette.Sub else Palette.Up, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(enabled = !saving, onClick = dismiss) { Text("取消") } }
    )
}
