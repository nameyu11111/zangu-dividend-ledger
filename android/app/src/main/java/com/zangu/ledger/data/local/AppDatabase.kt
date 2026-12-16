package com.zangu.ledger.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * 数据库定义。
 *
 * 纪律（SOP 三·5·2）：只加 Migration，**禁止** fallbackToDestructiveMigration ——
 * 那会在升级时清空用户账本数据。
 * 新增列需要在下方注册迁移并验证旧数据。
 */
@Database(
    entities = [
        ItemEntity::class,
        LotEntity::class,
        WatchEntity::class,
        DividendEntity::class,
        DivHistEntity::class,
        QuoteEntity::class,
        CfgEntity::class,
        NotifyLogEntity::class,
        OpLogEntity::class,
        TradeEntity::class
    ],
    version = 6,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun itemDao(): ItemDao
    abstract fun lotDao(): LotDao
    abstract fun watchDao(): WatchDao
    abstract fun dividendDao(): DividendDao
    abstract fun divHistDao(): DivHistDao
    abstract fun quoteDao(): QuoteDao
    abstract fun cfgDao(): CfgDao
    abstract fun notifyLogDao(): NotifyLogDao
    abstract fun opLogDao(): OpLogDao
    abstract fun tradeDao(): TradeDao

    companion object {
        @Volatile private var INSTANCE: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "zangu.db"
                ).addMigrations(*MIGRATIONS).build().also { INSTANCE = it }
            }

        /** 迁移表：新增版本时在这里登记，并在下方定义 Migration 对象 */
        /** v1 → v2：新增操作日志表（不删任何用户数据） */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `op_log` (" +
                            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "`date` TEXT NOT NULL, `text` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)"
                )
            }
        }

        /** v3 → v4：行情表加 tradeTime（行情接口时间戳，供分钟级显示与相对日期） */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `quote` ADD COLUMN `tradeTime` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v2 → v3：新增成交记录表（含买卖与手续费） */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `trade` (" +
                            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "`code` TEXT NOT NULL, `name` TEXT NOT NULL, `side` TEXT NOT NULL, " +
                            "`date` TEXT NOT NULL, `price` REAL NOT NULL, `qty` REAL NOT NULL, " +
                            "`fee` REAL NOT NULL, `netAmount` REAL NOT NULL, " +
                            "`costPrice` REAL NOT NULL, `createdAt` INTEGER NOT NULL)"
                )
            }
        }

        /** v4 → v5：保留原始时间精度。旧记录无成交时刻，NULL 代表未知。 */
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `trade` ADD COLUMN `executionTime` TEXT")
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                listOf("hkGoal", "hkExpense", "hkTax", "usGoal", "usExpense", "usTax").forEach { column ->
                    db.execSQL("ALTER TABLE cfg ADD COLUMN $column REAL")
                }
                db.execSQL("ALTER TABLE trade ADD COLUMN beforeState TEXT")
            }
        }

        val MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
    }
}
