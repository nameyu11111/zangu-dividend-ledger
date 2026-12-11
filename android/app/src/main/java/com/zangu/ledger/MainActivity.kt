package com.zangu.ledger

import android.os.Build
import android.os.Bundle
import android.view.Display
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.zangu.ledger.ui.AppRoot
import com.zangu.ledger.ui.theme.ZanguTheme

/**
 * 唯一 Activity。
 * 职责边界（SOP 一·2）：只做 setContent + 主题，不写业务逻辑。
 * 后续如果需要接收外部 App 传来的股票代码，在这里处理 intent 并把参数交给 AppRoot。
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyMaxRefreshRate()
        enableEdgeToEdge()
        setContent {
            ZanguTheme {
                AppRoot()
            }
        }
    }

    /**
     * 申请屏幕最高刷新率（小米 15 为 120Hz）。
     *
     * 做法：遍历当前显示支持的所有模式，选刷新率最高的那个，把它设为 preferredDisplayModeId。
     * 为什么不用 preferredRefreshRate：部分机型（含澎湃 OS）对浮点值不生效，按 modeId 指定更可靠。
     *
     * 注意：这只是「申请」，系统仍可能因省电模式/系统设置锁回 60Hz，属正常行为。
     */
    private fun applyMaxRefreshRate() {
        runCatching {
            val display: Display = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                this.display ?: return
            } else {
                @Suppress("DEPRECATION")
                windowManager.defaultDisplay ?: return
            }
            val modes = display.supportedModes ?: return
            val best = modes.maxByOrNull { it.refreshRate } ?: return
            window.attributes = window.attributes.apply {
                preferredDisplayModeId = best.modeId
                @Suppress("DEPRECATION")
                preferredRefreshRate = best.refreshRate
            }
        }
    }
}
