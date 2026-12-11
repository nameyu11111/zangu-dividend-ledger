package com.zangu.ledger.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zangu.ledger.App
import com.zangu.ledger.domain.calc.Calc
import com.zangu.ledger.ui.screen.*
import com.zangu.ledger.ui.theme.Palette
import com.zangu.ledger.ui.vm.LedgerViewModel
import java.util.Date

/** 应用根：底部 4 tab、统一顶栏、页面切换。 */
enum class Tab(val label: String) {
    OVERVIEW("总览"), HOLDINGS("持仓"), DIVS("分红"), PLAN("攒股")
}

@Composable
fun AppRoot(vm: LedgerViewModel = viewModel()) {
    var tab by remember { mutableStateOf(Tab.OVERVIEW) }
    var showSettings by remember { mutableStateOf(false) }
    val ctx = LocalContext.current

    val notifyPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) {
            val ok = ContextCompat.checkSelfPermission(
                ctx, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!ok) notifyPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        kotlinx.coroutines.delay(2500)
        runCatching { App.instance.scheduler.runCheckNow() }
        vm.autoRecordDividends(silent = true)
    }

    /* 交易时段内每 60 秒自动刷一次；切后台/锁屏自动停。
       回到前台先立刻刷新一次，之后严格按 60 秒间隔，避免开屏先看旧价。 */
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(Unit) {
        lifecycleOwner.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            vm.refreshQuotesSilently()
            while (true) {
                kotlinx.coroutines.delay(60_000L)
                vm.refreshQuotesSilently()
            }
        }
    }
    val st by vm.state.collectAsState()

    LaunchedEffect(st.toast) {
        if (st.toast != null) {
            kotlinx.coroutines.delay(1900)
            vm.clearToast()
        }
    }

    // 下一笔分红在 7 天内：每次临近只提醒一次（本地 SharedPreferences 去重，不上传）
    LaunchedEffect(st.items, st.dividends, st.divHist) {
        if (st.items.isEmpty()) return@LaunchedEffect
        val next = Calc.upcomingDividends(st.items, st.dividends, st.divHist, Date()).firstOrNull()
            ?: return@LaunchedEffect
        val days = Calc.daysBetween(next.event.date, Date())?.let { -it } ?: return@LaunchedEffect
        if (days !in 0..7) return@LaunchedEffect
        val prefs = ctx.getSharedPreferences("upcoming_dividend_notice", Context.MODE_PRIVATE)
        val key = next.code + "|" + next.event.date
        if (prefs.getBoolean(key, false)) return@LaunchedEffect
        prefs.edit().putBoolean(key, true).apply()
        App.instance.notifier.notifyText(
            "下一笔分红临近",
            "${next.name} ${next.event.date} 预计 ${Fmt.moneyInt(next.event.net)} 元（历史推算）"
        )
    }

    if (showSettings) {
        BackHandler { showSettings = false }
        Scaffold(containerColor = Palette.Bg) { pad ->
            Box(
                Modifier.padding(pad).fillMaxSize().background(Palette.Bg),
                contentAlignment = Alignment.TopCenter
            ) {
                Box(Modifier.widthIn(max = 640.dp).fillMaxHeight()) {
                    SettingsScreen(vm) { showSettings = false }
                }
            }
        }
        return
    }

    Scaffold(
        containerColor = Palette.Bg,
        topBar = {
            AppHeader(
                refreshing = st.refreshing,
                subtitle = when {
                    st.loading -> "正在读取本地数据…"
                    st.refreshedAt > 0 -> "${st.items.size} 只持仓 · 行情 " + Fmt.timeMin(st.refreshedAt) + " 更新"
                    st.quoteTime > 0 -> "${st.items.size} 只持仓 · 行情 " + Fmt.timeMin(st.quoteTime) + " 更新"
                    st.quoteDate != null -> "${st.items.size} 只持仓 · 行情 ${st.quoteDate} 更新"
                    st.items.isNotEmpty() -> "${st.items.size} 只持仓 · 尚未拉取行情"
                    else -> "数据存本机 · 离线可用"
                },
                onRefresh = { vm.refresh { msg -> vm.toast(msg) } },
                onSettings = { showSettings = true }
            )
        },
        bottomBar = {
            Column {
                HorizontalDivider(color = Palette.Line)
                NavigationBar(containerColor = Palette.Card, tonalElevation = 0.dp) {
                    Tab.entries.forEach { t ->
                        NavigationBarItem(
                            selected = tab == t,
                            onClick = { tab = t },
                            icon = { Icon(iconOf(t), contentDescription = t.label) },
                            label = {
                                Text(
                                    t.label,
                                    fontSize = 11.sp,
                                    fontWeight = if (tab == t) FontWeight.SemiBold else FontWeight.Normal
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Palette.PrimaryDeep,
                                selectedTextColor = Palette.PrimaryDeep,
                                unselectedIconColor = Palette.Sub,
                                unselectedTextColor = Palette.Sub,
                                indicatorColor = Palette.PrimarySoft
                            )
                        )
                    }
                }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize().background(Palette.Bg), contentAlignment = Alignment.TopCenter) {
            // 宽屏（>=600dp）时限宽 640dp 并水平居中，避免内容拉满。
            // 注意 widthIn 要在 fillMaxHeight 之前，否则 fillMaxSize 会先把宽度锁死，限宽失效。
            Box(Modifier.widthIn(max = 640.dp).fillMaxHeight()) {
                if (st.loading && st.items.isEmpty()) {
                    LoadingSkeleton()
                } else {
                    when (tab) {
                        Tab.OVERVIEW -> OverviewScreen(
                            vm,
                            onGoHoldings = { tab = Tab.HOLDINGS },
                            onAddItem = { tab = Tab.HOLDINGS }
                        )
                        Tab.HOLDINGS -> HoldingsScreen(vm)
                        Tab.DIVS -> DivsScreen(vm)
                        Tab.PLAN -> PlanScreen(vm, onGoSettings = { showSettings = true })
                    }
                }
            }
            st.toast?.let { msg ->
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 18.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                    color = Palette.Ink,
                    contentColor = Palette.Card,
                    shape = RoundedCornerShape(12.dp),
                    shadowElevation = 8.dp
                ) {
                    Text(
                        msg,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp)
                    )
                }
            }
        }
    }
}

private fun iconOf(t: Tab): ImageVector = when (t) {
    Tab.OVERVIEW -> Icons.Filled.PieChart
    Tab.HOLDINGS -> Icons.Filled.List
    Tab.DIVS -> Icons.Filled.Paid
    Tab.PLAN -> Icons.Filled.TrendingUp
}

@Composable
private fun LoadingSkeleton() {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Box(
            Modifier.fillMaxWidth().height(188.dp)
                .background(Palette.Primary.copy(alpha = 0.28f), RoundedCornerShape(20.dp))
        )
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            repeat(2) {
                Box(
                    Modifier.weight(1f).height(72.dp)
                        .background(Palette.Card, RoundedCornerShape(16.dp))
                        .border(1.dp, Palette.Line, RoundedCornerShape(16.dp))
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            repeat(2) {
                Box(
                    Modifier.weight(1f).height(72.dp)
                        .background(Palette.Card, RoundedCornerShape(16.dp))
                        .border(1.dp, Palette.Line, RoundedCornerShape(16.dp))
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Box(
            Modifier.fillMaxWidth().height(112.dp)
                .background(Palette.Card, RoundedCornerShape(18.dp))
                .border(1.dp, Palette.Line, RoundedCornerShape(18.dp))
        )
    }
}

@Composable
private fun AppHeader(
    refreshing: Boolean,
    subtitle: String,
    onRefresh: () -> Unit,
    onSettings: () -> Unit
) {
    Column(Modifier.fillMaxWidth().background(Palette.Bg)) {
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 18.dp, end = 12.dp, top = 10.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("攒股收息", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Palette.Ink)
                    Text(
                        "账本",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Palette.PrimaryDeep,
                        modifier = Modifier
                            .padding(start = 8.dp)
                            .background(Palette.PrimarySoft, RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                Text(
                    subtitle,
                    fontSize = 11.5.sp,
                    color = Palette.Sub,
                    modifier = Modifier.padding(top = 5.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            HeaderAction(onClick = onRefresh, enabled = !refreshing, description = "刷新行情") {
                if (refreshing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = Palette.Primary
                    )
                } else {
                    Icon(Icons.Filled.Refresh, contentDescription = null, tint = Palette.Primary, modifier = Modifier.size(19.dp))
                }
            }
            Spacer(Modifier.width(8.dp))
            HeaderAction(onClick = onSettings, description = "设置") {
                Icon(Icons.Filled.Settings, contentDescription = null, tint = Palette.Ink2, modifier = Modifier.size(19.dp))
            }
        }
        HorizontalDivider(color = Palette.Line)
    }
}

@Composable
private fun HeaderAction(
    onClick: () -> Unit,
    description: String,
    enabled: Boolean = true,
    content: @Composable () -> Unit
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .size(44.dp)
            .semantics { contentDescription = description }
            .background(Palette.Card, RoundedCornerShape(14.dp))
            .border(1.dp, Palette.Line, RoundedCornerShape(14.dp))
    ) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
}
