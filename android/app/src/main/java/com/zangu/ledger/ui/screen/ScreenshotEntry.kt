package com.zangu.ledger.ui.screen

import com.zangu.ledger.domain.model.Exchange
import com.zangu.ledger.ui.components.LocalExchange
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.rotate
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zangu.ledger.ui.vm.ScreenshotViewModel
import com.zangu.ledger.ui.vm.ScreenshotDraft
import com.zangu.ledger.domain.model.ReviewedTrade
import com.zangu.ledger.domain.model.TradeReview
import com.zangu.ledger.domain.model.TradeKey
import com.zangu.ledger.domain.model.TradeSlip
import com.zangu.ledger.ui.Fmt
import com.zangu.ledger.ui.components.Amount
import com.zangu.ledger.ui.components.BottomSheet
import com.zangu.ledger.ui.components.Field
import com.zangu.ledger.ui.theme.Palette
import com.zangu.ledger.ui.vm.LedgerViewModel
import com.zangu.ledger.ui.vm.UiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.LocalDate

@Composable
internal fun ScreenshotEntry(vm: LedgerViewModel, state: UiState, compact: Boolean) {
    val scanner: ScreenshotViewModel = viewModel()
    val progress by scanner.progress.collectAsState()
    val busy = progress != null
    val picker = rememberLauncherForActivityResult(PickMultipleVisualMedia(ScreenshotViewModel.MAX_IMAGES)) {
        scanner.scan(it, state)
    }
    fun pick() {
        scanner.error = null
        picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
    }

    progress?.let { label ->
        AlertDialog(onDismissRequest = scanner::cancel, containerColor = Palette.Card,
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Palette.Primary)
                    Spacer(Modifier.width(12.dp))
                    Text(label, fontSize = 14.sp)
                }
            },
            confirmButton = { TextButton(onClick = scanner::cancel) { Text("取消识别") } })
    }

    FilledTonalButton(
        onClick = ::pick, enabled = !busy && !state.loading,
        modifier = Modifier.height(40.dp), shape = RoundedCornerShape(12.dp),
        contentPadding = PaddingValues(horizontal = if (compact) 10.dp else 14.dp),
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = Palette.Primary, contentColor = Palette.Card)
    ) {
        if (!compact) {
            if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            else Icon(Icons.Outlined.DocumentScanner, null, Modifier.size(17.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(if (busy) "识别中…" else "截图记账", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
    }
    scanner.error?.let { message ->
        AlertDialog(onDismissRequest = { scanner.error = null }, containerColor = Palette.Card,
            title = { Text("未能识别交易", fontSize = 18.sp) },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = ::pick) { Text("重新选图") } },
            dismissButton = { TextButton(onClick = { scanner.error = null }) { Text("取消") } })
    }
    scanner.draft?.let { ReviewScreenshot(it, vm, state, scanner::dismiss) }
}

@Composable
private fun ReviewScreenshot(draft: ScreenshotDraft, vm: LedgerViewModel, state: UiState, close: () -> Unit) {
    val batch = draft.batch
    val review = remember(state.items, state.watch, state.trades, state.exchange) {
        TradeReview(state.items, state.watch, state.trades.mapTo(mutableSetOf()) {
            TradeKey(it.code, it.date, it.side, it.price, it.qty, it.executionTime)
        }, state.exchange)
    }
    val single = batch.slips.size == 1 && batch.unread.isEmpty()
    val slips = draft.slips
    val choices = draft.choices
    val pending = remember { mutableStateListOf<String>() }
    var expanded by draft::expanded
    var onlyIssues by draft::onlyIssues
    var saving by draft::saving
    var failure by draft::failure
    var confirmDuplicates by remember { mutableStateOf(false) }
    // 只查未匹配的买入名称，结果用于同名买卖。手工填写或清空过的代码不被覆盖。
    LaunchedEffect(Unit) {
        val limit = Semaphore(3)
        slips.filter { !it.sell && it.code == null }.map { it.name }.distinct().forEach { name ->
            pending.add(name)
            launch {
                try {
                    val code = limit.withPermit { vm.exactStockCode(name) } ?: return@launch
                    slips.indices.forEach { i ->
                        val row = slips[i]
                        if (row.name == name && row.code == null) slips[i] = row.copy(code = code)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // 离线时可手填代码。
                } finally {
                    pending.remove(name)
                }
            }
        }
    }

    val ordered by remember(review, draft) { derivedStateOf { review.check(slips, choices) } }
    val rows = ordered.sortedBy { it.index }
    val selected = ordered.filter { it.selected }
    val duplicates = selected.count { it.duplicate }
    val bad = selected.count { it.problem != null }
    val first = rows.first()
    val suspects = rows.count { it.duplicate }
    val invalid = rows.count { it.problem != null && !it.duplicate }
    val hasIssues = suspects > 0 || invalid > 0 || batch.unread.isNotEmpty()
    val filtering = onlyIssues && (hasIssues || expanded != null)
    // 过滤和展开只影响展示。始终按整批时间顺序核对，修改后保留正在编辑的行。
    val visible = if (filtering) rows.filter { it.problem != null || it.duplicate || it.index == expanded } else rows
    LaunchedEffect(filtering) { if (!filtering) onlyIssues = false }
    val action = if (first.trade.sell) "卖出" else "买入"
    val matching = slips.any { it.code == null && it.name in pending }
    val ready = if (single) first.problem == null else !matching && selected.isNotEmpty() && bad == 0
    fun save(confirmed: Boolean) {
        if (saving || !ready) return
        if (!confirmed && (if (single) first.duplicate else duplicates > 0)) {
            confirmDuplicates = true
            return
        }
        saving = true
        failure = null
        val failed: (String) -> Unit = { saving = false; failure = it }
        if (single) {
            val t = first.trade
            vm.saveTrade(t, allowNew = !t.sell, allowDuplicate = confirmed, onError = failed) {
                vm.toast("已记录$action · ${t.name} ${Fmt.shares(t.qty)} 股")
                close()
            }
        } else vm.saveBatch(selected, confirmed, failed, close)
    }

    fun change(i: Int, value: TradeSlip) {
        if (saving) return
        failure = null
        val old = slips[i]
        slips[i] = if (old.name != value.name) value.copy(code = review.localCode(value.name).orEmpty()) else value
        if (old.code != value.code && value.code?.let { state.exchange.normalize(it) == it } == true) {
            // 离线补一次代码，同图内未匹配的同名记录一起补齐。
            slips.indices.filter { slips[it].name == value.name && slips[it].code == null }
                .forEach { slips[it] = slips[it].copy(code = value.code) }
        }
    }

    BottomSheet(
        title = if (single) "核对$action · ${first.trade.executionTime.orEmpty()}" else if (batch.imageCount > 1) "批量记账 · ${batch.imageCount} 张 / ${rows.size} 笔" else "批量记账 · ${rows.size} 笔",
        confirmText = when {
            saving -> "正在保存…"
            !single && matching -> "正在匹配证券代码…"
            !single && bad > 0 -> "请核对或取消勾选 $bad 笔"
            !single && selected.isEmpty() -> "请选择要记账的交易"
            filtering -> "确认全部已选（${selected.size} 笔）"
            !single -> "确认记账（${selected.size} 笔）"
            !first.trade.sell && state.items.none { it.code == first.trade.code } -> "确认买入并新建持仓"
            else -> "确认记录$action"
        },
        confirmEnabled = ready && !saving,
        onDismiss = { if (!saving) close() },
        onConfirm = { save(false) }
    ) {
        if (single) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                TradeFields(slips[0], first, slips[0].name in pending) { change(0, it) }
            }
        } else {
            val editing = expanded != null && WindowInsets.ime.getBottom(LocalDensity.current) > 0
            if (!editing) {
                val buys = selected.filterNot { it.trade.sell }
                val sells = selected.filter { it.trade.sell }
                Row(Modifier.fillMaxWidth().background(Palette.PrimarySoft, RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp)) {
                    BatchTotal("买入支出", buys, Modifier.weight(1f))
                    BatchTotal("卖出到账", sells, Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("已选 ${selected.size} / ${rows.size} 笔", fontSize = 13.sp, color = Palette.Ink,
                        fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    if (filtering) {
                        TextButton(onClick = { expanded = null; onlyIssues = false }) {
                            Text("返回全部", fontSize = 13.sp, color = Palette.Primary)
                        }
                    } else {
                        TextButton(enabled = !saving, onClick = { choices.clear(); failure = null }) {
                            Text("自动勾选", fontSize = 12.sp, color = Palette.Primary)
                        }
                        TextButton(enabled = !saving, onClick = {
                            val all = selected.size != rows.size
                            rows.forEach { choices[it.index] = all }
                            failure = null
                        }) {
                            Text(if (selected.size == rows.size) "取消全选" else "全选", fontSize = 12.sp, color = Palette.Primary)
                        }
                    }
                }
                if (hasIssues && !filtering) {
                    val hint = listOfNotNull(
                        if (suspects > 0) "疑似重复 $suspects 笔" else null,
                        if (invalid > 0) "待修改 $invalid 笔" else null,
                        if (batch.unread.isNotEmpty()) "未识别 ${batch.unread.size} 处" else null
                    ).joinToString(" · ")
                    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp)
                        .background(Palette.GoldSoft, RoundedCornerShape(10.dp))
                        .clickable { expanded = null; onlyIssues = true }
                        .heightIn(min = 42.dp).padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(hint, fontSize = 12.sp, color = Palette.GoldDeep, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(6.dp))
                        Text("只看待核对", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Palette.GoldDeep)
                    }
                }
            }
            val list = rememberLazyListState()
            LaunchedEffect(filtering, expanded) {
                val index = visible.indexOfFirst { it.index == expanded }
                if (index >= 0) list.animateScrollToItem(index)
                else if (filtering) list.scrollToItem(0)
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)
                .heightIn(max = LocalConfiguration.current.screenHeightDp.dp * 0.55f), state = list) {
                items(visible, key = { it.index }) { row ->
                    val i = row.index
                    val slip = slips[i]
                    val open = expanded == i
                    val searching = slip.code == null && slip.name in pending
                    HorizontalDivider(color = Palette.Line)
                    TradeSummary(row, slip, open, searching, batch.imageCount > 1, onExpand = {
                        expanded = if (open) null else i
                    }, onChecked = { checked ->
                        if (!saving) {
                            // 冻结其它勾选，取消某笔时不自动选中另一条疑似重复记录。
                            rows.forEach { if (slips[it.index].code != null) choices[it.index] = it.selected }
                            choices[i] = checked
                            failure = null
                        }
                    })
                    Column(Modifier.fillMaxWidth().animateContentSize(tween(210))) {
                        if (open) {
                            TradeFields(slip, row, searching) { change(i, it) }
                            Spacer(Modifier.height(12.dp))
                        }
                    }
                }
                items(batch.unread) { reason ->
                    Text("未入账 · $reason", color = Palette.GoldDeep, fontSize = 12.sp,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp))
                }
            }
            if (!editing) Text(if (slips.any { it.inferredYear }) "年份已推算，请核对。按成交时间记账。"
                else "按成交时间依次记账。", color = Palette.Sub, fontSize = 11.5.sp,
                modifier = Modifier.padding(top = 8.dp))
        }
        failure?.let { Text(it, color = Palette.Up, fontSize = 13.sp) }
    }

    if (confirmDuplicates) AlertDialog(
        onDismissRequest = { confirmDuplicates = false }, containerColor = Palette.Card,
        title = { Text("可能重复记账", fontSize = 18.sp) },
        text = { Text("选中记录中有 ${if (single) 1 else duplicates} 笔同日同价同量的交易，成交时间重合或缺失。确定是不同的成交吗？") },
        confirmButton = { TextButton(onClick = { confirmDuplicates = false; save(true) }) { Text("仍然记录") } },
        dismissButton = { TextButton(onClick = { confirmDuplicates = false }) { Text("返回核对") } }
    )
}

@Composable
private fun BatchTotal(label: String, rows: List<ReviewedTrade>, modifier: Modifier) {
    Column(modifier) {
        Text("$label · ${rows.size} 笔", fontSize = 12.sp, color = Palette.Sub)
        Spacer(Modifier.height(4.dp))
        Amount(if (rows.all { it.reconciled }) "${LocalExchange.current.sign}${Fmt.money(rows.sumOf { it.trade.net })}" else "待核对",
            size = 16, color = Palette.Primary)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TradeSummary(row: ReviewedTrade, s: TradeSlip, open: Boolean, searching: Boolean, multiple: Boolean,
                         onExpand: () -> Unit, onChecked: (Boolean) -> Unit) {
    val warning = when {
        searching -> "正在匹配证券代码…"
        row.problem != null -> row.problem
        row.duplicate -> if (row.selected) "疑似重复，确认时请再次核对" else "疑似重复，已跳过"
        else -> null
    }
    Row(Modifier.fillMaxWidth().clickable(onClick = onExpand).padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = row.selected, onCheckedChange = onChecked,
            colors = CheckboxDefaults.colors(checkedColor = Palette.Primary, uncheckedColor = Palette.PrimaryMuted))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (s.sell) "卖" else "买", fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    color = if (s.sell) Palette.Down else Palette.Up,
                    modifier = Modifier.background(if (s.sell) Palette.DownSoft else Palette.UpSoft,
                        RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 1.dp))
                Spacer(Modifier.width(6.dp))
                Text(s.name, fontSize = 15.sp, color = Palette.Ink, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text((if (s.sell) "+" else "−") + Fmt.money(s.net), fontSize = 14.sp,
                    color = Palette.Ink, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${s.code.orEmpty()}   ${s.quantity} 股 × ${s.price}", fontSize = 12.sp, color = Palette.Ink2)
                Text("手续费 ${s.fee}", fontSize = 12.sp, color = Palette.Ink2)
            }
            Text("${s.date}  ${row.trade.executionTime.orEmpty()}" + if (multiple) "   ·   图 ${s.sourceImage}" else "", fontSize = 11.5.sp, color = Palette.Sub)
            if (warning != null) Text(warning, fontSize = 12.sp, color = Palette.GoldDeep)
        }
        val turn by animateFloatAsState(if (open) 180f else 0f, tween(210), label = "交易箭头")
        Icon(Icons.Filled.KeyboardArrowDown, if (open) "收起" else "核对修改", tint = Palette.Sub,
            modifier = Modifier.size(22.dp).rotate(turn))
    }
}

@Composable
private fun TradeFields(s: TradeSlip, row: ReviewedTrade, searching: Boolean, change: (TradeSlip) -> Unit) {
    Row(Modifier.fillMaxWidth().background(if (row.reconciled) Palette.DownSoft else Palette.GoldSoft,
        RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text((if (s.sell) "到账" else "支出") + "  ${LocalExchange.current.sign}${Fmt.money(s.net)}",
            fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Palette.Ink)
        Text(if (row.reconciled) "金额相符" else "金额待核对", fontSize = 12.sp,
            color = if (row.reconciled) Palette.Down else Palette.GoldDeep)
    }
    Spacer(Modifier.height(13.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.weight(1f)) { Field("证券名称", s.name, { change(s.copy(name = it.trim())) }) }
        Box(Modifier.weight(1f)) {
            Field("证券代码", s.code.orEmpty(), { change(s.copy(code = it.trim())) }, numeric = LocalExchange.current != Exchange.US, placeholder = LocalExchange.current.example)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.weight(1f)) { Field("成交价（${LocalExchange.current.unit}）", s.price, { change(s.copy(price = it)) }, numeric = true) }
        Box(Modifier.weight(1f)) { Field("数量（股）", s.quantity, { change(s.copy(quantity = it)) }, numeric = true) }
        Box(Modifier.weight(1f)) { Field("手续费（${LocalExchange.current.unit}）", s.fee, { change(s.copy(fee = it)) }, numeric = true) }
    }
    StartDateDropdown(s.date.toString(), if (s.inferredYear) "成交日期 · 截图未显示年份，请核对" else "成交日期") {
        change(s.copy(date = LocalDate.parse(it), inferredYear = false))
    }
    Field("成交时间（可输入 1003 或 100305）", s.time, { raw ->
        change(s.copy(time = raw.trim().replace('：', ':')))
    }, numeric = true, placeholder = "10:03")
    val after = row.before + if (s.sell) -row.trade.qty else row.trade.qty
    Text(if (searching && s.code == null) "正在匹配证券代码…" else row.problem ?:
        "持仓  ${Fmt.shares(row.before)} 股  →  ${Fmt.shares(after)} 股",
        fontSize = 13.sp, color = if (row.problem != null) Palette.GoldDeep else Palette.Ink2)
}
