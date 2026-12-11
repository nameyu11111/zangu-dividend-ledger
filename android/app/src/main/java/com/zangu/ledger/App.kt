package com.zangu.ledger

import android.app.Application
import com.zangu.ledger.data.local.AppDatabase
import com.zangu.ledger.data.local.DividendTombstones
import com.zangu.ledger.data.notify.AndroidPermissionGate
import com.zangu.ledger.data.notify.LocalNotifier
import com.zangu.ledger.data.notify.OnOpenCheck
import com.zangu.ledger.data.remote.DataSourceRegistry
import com.zangu.ledger.data.remote.EastmoneyDividend
import com.zangu.ledger.data.remote.EastmoneyMarket
import com.zangu.ledger.data.remote.TencentMarket
import com.zangu.ledger.data.repo.LedgerRepo
import com.zangu.ledger.domain.notify.CheckScheduler
import com.zangu.ledger.domain.notify.Notifier
import com.zangu.ledger.domain.notify.PermissionGate

/**
 * 手工依赖装配（不引 Hilt：本项目规模小，手工装配更透明、启动更快）。
 *
 * 这里是**唯一**决定「用哪个实现」的地方：
 * - 现在：CheckScheduler = OnOpenCheck（方案1）
 * - 将来：改成 PeriodicCheck（方案2）只改这一行，其他代码不动。
 */
class App : Application() {

    lateinit var db: AppDatabase
        private set
    lateinit var sources: DataSourceRegistry
        private set
    lateinit var repo: LedgerRepo
        private set
    lateinit var tombstones: DividendTombstones
        private set
    lateinit var notifier: Notifier
        private set
    lateinit var scheduler: CheckScheduler
        private set
    lateinit var permissions: PermissionGate
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        db = AppDatabase.get(this)

        sources = DataSourceRegistry().apply {
            addMarket(EastmoneyMarket())     // 主源
            addMarket(TencentMarket())       // 兜底源
            addDividend(EastmoneyDividend())
        }
        tombstones = DividendTombstones(
            getSharedPreferences(DividendTombstones.FILE, MODE_PRIVATE)
        )
        repo = LedgerRepo(db, sources, tombstones)
        notifier = LocalNotifier(this)
        permissions = AndroidPermissionGate(this)
        // 方案1：打开时检查。方案2 落地时把这里换成 PeriodicCheck(repo::hits) 即可。
        scheduler = OnOpenCheck(loadHits = { repo.hits() }, notifier = notifier)

        // 调试用：把备份文件放到 App 私有目录 files/seed.json，启动时导入后自动删除。
        // 只在 debug 包生效，release 不会走这段（避免留后门）。
        if (BuildConfig.DEBUG) {
            // 放后台线程：导入里有 runBlocking 查库，放主线程会明显拖慢冷启动
            Thread {
                runCatching {
                    val f = java.io.File(filesDir, "seed.json")
                    if (f.exists()) {
                        com.zangu.ledger.data.exchange.JsonExchangeImpl(db, "debug-seed")
                            .import(f.readBytes(), com.zangu.ledger.data.exchange.ExchangeFormat.JSON_V1)
                        f.delete()
                    }
                }
            }.start()
        }
    }

    companion object {
        lateinit var instance: App
            private set
    }
}
