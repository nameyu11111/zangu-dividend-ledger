package com.zangu.ledger.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.material.icons.outlined.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zangu.ledger.App
import com.zangu.ledger.ui.components.ExchangeTabs
import com.zangu.ledger.ui.components.LocalExchange
import com.zangu.ledger.ui.screen.*
import com.zangu.ledger.ui.theme.Palette
import com.zangu.ledger.ui.vm.LedgerViewModel

/** 应用根：底部 4 tab、统一顶栏、页面切换。 */
enum class Tab(val label: String) {
    OVERVIEW("总览"), HOLDINGS("持仓"), DIVS("分红"), PLAN("攒股")
}

@Composable
fun AppRoot(vm: LedgerViewModel = viewModel(), reminderHistory: Boolean? = null, onHandled: () -> Unit = {}) {
    val st by vm.state.collectAsState()
    CompositionLocalProvider(LocalExchange provides st.exchange) {
        AppContent(vm, st, reminderHistory, onHandled)
    }
}

@Composable
private fun AppContent(vm: LedgerViewModel, st: com.zangu.ledger.ui.vm.UiState, reminderHistory: Boolean?, onHandled: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(Tab.OVERVIEW) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var center by rememberSaveable { mutableStateOf(false) }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    var openThresholds by rememberSaveable { mutableStateOf(false) }
    val scheduler = App.instance.scheduler
    val records by scheduler.history.collectAsState(initial = emptyList())
    val lastRead by scheduler.lastRead.collectAsState()
    val screenStates = rememberSaveableStateHolder()
    val unread = records.any { it.notifiedAt > lastRead }
    fun openCenter(history: Boolean) {
        showHistory = history
        center = true
    }
    LaunchedEffect(reminderHistory) {
        if (reminderHistory != null) {
            openCenter(reminderHistory)
            onHandled()
        }
    }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(2500)
        scheduler.runCheckNow()
        vm.autoRecordDividends(silent = true)
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    val watchKeys = st.items.filter { it.isHolding }.map { it.code } + st.watch.map { it.code }
    LaunchedEffect(lifecycleOwner, st.exchange, watchKeys, st.loading) {
        lifecycleOwner.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            scheduler.reconcile()
            vm.refreshQuotesSilently(resumed = true)
            while (true) {
                kotlinx.coroutines.delay(1500L)
                vm.refreshQuotesSilently()
            }
        }
    }
    var quoteInfo by rememberSaveable { mutableStateOf(false) }
    if (quoteInfo) QuoteDetails(st, refresh = { vm.refresh() }, dismiss = { quoteInfo = false })
    val holdingCount = st.items.count { it.isHolding }

    LaunchedEffect(st.toast) {
        if (st.toast != null) {
            kotlinx.coroutines.delay(1900)
            vm.clearToast()
        }
    }

    if (center) {
        ReminderCenter(st, records, showHistory, onDismiss = { center = false }, navigate = { destination, market ->
            vm.selectExchange(market)
            center = false
            showSettings = false
            openThresholds = destination == Tab.PLAN
            tab = destination
        })
    }

    if (showSettings) {
        BackHandler { showSettings = false }
        Scaffold(containerColor = Palette.Bg) { pad ->
            Box(
                Modifier.padding(pad).fillMaxSize().background(Palette.Bg),
                contentAlignment = Alignment.TopCenter
            ) {
                Box(Modifier.widthIn(max = 640.dp).fillMaxHeight()) {
                    SettingsScreen(vm, onAlerts = { openCenter(false) }) { showSettings = false }
                }
                st.toast?.let { message ->
                    Surface(Modifier.align(Alignment.BottomCenter).padding(18.dp),
                        color = Palette.Ink, contentColor = Palette.Card, shape = RoundedCornerShape(12.dp)) {
                        Text(message, modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp), fontSize = 13.sp)
                    }
                }
            }
        }
        return
    }

    Scaffold(
        containerColor = Palette.Bg,
        topBar = {
            Column(Modifier.fillMaxWidth().background(Palette.Bg), horizontalAlignment = Alignment.CenterHorizontally) {
            AppHeader(
                tab = tab, unread = unread,
                onAlerts = { openCenter(unread) },
                refreshing = st.refreshing,
                onQuoteInfo = { quoteInfo = true },
                checking = st.checking,
                subtitle = quoteSummary(st, holdingCount),
                onRefresh = { vm.refresh { msg -> vm.toast(msg) } },
                onSettings = { showSettings = true }
            )
            ExchangeTabs(st.exchange, vm::selectExchange)
            }
        },
        bottomBar = { LedgerNavigation(tab) { tab = it } }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize().background(Palette.Bg), contentAlignment = Alignment.TopCenter) {
            // 宽屏（>=600dp）时限宽 640dp 并水平居中，避免内容拉满。
            // 注意 widthIn 要在 fillMaxHeight 之前，否则 fillMaxSize 会先把宽度锁死，限宽失效。
            Box(Modifier.widthIn(max = 640.dp).fillMaxHeight()) {
                if (st.loading && st.items.isEmpty()) {
                    LoadingSkeleton()
                } else {
                    Crossfade(targetState = tab, animationSpec = tween(175), label = "切换账本页面") { page ->
                        screenStates.SaveableStateProvider(st.exchange.name + page.name) {
                            when (page) {
                                Tab.OVERVIEW -> OverviewScreen(vm, onGoHoldings = { tab = Tab.HOLDINGS })
                                Tab.HOLDINGS -> HoldingsScreen(vm)
                                Tab.DIVS -> DivsScreen(vm)
                                Tab.PLAN -> PlanScreen(vm, openThresholds, onShown = { openThresholds = false },
                                    onGoSettings = { showSettings = true })
                            }
                        }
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

@Composable
private fun LedgerNavigation(current: Tab, onSelect: (Tab) -> Unit) {
    Column(Modifier.fillMaxWidth().background(Palette.Card).navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally) {
        HorizontalDivider(color = Palette.Line)
        Row(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
            Tab.entries.forEach { tab ->
                val active = current == tab
                val tint = if (active) Palette.Primary else Palette.Sub
                val scale by animateFloatAsState(if (active) 1f else 0f, tween(180), label = "标签选中")
                Column(Modifier.weight(1f).selectable(active, role = Role.Tab, onClick = { onSelect(tab) })
                    .padding(bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.width(26.dp).height(3.dp).graphicsLayer { scaleX = scale }
                        .background(tint, RoundedCornerShape(bottomStart = 4.dp, bottomEnd = 4.dp)))
                    Spacer(Modifier.height(8.dp))
                    Icon(when (tab) {
                        Tab.OVERVIEW -> if (active) Icons.Filled.SpaceDashboard else Icons.Outlined.SpaceDashboard
                        Tab.HOLDINGS -> if (active) Icons.Filled.AccountBalanceWallet else Icons.Outlined.AccountBalanceWallet
                        Tab.DIVS -> if (active) Icons.Filled.CalendarMonth else Icons.Outlined.CalendarMonth
                        Tab.PLAN -> if (active) Icons.Filled.TrackChanges else Icons.Outlined.TrackChanges
                    }, null, tint = tint, modifier = Modifier.size(23.dp))
                    Spacer(Modifier.height(3.dp))
                    Text(tab.label, color = tint, fontSize = 11.5.sp, lineHeight = 16.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
                }
            }
        }
    }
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
    tab: Tab, refreshing: Boolean, subtitle: String, unread: Boolean, onRefresh: () -> Unit,
    onAlerts: () -> Unit, onSettings: () -> Unit, onQuoteInfo: () -> Unit, checking: Boolean
) {
    Box(Modifier.fillMaxWidth().statusBarsPadding(), contentAlignment = Alignment.Center) {
        Row(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(start = 18.dp, end = 6.dp, top = 8.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(when (tab) {
                    Tab.OVERVIEW -> "攒股收息"
                    Tab.HOLDINGS -> "我的持仓"
                    Tab.DIVS -> "分红记录"
                    Tab.PLAN -> "攒股计划"
                }, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Palette.Ink)
                Spacer(Modifier.height(2.dp))
                Text(if (refreshing) "正在更新行情…" else "$subtitle ›",
                    color = if (checking) Palette.Primary else Palette.Sub, fontSize = 11.5.sp, lineHeight = 16.sp,
                    modifier = Modifier.clickable(onClickLabel = "行情详情", onClick = onQuoteInfo))
            }
            IconButton(onClick = onRefresh, enabled = !refreshing,
                modifier = Modifier.semantics { contentDescription = "刷新行情" }) {
                if (refreshing) CircularProgressIndicator(Modifier.size(19.dp), strokeWidth = 2.dp)
                else Icon(Icons.Outlined.Refresh, null, tint = Palette.Ink2, modifier = Modifier.size(22.dp))
            }
            IconButton(onClick = onAlerts) {
                BadgedBox(badge = { if (unread) Badge(containerColor = Palette.Up) }) {
                    Icon(Icons.Outlined.Notifications, "提醒中心", tint = Palette.Ink)
                }
            }
            IconButton(onClick = onSettings) {
                Icon(Icons.Outlined.Settings, "设置", Modifier.size(22.dp), tint = Palette.Ink2)
            }
        }
    }
}
