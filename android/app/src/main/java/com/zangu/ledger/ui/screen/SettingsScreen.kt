package com.zangu.ledger.ui.screen

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zangu.ledger.App
import com.zangu.ledger.data.exchange.TaxReport
import com.zangu.ledger.ui.Fmt
import com.zangu.ledger.ui.components.*
import com.zangu.ledger.ui.theme.NumStyle
import com.zangu.ledger.ui.theme.Palette
import com.zangu.ledger.ui.vm.LedgerViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * S7 设置页：目标与税率、备份导入导出、关于。
 * 导入导出复用 data/exchange 的接口实现，不在这里写业务。
 */
@Composable
fun SettingsScreen(vm: LedgerViewModel, onAlerts: () -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val st by vm.state.collectAsState()
    var monthGoal by remember(st.monthGoal) {
        mutableStateOf(if (st.monthGoal > 0) Fmt.inputNum(st.monthGoal) else "")
    }
    var annualExpense by remember(st.annualExpense) {
        mutableStateOf(if (st.annualExpense > 0) Fmt.inputNum(st.annualExpense) else "")
    }
    var taxDefault by remember(st.taxDefault) { mutableStateOf(st.taxDefault.toString()) }
    var showReset by remember { mutableStateOf(false) }

    val stamp = remember { SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date()) }

    // 导出 JSON
    val exportJson = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        vm.exportBackup(uri)
    }

    // 年度红利税报告：CSV
    val exportTaxCsv = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        runCatching {
            val bytes = TaxReport(App.instance.db, st.exchange).csv()
            ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            vm.toast("年度税报 CSV 已导出")
        }.onFailure { vm.toast("导出失败：${it.message}") }
    }

    // 年度红利税报告：PDF
    val exportTaxPdf = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        runCatching {
            val bytes = TaxReport(App.instance.db, st.exchange).pdf()
            ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            vm.toast("年度税报 PDF 已导出")
        }.onFailure { vm.toast("导出失败：${it.message}") }
    }

    // 导入 JSON
    val importJson = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        vm.previewBackup(uri)
    }

    st.backupProgress?.let { label ->
        AlertDialog(onDismissRequest = {}, confirmButton = {}, containerColor = Palette.Card,
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Palette.Primary)
                    Spacer(Modifier.width(14.dp))
                    Text(label, color = Palette.Ink)
                }
            })
    }

    if (showReset) {
        AlertDialog(
            onDismissRequest = { showReset = false },
            title = { Text("清空全部数据？", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "全部市场的持仓、成交流水、批次、观望、分红、派息史、行情缓存全部删除，设置恢复默认。\n" +
                            "此操作不可恢复，建议先导出备份。",
                    fontSize = 13.sp, lineHeight = 19.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.resetAll { vm.toast("已清空全部数据") }
                    showReset = false
                }) { Text("确认清空", color = Palette.Up) }
            },
            dismissButton = {
                TextButton(onClick = { showReset = false }) { Text("取消", color = Palette.Sub) }
            },
            containerColor = Palette.Card
        )
    }

    st.backupPreview?.let { backup ->
        val data = backup.ledger
        AlertDialog(
            onDismissRequest = vm::cancelRestore,
            title = { Text("确认恢复这份备份？", fontSize = 18.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    backup.exportedAt?.let {
                        Text("导出时间  $it", color = Palette.Primary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Text("恢复后将覆盖全部市场的持仓、观望、分红和设置。", fontSize = 13.sp, color = Palette.Ink2)
                    Row(Modifier.fillMaxWidth()) {
                        Text("记录", Modifier.weight(1f), fontSize = 12.sp, color = Palette.Sub)
                        Text("当前", Modifier.weight(0.8f), fontSize = 12.sp, color = Palette.Sub)
                        Text("恢复后", Modifier.weight(0.8f), fontSize = 12.sp, color = Palette.Sub)
                    }
                    HorizontalDivider(color = Palette.Line)
                    listOf(
                        Triple("持仓", st.globalCounts[0], data.items.size),
                        Triple("观望", st.globalCounts[1], data.watch.size),
                        Triple("分红", st.globalCounts[2], data.dividends.size),
                        Triple("成交流水", st.globalCounts[3], backup.trades?.size)
                    ).forEach { (label, current, incoming) ->
                        Row(Modifier.fillMaxWidth()) {
                            Text(label, Modifier.weight(1f), fontSize = 13.sp)
                            Text(current.toString(), Modifier.weight(0.8f), fontSize = 13.sp)
                            Text(incoming?.toString() ?: "保留", Modifier.weight(0.8f), fontSize = 13.sp,
                                color = if (incoming != null && incoming < current) Palette.Up else Palette.Primary,
                                fontWeight = FontWeight.Bold)
                        }
                    }
                    if (backup.trades == null) {
                        Text("旧备份不包含成交流水。会保留手机原有流水，请留意与持仓的差异。", fontSize = 12.sp, color = Palette.GoldDeep)
                    } else Text("备份内的成交流水会替换当前流水。", fontSize = 12.sp, color = Palette.Ink2)
                    if (data.warnings.isNotEmpty()) Text(data.warnings.take(3).joinToString("\n"), color = Palette.GoldDeep, fontSize = 12.sp)
                }
            },
            confirmButton = { TextButton(onClick = vm::confirmRestore) { Text("确认覆盖", color = Palette.Up) } },
            dismissButton = { TextButton(onClick = vm::cancelRestore) { Text("取消", color = Palette.Sub) } },
            containerColor = Palette.Card
        )
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) { Text("‹ 返回", fontSize = 13.sp, color = Palette.Primary) }
            Spacer(Modifier.weight(1f))
            Text("设置", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Palette.Ink)
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.width(56.dp))
        }

        Spacer(Modifier.height(14.dp))
        CardBox(onClick = onAlerts) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("提醒中心", fontWeight = FontWeight.SemiBold, color = Palette.Ink, modifier = Modifier.weight(1f))
                Text("通知设置与记录  ›", color = Palette.Primary, fontSize = 13.sp)
            }
        }
        SectionHead("${st.exchange.title}收息目标 · ${st.exchange.currency}")
        CardBox {
            Field(
                "月收息目标（${st.exchange.unit}）", monthGoal, { monthGoal = it }, numeric = true
            )
            Field(
                "年度生活支出（${st.exchange.unit}）", annualExpense, { annualExpense = it }, numeric = true
            )
            Field(
                if (st.exchange == com.zangu.ledger.domain.model.Exchange.CN) "默认红利税率（%）" else "预估分红税率（%）", taxDefault, { taxDefault = it }, numeric = true
            )
            if (st.exchange != com.zangu.ledger.domain.model.Exchange.CN) Text("未设置时按 0% 预估，仅用于本市场。实际到账请按券商记录填写。", fontSize = 12.sp, color = Palette.Sub, modifier = Modifier.padding(bottom = 8.dp))
            val goalsValid = listOf(monthGoal, annualExpense).all {
                it.isBlank() || (Fmt.toNum(it) ?: -1.0) >= 0.0
            }
            val taxValid = taxDefault.isBlank() || (Fmt.toNum(taxDefault) ?: -1.0) in 0.0..100.0
            if (!goalsValid || !taxValid) Text(
                if (!goalsValid) "目标和支出请填写非负数" else "税率范围为 0–100%",
                fontSize = 12.sp, color = Palette.Up
            )
            Button(
                enabled = goalsValid && taxValid,
                onClick = {
                    vm.saveCfg(
                        monthGoal = Fmt.toNum(monthGoal) ?: 0.0,
                        annualExpense = Fmt.toNum(annualExpense) ?: 0.0,
                        taxDefault = Fmt.toNum(taxDefault) ?: 0.0
                    )
                    vm.toast("已保存")
                },
                modifier = Modifier.fillMaxWidth().height(44.dp),
                shape = RoundedCornerShape(9.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Palette.Primary)
            ) { Text("保存设置", fontSize = 14.sp) }
        }

        SectionHead("数据备份 · 全部市场")
        CardBox {
            OutlinedButton(
                onClick = { exportJson.launch("zangu_backup_$stamp.json") },
                modifier = Modifier.fillMaxWidth().height(44.dp),
                shape = RoundedCornerShape(9.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Palette.Ink2),
                border = androidx.compose.foundation.BorderStroke(1.dp, Palette.Line2)
            ) { Text("导出备份（含成交流水）", fontSize = 13.5.sp) }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { importJson.launch(arrayOf("application/json", "*/*")) },
                modifier = Modifier.fillMaxWidth().height(44.dp),
                shape = RoundedCornerShape(9.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Palette.Ink2),
                border = androidx.compose.foundation.BorderStroke(1.dp, Palette.Line2)
            ) { Text("导入备份（先预览）", fontSize = 13.5.sp) }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { exportTaxPdf.launch("zangu_tax_report_${st.exchange.currency}_$stamp.pdf") },
                modifier = Modifier.fillMaxWidth().height(44.dp),
                shape = RoundedCornerShape(9.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Palette.Ink2),
                border = androidx.compose.foundation.BorderStroke(1.dp, Palette.Line2)
            ) { Text("导出${st.exchange.title}年度税报（PDF）", fontSize = 13.5.sp) }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { exportTaxCsv.launch("zangu_tax_report_${st.exchange.currency}_$stamp.csv") },
                modifier = Modifier.fillMaxWidth().height(44.dp),
                shape = RoundedCornerShape(9.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Palette.Ink2),
                border = androidx.compose.foundation.BorderStroke(1.dp, Palette.Line2)
            ) { Text("导出${st.exchange.title}年度税报（CSV）", fontSize = 13.5.sp) }
        }

        SectionHead("危险操作")
        CardBox {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("清空全部数据", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Palette.Up)
                }
                OutlinedButton(
                    onClick = { showReset = true },
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Palette.Up),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Palette.Up.copy(alpha = 0.4f))
                ) { Text("清空", fontSize = 12.5.sp) }
            }
        }

        SectionHead("关于")
        CardBox {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("版本", fontSize = 12.sp, color = Palette.Sub)
                Text(com.zangu.ledger.BuildConfig.VERSION_NAME, style = NumStyle.copy(fontSize = 12.sp), color = Palette.Ink2)
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("数据存储", fontSize = 12.sp, color = Palette.Sub)
                Text("本机数据库，不上传", fontSize = 12.sp, color = Palette.Ink2)
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("在册记录", fontSize = 12.sp, color = Palette.Sub)
                Text(
                    "${st.globalCounts[0]} 只持仓 · ${st.globalCounts[2]} 笔分红 · ${st.globalCounts[1]} 只观望",
                    fontSize = 12.sp, color = Palette.Ink2
                )
            }
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = Palette.Line)
            Spacer(Modifier.height(10.dp))
            Text(
                "本软件仅用于个人学习与记账研究，不构成投资建议。行情来自公开接口，可能延迟或错误；据此操作风险自负。",
                fontSize = 11.5.sp,
                color = Palette.Sub,
                lineHeight = 18.sp
            )
        }

        Spacer(Modifier.height(24.dp))
        Text(
            "攒股收息账本 · v${com.zangu.ledger.BuildConfig.VERSION_NAME} 安卓版",
            fontSize = 11.sp, color = Palette.Sub,
            modifier = Modifier.fillMaxWidth().padding(bottom = 80.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}
