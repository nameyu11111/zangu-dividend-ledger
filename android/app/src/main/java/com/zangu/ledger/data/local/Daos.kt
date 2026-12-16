package com.zangu.ledger.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface ItemDao {
    /* sortIndex = -1 表示「未排过」，必须排在已排序项之后，否则会抢到最前 */
    @Query("SELECT * FROM item ORDER BY CASE WHEN sortIndex < 0 THEN 999999 ELSE sortIndex END ASC, code ASC")
    fun observeAll(): Flow<List<ItemEntity>>

    @Query("SELECT * FROM item ORDER BY CASE WHEN sortIndex < 0 THEN 999999 ELSE sortIndex END ASC, code ASC")
    suspend fun all(): List<ItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ItemEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ItemEntity>)

    @Query("SELECT * FROM item WHERE code = :code")
    suspend fun byCode(code: String): List<ItemEntity>

    @Query("DELETE FROM item WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM item")
    suspend fun clear()

    /* 按 code 匹配（一个标的只有一条持仓记录），调用方传的是股票代码 */
    @Query("UPDATE item SET addYield = :threshold WHERE id = :id AND code = :code")
    suspend fun setThreshold(id: String, code: String, threshold: Double): Int

    @Query("UPDATE item SET sortIndex = :idx WHERE code = :code")
    suspend fun setSort(code: String, idx: Int)
}

@Dao
interface LotDao {
    @Query("SELECT * FROM lot ORDER BY date ASC")
    fun observeAll(): Flow<List<LotEntity>>

    @Query("SELECT * FROM lot ORDER BY date ASC")
    suspend fun all(): List<LotEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(lots: List<LotEntity>)

    @Query("SELECT * FROM lot WHERE itemId = :itemId ORDER BY date ASC")
    suspend fun forItem(itemId: String): List<LotEntity>

    @Query("DELETE FROM lot WHERE itemId = :itemId")
    suspend fun deleteByItem(itemId: String)

    @Query("DELETE FROM lot")
    suspend fun clear()
}

@Dao
interface WatchDao {
    @Query("SELECT * FROM watch ORDER BY CASE WHEN sortIndex < 0 THEN 999999 ELSE sortIndex END ASC, code ASC")
    fun observeAll(): Flow<List<WatchEntity>>

    @Query("SELECT * FROM watch ORDER BY CASE WHEN sortIndex < 0 THEN 999999 ELSE sortIndex END ASC, code ASC")
    suspend fun all(): List<WatchEntity>

    @Query("SELECT * FROM watch WHERE code = :code LIMIT 1")
    suspend fun byCode(code: String): WatchEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(w: WatchEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(list: List<WatchEntity>)

    @Query("DELETE FROM watch WHERE code = :code")
    suspend fun deleteByCode(code: String)

    @Query("DELETE FROM watch")
    suspend fun clear()

    @Query("UPDATE watch SET addYield = :threshold WHERE id = :id AND code = :code")
    suspend fun setThreshold(id: String, code: String, threshold: Double): Int

    @Query("UPDATE watch SET sortIndex = :idx WHERE code = :code")
    suspend fun setSort(code: String, idx: Int)
}

@Dao
interface DividendDao {
    @Query("SELECT * FROM dividend WHERE code = :code")
    suspend fun byCode(code: String): List<DividendEntity>

    @Query("SELECT * FROM dividend ORDER BY payDate DESC")
    fun observeAll(): Flow<List<DividendEntity>>

    @Query("SELECT * FROM dividend ORDER BY payDate DESC")
    suspend fun all(): List<DividendEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(list: List<DividendEntity>)

    @Query("DELETE FROM dividend WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM dividend WHERE code = :code")
    suspend fun deleteByCode(code: String)

    @Query("DELETE FROM dividend")
    suspend fun clear()
}

@Dao
interface DivHistDao {
    @Query("SELECT * FROM div_hist")
    suspend fun all(): List<DivHistEntity>

    @Query("SELECT * FROM div_hist WHERE code = :code ORDER BY exDate DESC")
    suspend fun byCode(code: String): List<DivHistEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(list: List<DivHistEntity>)

    @Query("DELETE FROM div_hist WHERE code = :code")
    suspend fun deleteByCode(code: String)

    @Query("DELETE FROM div_hist")
    suspend fun clear()
}

@Dao
interface QuoteDao {
    @Query("SELECT * FROM quote")
    suspend fun all(): List<QuoteEntity>

    @Query("SELECT * FROM quote WHERE code = :code")
    suspend fun byCode(code: String): QuoteEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(list: List<QuoteEntity>)

    @Query("DELETE FROM quote")
    suspend fun clear()
}

@Dao
interface CfgDao {
    @Query("SELECT * FROM cfg WHERE id = 1")
    fun observe(): Flow<CfgEntity?>

    @Query("SELECT * FROM cfg WHERE id = 1")
    suspend fun get(): CfgEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(cfg: CfgEntity)
}

@Dao
interface NotifyLogDao {
    @Query("SELECT * FROM notify_log WHERE date >= :from")
    suspend fun since(from: String): List<NotifyLogEntity>

    @Query("SELECT * FROM notify_log ORDER BY notifiedAt DESC, date ASC, code ASC LIMIT 30")
    fun recent(): Flow<List<NotifyLogEntity>>

    @Query("DELETE FROM notify_log")
    suspend fun clear()


    @Query("SELECT * FROM notify_log WHERE date = :date")
    suspend fun byDate(date: String): List<NotifyLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(list: List<NotifyLogEntity>)

    @Query("DELETE FROM notify_log WHERE date < :before")
    suspend fun purgeBefore(before: String)
}

@Dao
interface OpLogDao {
    @Query("SELECT * FROM op_log ORDER BY createdAt DESC LIMIT :limit")
    suspend fun recent(limit: Int): List<OpLogEntity>

    @Insert
    suspend fun insert(log: OpLogEntity)

    /** 定期清理：只留最近 90 天，避免日志无限堆积 */
    @Query("DELETE FROM op_log WHERE date < :before")
    suspend fun purgeBefore(before: String)

    @Query("DELETE FROM op_log WHERE id = (SELECT id FROM op_log WHERE createdAt BETWEEN :at AND :at + 5000 AND (instr(text, :prefix) = 1 OR instr(text, '截图记账 · ') = 1) ORDER BY createdAt LIMIT 1)")
    suspend fun removeLegacyTradeLog(at: Long, prefix: String)

    @Query("DELETE FROM op_log")
    suspend fun clear()
}

@Dao
interface TradeDao {
    @Query("SELECT * FROM trade WHERE code = :code ORDER BY date DESC, executionTime DESC, id DESC")
    suspend fun byCode(code: String): List<TradeEntity>

    @Query("SELECT * FROM trade ORDER BY date DESC, executionTime DESC, id DESC")
    suspend fun all(): List<TradeEntity>

    @Query("SELECT * FROM trade WHERE code=:code AND date=:date AND side=:side AND price=:price AND qty=:qty")
    suspend fun candidates(code: String, date: String, side: String, price: Double, qty: Double): List<TradeEntity>

    @Insert
    suspend fun insertAll(rows: List<TradeEntity>)

    @Insert
    suspend fun insert(t: TradeEntity): Long

    @androidx.room.Update
    suspend fun updateAll(rows: List<TradeEntity>): Int

    @Query("DELETE FROM trade WHERE id = :id AND code = :code")
    suspend fun deleteOne(id: Long, code: String): Int

    @Query("DELETE FROM trade WHERE code = :code")
    suspend fun deleteByCode(code: String)

    @Query("DELETE FROM trade")
    suspend fun clear()
}
