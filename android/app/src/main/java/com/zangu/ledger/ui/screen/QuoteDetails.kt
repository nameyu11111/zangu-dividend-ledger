package com.zangu.ledger.ui.screen

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zangu.ledger.domain.calc.MarketHours
import com.zangu.ledger.ui.Fmt
import com.zangu.ledger.ui.components.BottomSheet
import com.zangu.ledger.ui.theme.Palette
import com.zangu.ledger.ui.vm.UiState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val time = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US)
private fun checked(ts: Long) = time.format(Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()))

internal fun quoteSummary(st: UiState, count: Int): String {
    val result = st.lastCheck
    val tag = if (count > 0) "$count 只持仓" else "${st.watch.size} 只观望"
    return when {
        st.loading -> "正在读取账本…"
        count == 0 && st.watch.isEmpty() -> "数据存本机 · 离线可用"
        result == null && st.checking -> "$tag · 正在检查"
        result == null && st.quoteTime > 0 -> "缓存行情 ${Fmt.timeMin(st.quoteTime)}"
        result == null -> "$tag · 待刷新"
        result.received.isEmpty() -> "刷新失败 · ${checked(result.checkedAt)}"
        result.missing.isNotEmpty() -> "部分缺失 · ${checked(result.checkedAt)}"
        result.delayed.isNotEmpty() -> "行情延迟 · ${checked(result.checkedAt)}"
        else -> "$tag · 已查 ${checked(result.checkedAt)}"
    }
}

@Composable
internal fun QuoteDetails(st: UiState, refresh: () -> Unit, dismiss: () -> Unit) {
    val result = st.lastCheck
    val entries = st.items.filter { it.isHolding }.map { it.code to it.name } + st.watch.map { it.code to it.name }
    BottomSheet("行情详情", if (st.checking) "正在刷新…" else "立即刷新", !st.checking && entries.isNotEmpty(),
        onDismiss = dismiss, onConfirm = refresh) {
        Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            Text("${st.exchange.title} · ${MarketHours.status(st.exchange)}", color = Palette.Primary,
                fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text("前台常规时段每 15 秒检查，实际报价可能延迟。时间为手机当地时间。",
                color = Palette.Sub, lineHeight = 18.sp, fontSize = 12.sp, modifier = Modifier.padding(vertical = 7.dp))
            if (result != null) Text("${checked(result.checkedAt)}  ${result.summary()}",
                fontSize = 13.sp, color = Palette.Ink2, modifier = Modifier.padding(bottom = 10.dp))
            if (entries.isEmpty()) Text("暂无持仓和观望股", color = Palette.Sub)
            entries.forEach { (code, name) ->
                val q = st.quotes[code]
                val status = when {
                    q == null -> "暂无行情"
                    result == null || code !in result.received -> "缓存"
                    code in result.delayed -> "延迟"
                    code in result.advanced -> "已更新"
                    else -> "报价未变"
                }
                HorizontalDivider(color = Palette.Line)
                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(name, color = Palette.Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text("$code · $status", color = Palette.Sub, fontSize = 12.sp)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(q?.let { Fmt.price(it.price) + " " + st.exchange.unit } ?: "—",
                            color = Palette.Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        if (q != null && q.tradeTime > 0) Text("行情 " + Fmt.timeMin(q.tradeTime) +
                            ":" + checked(q.tradeTime).takeLast(2), fontSize = 12.sp, color = Palette.Sub)
                    }
                }
            }
        }
    }
}
