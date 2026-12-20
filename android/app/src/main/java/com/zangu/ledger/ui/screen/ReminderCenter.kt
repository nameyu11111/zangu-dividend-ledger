package com.zangu.ledger.ui.screen

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.zangu.ledger.App
import com.zangu.ledger.data.local.NotifyLogEntity
import com.zangu.ledger.data.notify.LocalNotifier
import com.zangu.ledger.ui.Fmt
import com.zangu.ledger.domain.model.Exchange
import com.zangu.ledger.ui.Tab
import com.zangu.ledger.ui.components.*
import com.zangu.ledger.ui.theme.Palette
import com.zangu.ledger.ui.vm.UiState
import kotlinx.coroutines.awaitCancellation

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReminderCenter(state: UiState, records: List<NotifyLogEntity>, showHistory: Boolean,
                            onDismiss: () -> Unit, navigate: (Tab, Exchange) -> Unit) {
    val app = App.instance
    val scheduler = app.scheduler
    val context = LocalContext.current
    val options by scheduler.options.collectAsState()
    val check by scheduler.status.collectAsState()
    var allowed by remember { mutableStateOf(app.notifier.canNotify()) }
    var scheduled by remember { mutableStateOf(scheduler.isPeriodicEnabled) }
    var history by rememberSaveable(showHistory) { mutableStateOf(showHistory) }
    var requested by rememberSaveable { mutableStateOf(false) }
    var feedback by remember { mutableStateOf("") }
    fun sync() {
        scheduler.reconcile()
        allowed = app.notifier.canNotify()
        scheduled = scheduler.isPeriodicEnabled
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        requested = true
        sync()
        feedback = if (allowed) "系统已允许通知" else "未获得通知权限，可前往系统设置开启"
    }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, options) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            sync()
            awaitCancellation()
        }
    }
    LaunchedEffect(history, records) {
        if (history) records.firstOrNull()?.let { scheduler.markRead(it.notifiedAt) }
    }
    fun systemSettings() {
        val global = context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
        val intent = Intent(if (global && !allowed) Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS
            else Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID, LocalNotifier.CHANNEL)
        runCatching { context.startActivity(intent) }.recoverCatching {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")))
        }.onFailure { feedback = "请在系统设置中打开攒股收息的通知权限" }
    }

    fun requestNotification() {
        if (Build.VERSION.SDK_INT >= 33 && !requested && !app.permissions.hasNotificationPermission())
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        else systemSettings()
    }

    ModalBottomSheet(onDismissRequest = onDismiss, dragHandle = null, containerColor = Palette.Bg,
        modifier = Modifier.statusBarsPadding(), sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.94f).navigationBarsPadding().padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("提醒中心", fontWeight = FontWeight.Bold, fontSize = 21.sp, color = Palette.Ink,
                    modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "关闭提醒中心") }
            }
            val running = allowed && scheduled && options.active
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp)
                .background(Palette.PrimaryDeep, RoundedCornerShape(20.dp)).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(if (running) Icons.Outlined.NotificationsActive else Icons.Outlined.NotificationsOff,
                    null, tint = Palette.GoldOnDark, modifier = Modifier.size(26.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(when {
                        !options.enabled -> "已暂停主动提醒"
                        !options.active -> "请选择提醒类型"
                        !allowed -> "系统通知未开启"
                        !scheduled -> "后台任务未安排"
                        else -> "后台检查已开启"
                    }, color = Palette.Card, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(5.dp))
                    Text(if (running && options.yields && options.usSession) "含美股常规时段  ·  约每 30 分钟"
                        else if (running) "北京时间 09:00–20:00  ·  约每 30 分钟"
                        else "提醒设置仅保存在这台设备", color = Palette.OnPrimaryDim, fontSize = 12.sp)
                }
            }
            if (!allowed && options.active) {
                Button(onClick = ::requestNotification, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    Text(if (requested || app.permissions.hasNotificationPermission()) "前往系统设置" else "允许系统通知")
                }
            }
            SectionSwitch("提醒设置", "最近提醒", history) { history = it }
            SectionPages(history, Modifier.weight(1f).fillMaxWidth()) { recent ->
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(top = 14.dp, bottom = 32.dp)) {
                    if (recent) {
                        RecentAlerts(records, state, navigate)
                    } else {
                        CardBox {
                            ToggleRow("主动提醒", options.enabled) {
                                feedback = ""
                                scheduler.update(options.copy(enabled = it))
                            }
                            AnimatedVisibility(options.enabled) {
                                Column {
                                    HorizontalDivider(color = Palette.Line)
                                    ToggleRow("股息率达标", options.yields,
                                        "持仓与观望 · 每只每交易日最多一次") {
                                        scheduler.update(options.copy(yields = it))
                                    }
                                    AnimatedVisibility(options.yields) {
                                        ToggleRow("美股夜间提醒", options.usSession, "仅纽约常规时段，可能在深夜推送") {
                                            scheduler.update(options.copy(usSession = it))
                                        }
                                    }
                                    AnimatedVisibility(options.yields) {
                                        TextButton(onClick = { navigate(Tab.PLAN, state.exchange) }, contentPadding = PaddingValues(0.dp)) {
                                            Text("设置各股提醒阈值", fontSize = 13.sp)
                                            Icon(Icons.AutoMirrored.Filled.ArrowForward, null,
                                                Modifier.padding(start = 4.dp).size(16.dp))
                                        }
                                    }
                                    HorizontalDivider(color = Palette.Line)
                                    ToggleRow("预计分红临近", options.dividends, "按历史推算 · 同一预计日期仅提醒一次") {
                                        scheduler.update(options.copy(dividends = it))
                                    }
                                    AnimatedVisibility(options.dividends) {
                                        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            listOf(1, 3, 7).forEach { days ->
                                                val selected = options.leadDays == days
                                                Surface(onClick = { scheduler.update(options.copy(leadDays = days)) },
                                                    color = if (selected) Palette.Primary else Palette.Panel,
                                                    shape = RoundedCornerShape(10.dp), modifier = Modifier.weight(1f)) {
                                                    Box(Modifier.heightIn(min = 42.dp), contentAlignment = Alignment.Center) {
                                                        Text("提前 $days 天", fontSize = 12.sp, fontWeight = FontWeight.Medium,
                                                            color = if (selected) Palette.Card else Palette.Ink2)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    HorizontalDivider(color = Palette.Line)
                                    ToggleRow("隐藏通知详情", options.hideDetails, "在应用内查看标的与数值") {
                                        scheduler.update(options.copy(hideDetails = it))
                                    }
                                }
                            }
                        }

                        SectionHead("检查与权限")
                        CardBox {
                            StatusLine("系统通知", if (allowed) "可用" else "未允许")
                            StatusLine("上次后台检查", if (check.backgroundAt > 0) Fmt.timeMin(check.backgroundAt) else "尚未执行")
                            if (check.at > 0) {
                                StatusLine("最近检查", Fmt.timeMin(check.at))
                                StatusLine("检查结果", check.message)
                            }
                            Text("系统省电策略可能延后检查。若长期未执行，请检查后台运行与自启动设置。",
                                fontSize = 12.sp, color = Palette.Sub, lineHeight = 18.sp,
                                modifier = Modifier.padding(top = 7.dp, bottom = 12.dp))
                            if (allowed) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = ::systemSettings, modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 5.dp)) { Text("系统设置", fontSize = 13.sp) }
                                    Button(onClick = {
                                        feedback = if (app.notifier.test()) "测试通知已发送" else "发送失败，请检查系统通知设置"
                                        sync()
                                    }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 5.dp)) {
                                        Text("测试通知", fontSize = 13.sp)
                                    }
                                }
                            }
                            if (feedback.isNotEmpty()) Text(feedback, color = Palette.Primary, fontSize = 13.sp,
                                modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, hint: String? = null, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = change).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(label, color = Palette.Ink, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            hint?.let { Text(it, color = Palette.Sub, fontSize = 11.5.sp, lineHeight = 17.sp) }
        }
        Switch(checked, onCheckedChange = null)
    }
}

@Composable
private fun StatusLine(title: String, detail: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, color = Palette.Sub, fontSize = 13.sp, modifier = Modifier.weight(.43f))
        Text(detail, color = Palette.Ink, fontSize = 13.sp, modifier = Modifier.weight(.57f),
            textAlign = androidx.compose.ui.text.style.TextAlign.End)
    }
}

@Composable
private fun RecentAlerts(records: List<NotifyLogEntity>, st: UiState, navigate: (Tab, Exchange) -> Unit) {
    val names = remember(st.items, st.watch) {
        st.items.associate { it.code to it.name } + st.watch.associate { it.code to it.name }
    }
    if (records.isEmpty()) {
        CardBox { EmptyHint("暂无提醒记录") }
        return
    }
    records.forEach { entry ->
        val forecast = entry.code.startsWith("div:")
        val code = entry.code.removePrefix("div:")
        CardBox(Modifier.padding(bottom = 9.dp), onClick = { navigate(if (forecast) Tab.DIVS else Tab.PLAN, Exchange.from(code)) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (forecast) "预计分红" else "股息率达标", color = if (forecast) Palette.GoldDeep else Palette.Primary,
                    fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.weight(1f))
                Text(Fmt.timeMin(entry.notifiedAt), fontSize = 12.sp, color = Palette.Sub)
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${Exchange.from(code).title} · ${names[code] ?: code}", fontSize = 16.sp, color = Palette.Ink, fontWeight = FontWeight.Bold)
                    Text(if (forecast) "${entry.date} · 历史推算，以公告为准"
                        else "$code · 提醒时股息率 ${Fmt.pct(entry.yieldAt)}", fontSize = 12.sp, color = Palette.Sub)
                }
                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = Palette.Primary, modifier = Modifier.size(18.dp))
            }
        }
    }
}
