package com.getquick.posnative.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

// ============================================================
// ENTITIES
// ============================================================

/** Catalog item, mirrored from /api/catalog. */
@Entity(tableName = "items")
data class ItemEntity(
    @PrimaryKey val id: Int,
    val name: String,
    val sku: String?,
    val barcode: String?,
    @ColumnInfo(name = "price_cents") val priceCents: Int,
    @ColumnInfo(name = "category_id") val categoryId: Int?,
    @ColumnInfo(name = "image_url") val imageUrl: String?,
    @ColumnInfo(name = "quick_add") val quickAdd: Boolean = false,
    @ColumnInfo(name = "sort_order") val sortOrder: Int = 0,
    val active: Boolean = true,
)

/** Catalog category. */
@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey val id: Int,
    val name: String,
    @ColumnInfo(name = "sort_order") val sortOrder: Int = 0,
    val active: Boolean = true,
)

/** Loyalty activity (earn points), mirrored from /api/catalog. */
@Entity(tableName = "activities")
data class ActivityEntity(
    @PrimaryKey val id: Int,
    val name: String,
    @ColumnInfo(name = "points_value") val pointsValue: Int = 0,
    @ColumnInfo(name = "sort_order") val sortOrder: Int = 0,
    val active: Boolean = true,
)

/** Loyalty reward (redeem points), mirrored from /api/catalog. */
@Entity(tableName = "rewards")
data class RewardEntity(
    @PrimaryKey val id: Int,
    val name: String,
    @ColumnInfo(name = "points_cost") val pointsCost: Int = 0,
    @ColumnInfo(name = "sort_order") val sortOrder: Int = 0,
    val active: Boolean = true,
)

/** Closed sale (queued for sync to backend). */
@Entity(tableName = "sales")
data class SaleEntity(
    @PrimaryKey val id: String,                            // client UUID
    @ColumnInfo(name = "device_id")    val deviceId: String,
    @ColumnInfo(name = "user_id")      val userId: Int,
    val status: String,
    @ColumnInfo(name = "payment_type") val paymentType: String,
    @ColumnInfo(name = "subtotal_cents")    val subtotalCents: Int,
    @ColumnInfo(name = "discount_cents")    val discountCents: Int = 0,
    @ColumnInfo(name = "tax_cents")         val taxCents: Int = 0,
    @ColumnInfo(name = "tip_cents")         val tipCents: Int = 0,
    @ColumnInfo(name = "total_cents")       val totalCents: Int,
    @ColumnInfo(name = "cash_received_cents") val cashReceivedCents: Int? = null,
    @ColumnInfo(name = "cash_change_cents")   val cashChangeCents: Int? = null,
    /** Coins put toward this sale and what they were worth; null when none were used. Kept on the
     *  row so a sale queued offline still reports how it was paid once it reaches the server. */
    @ColumnInfo(name = "points_spent")        val pointsSpent: Int? = null,
    @ColumnInfo(name = "points_value_cents")  val pointsValueCents: Int? = null,
    @ColumnInfo(name = "client_created_at")   val clientCreatedAt: String,
    @ColumnInfo(name = "notes") val notes: String? = null,
    @ColumnInfo(name = "synced") val synced: Boolean = false,
    @ColumnInfo(name = "sync_attempts") val syncAttempts: Int = 0,
    @ColumnInfo(name = "cashier_name") val cashierName: String? = null,
    /** Amount still owed on the tag right after this sale (a tab); null when the sale left no tab. */
    @ColumnInfo(name = "tab_owed_after_cents") val tabOwedAfterCents: Int? = null,
)

/** Sale line item. */
@Entity(tableName = "sale_lines")
data class SaleLineEntity(
    @PrimaryKey val id: String,                              // client UUID
    @ColumnInfo(name = "sale_id")  val saleId: String,
    @ColumnInfo(name = "item_id")  val itemId: Int?,
    @ColumnInfo(name = "name_snapshot")    val nameSnapshot: String,
    val qty: Int,
    @ColumnInfo(name = "unit_price_cents") val unitPriceCents: Int,
    @ColumnInfo(name = "line_total_cents") val lineTotalCents: Int,
)

// ============================================================
// DAOS
// ============================================================

@Dao
interface CatalogDao {

    @Query("SELECT * FROM items WHERE active = 1 ORDER BY sort_order, name")
    fun observeActiveItems(): Flow<List<ItemEntity>>

    @Query("SELECT * FROM items WHERE active = 1 AND category_id = :catId ORDER BY sort_order, name")
    fun observeItemsInCategory(catId: Int): Flow<List<ItemEntity>>

    @Query("SELECT * FROM items WHERE active = 1 AND quick_add = 1 ORDER BY sort_order, name")
    fun observeQuickAdd(): Flow<List<ItemEntity>>

    @Query("SELECT * FROM items WHERE id = :id LIMIT 1")
    suspend fun item(id: Int): ItemEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertItems(rows: List<ItemEntity>)

    @Query("DELETE FROM items WHERE id NOT IN (:keepIds)")
    suspend fun deleteItemsExcept(keepIds: List<Int>)

    @Query("SELECT * FROM categories WHERE active = 1 ORDER BY sort_order, name")
    fun observeCategories(): Flow<List<CategoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCategories(rows: List<CategoryEntity>)

    @Query("DELETE FROM categories WHERE id NOT IN (:keepIds)")
    suspend fun deleteCategoriesExcept(keepIds: List<Int>)

    @Query("SELECT * FROM activities WHERE active = 1 ORDER BY sort_order, name")
    fun observeActivities(): Flow<List<ActivityEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertActivities(rows: List<ActivityEntity>)

    @Query("DELETE FROM activities WHERE id NOT IN (:keepIds)")
    suspend fun deleteActivitiesExcept(keepIds: List<Int>)

    @Query("SELECT * FROM rewards WHERE active = 1 ORDER BY sort_order, name")
    fun observeRewards(): Flow<List<RewardEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRewards(rows: List<RewardEntity>)

    @Query("DELETE FROM rewards WHERE id NOT IN (:keepIds)")
    suspend fun deleteRewardsExcept(keepIds: List<Int>)

    @Query("SELECT COUNT(*) FROM items")
    suspend fun itemCount(): Int
}

@Dao
interface SaleDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSale(sale: SaleEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLines(lines: List<SaleLineEntity>)

    @Query("SELECT * FROM sales WHERE synced = 0 ORDER BY client_created_at LIMIT 50")
    suspend fun unsynced(): List<SaleEntity>

    @Query("SELECT * FROM sale_lines WHERE sale_id = :saleId ORDER BY id")
    suspend fun linesFor(saleId: String): List<SaleLineEntity>

    @Update
    suspend fun updateSale(sale: SaleEntity)

    @Query("SELECT COUNT(*) FROM sales WHERE synced = 0")
    fun observeUnsyncedCount(): Flow<Int>

    @Query("SELECT * FROM sales WHERE id = :id LIMIT 1")
    suspend fun sale(id: String): SaleEntity?

    // ---- History queries ----

    @Query("SELECT * FROM sales ORDER BY client_created_at DESC LIMIT :limit")
    fun observeRecent(limit: Int = 200): Flow<List<SaleEntity>>

    @Query("""
        SELECT * FROM sales
        WHERE client_created_at >= :sinceIso
        ORDER BY client_created_at DESC
    """)
    fun observeSince(sinceIso: String): Flow<List<SaleEntity>>

    @Query("""
        SELECT
          COUNT(*)                                 AS count,
          COALESCE(SUM(total_cents), 0)            AS gross,
          COALESCE(SUM(CASE WHEN payment_type='cash' THEN total_cents ELSE 0 END), 0) AS cash,
          COALESCE(SUM(CASE WHEN payment_type='rfid'  THEN total_cents
                            WHEN payment_type='split' THEN total_cents - COALESCE(points_value_cents, 0)
                            ELSE 0 END), 0) AS tag,
          COALESCE(SUM(COALESCE(points_value_cents, 0)), 0) AS coins
        FROM sales
        WHERE client_created_at >= :sinceIso AND status IN ('paid','partial_refund')
    """)
    fun observeTotalsSince(sinceIso: String): Flow<SalesTotals>
}

data class SalesTotals(
    val count: Int = 0,
    val gross: Int = 0,
    val cash: Int = 0,
    val tag: Int = 0,     // RFID stored-value tag sales — the money leg of a split too
    val coins: Int = 0,   // value of the coins spent, so cash + tag + coins reconcile to gross
)

// ============================================================
// DATABASE
// ============================================================

@Database(
    entities = [
        ItemEntity::class,
        CategoryEntity::class,
        ActivityEntity::class,
        RewardEntity::class,
        SaleEntity::class,
        SaleLineEntity::class,
    ],
    version = 8,   // v8: SaleEntity.pointsSpent / pointsValueCents (what a sale was paid in coins)
                   // v7: retired the local parked-ticket store (tickets/ticket_lines dropped);
                   //     Open Tickets are now the server-side tab (GET /accounts/open_tickets).
                   // v6: SaleEntity.tabOwedAfterCents (tab owed after an RFID sale)
                   // v5: device-neutral tag rename
    exportSchema = false,
)
abstract class AppDb : RoomDatabase() {
    abstract fun catalogDao(): CatalogDao
    abstract fun saleDao(): SaleDao
}

/**
 * v8 adds the two coin columns. A real migration rather than the destructive fallback: the
 * unsynced sale queue lives only on the device, so dropping it would lose sales outright.
 */
val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE sales ADD COLUMN points_spent INTEGER")
        db.execSQL("ALTER TABLE sales ADD COLUMN points_value_cents INTEGER")
    }
}
