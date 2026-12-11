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
import com.zangu.ledger.data.exchange.ExchangeFormat
import com.zangu.ledger.data.exchange.JsonExchangeImpl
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
fun SettingsScreen(vm: LedgerViewModel, onBack: () -> Unit) {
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
    var showImport by remember { mutableStateOf(false) }

    val stamp = remember { SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date()) }

    // 导出 JSON
    val exportJson = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        runCatching {
            val bytes = JsonExchangeImpl(App.instance.db, "2.0.0").export(ExchangeFormat.JSON_V1)
            ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            vm.toast("备份已导出")
        }.onFailure { vm.toast("导出失败：${it.message}") }
    }

    // 年度红利税报告：CSV
    val exportTaxCsv = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        runCatching {
            val bytes = TaxReport(App.instance.db).csv()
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
            val bytes = TaxReport(App.instance.db).pdf()
            ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            vm.toast("年度税报 PDF 已导出")
        }.onFailure { vm.toast("导出失败：${it.message}") }
    }

    // 导入 JSON
    val importJson = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        runCatching {
            val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: throw IllegalStateException("读不到文件")
            val r = JsonExchangeImpl(App.instance.db, "2.0.0")
                .import(bytes, ExchangeFormat.JSON_V1)
            vm.load()
            vm.toast("已导入 ${r.items} 只持仓、${r.dividends} 笔分红、${r.watch} 只观望")
        }.onFailure { vm.toast("导入失败：${it.message}") }
    }

    if (showReset) {
        AlertDialog(
            onDismissRequest = { showReset = false },
            title = { Text("清空全部数据？", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "持仓、批次、观望、分红、派息史、行情缓存全部删除，设置恢复默认。\n" +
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

    if (showImport) {
        AlertDialog(
            onDismissRequest = { showImport = false },
            title = { Text("导入并覆盖当前数据？", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "当前在册 ${st.items.size} 只持仓、${st.dividends.size} 笔分红、${st.watch.size} 只观望，导入后将被覆盖。",
                    fontSize = 13.sp, lineHeight = 19.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showImport = false
                    importJson.launch(arrayOf("application/json", "*/*"))
                }) { Text("导入", color = Palette.Up) }
            },
            dismissButton = {
                TextButton(onClick = { showImport = false }) { Text("取消", color = Palette.Sub) }
            },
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

        SectionHead("收息目标")
        CardBox {
            Field(
                "月收息目标（元）", monthGoal, { monthGoal = it }, numeric = true
            )
            Field(
                "年度生活支出（元）", annualExpense, { annualExpense = it }, numeric = true
            )
            Field(
                "默认红利税率（%）", taxDefault, { taxDefault = it }, numeric = true
            )
            Button(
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

        SectionHead("数据备份")
        CardBox {
            OutlinedButton(
                onClick = { exportJson.launch("zangu_backup_$stamp.json") },
                modifier = Modifier.fillMaxWidth().height(44.dp),
                shape = RoundedCornerShape(9.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Palette.Ink2),
                border = androidx.compose.foundation.BorderStroke(1.dp, Palette.Line2)
            ) { Text("导出备份（JSON）", fontSize = 13.5.sp) }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { showImport = true },
                modifier = Modifier.fillMaxWidth().height(44.dp),
                shape = RoundedCornerShape(9.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Palette.Ink2),
                border = androidx.compose.foundation.BorderStroke(1.dp, Palette.Line2)
            ) { Text("导入备份（覆盖当前数据）", fontSize = 13.5.sp) }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { exportTaxPdf.launch("zangu_tax_report_$stamp.pdf") },
                modifier = Modifier.fillMaxWidth().height(44.dp),
                shape = RoundedCornerShape(9.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Palette.Ink2),
                border = androidx.compose.foundation.BorderStroke(1.dp, Palette.Line2)
            ) { Text("导出年度税报（PDF）", fontSize = 13.5.sp) }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { exportTaxCsv.launch("zangu_tax_report_$stamp.csv") },
                modifier = Modifier.fillMaxWidth().height(44.dp),
                shape = RoundedCornerShape(9.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Palette.Ink2),
                border = androidx.compose.foundation.BorderStroke(1.dp, Palette.Line2)
            ) { Text("导出年度税报（CSV）", fontSize = 13.5.sp) }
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
                Text("2.5.1", style = NumStyle.copy(fontSize = 12.sp), color = Palette.Ink2)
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
                    "${st.items.size} 只持仓 · ${st.dividends.size} 笔分红 · ${st.watch.size} 只观望",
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
            "攒股收息账本 · v2.5.1 安卓版",
            fontSize = 11.sp, color = Palette.Sub,
            modifier = Modifier.fillMaxWidth().padding(bottom = 80.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}
