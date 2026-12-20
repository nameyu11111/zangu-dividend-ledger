package com.zangu.ledger.ui.vm

import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zangu.ledger.App
import com.zangu.ledger.data.ocr.ScreenshotReader
import com.zangu.ledger.domain.model.SlipBatch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 只在内存中保留待核对文本；不落盘原图，不保存相册访问权限。 */
internal class ScreenshotDraft(val batch: SlipBatch, state: UiState) {
    private val known = (state.items.map { it.name to it.code } + state.watch.map { it.name to it.code })
        .groupBy({ it.first }, { it.second }).mapValues { it.value.distinct().singleOrNull() }
    private val explicit = batch.slips.groupBy { it.name }.mapValues { (_, entries) ->
        entries.mapNotNull { it.code }.distinct().singleOrNull()
    }
    val slips = batch.slips.map { it.copy(code = it.code ?: known[it.name] ?: explicit[it.name]) }
        .toMutableStateList()
    val choices = mutableStateMapOf<Int, Boolean>()
    var expanded by mutableStateOf<Int?>(null)
    var onlyIssues by mutableStateOf(false)
    var saving by mutableStateOf(false)
    var failure by mutableStateOf<String?>(null)
}

internal class ScreenshotViewModel : ViewModel() {
    var draft by mutableStateOf<ScreenshotDraft?>(null)
        private set
    var error by mutableStateOf<String?>(null)
    private val _progress = MutableStateFlow<String?>(null)
    val progress = _progress.asStateFlow()
    private var reading: Job? = null

    fun dismiss() { draft = null }
    fun cancel() { reading?.cancel() }

    fun scan(uris: List<Uri>, state: UiState) {
        if (uris.isEmpty() || reading?.isCompleted == false) return
        if (uris.size > MAX_IMAGES) {
            error = "每次最多选择 $MAX_IMAGES 张成交截图"
            return
        }
        error = null
        reading = viewModelScope.launch {
            _progress.value = "正在准备识别…"
            try {
                val batch = ScreenshotReader.readBatch(App.instance, uris) { i, count, tile, total ->
                    val label = "正在识别 $i / $count 张"
                    _progress.value = if (total > 1) "$label · 第 $tile / $total 段" else label
                }
                if (batch.slips.isEmpty()) error = batch.unread.take(3).joinToString("\n")
                else draft = ScreenshotDraft(batch, state)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = "识别暂时失败，请重新选择截图"
            } finally {
                _progress.value = null
            }
        }
    }

    companion object {
        const val MAX_IMAGES = 10
    }
}
