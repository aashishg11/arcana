package com.aashishgodambe.arcana.core.data.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.aashishgodambe.arcana.core.data.database.entity.SnapshotPointRow
import com.aashishgodambe.arcana.core.data.database.entity.ValueSnapshotEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ValueSnapshotDao {

    @Insert
    suspend fun insert(snapshot: ValueSnapshotEntity): Long

    @Insert
    suspend fun insertAll(snapshots: List<ValueSnapshotEntity>)

    @Query("SELECT * FROM value_snapshots WHERE collectibleLocalId = :collectibleId ORDER BY snapshotAt")
    suspend fun getForCollectible(collectibleId: Long): List<ValueSnapshotEntity>

    /** Reactive per-item history so charts + the "Snapshot today's price" action update live. */
    @Query("SELECT * FROM value_snapshots WHERE collectibleLocalId = :collectibleId ORDER BY snapshotAt")
    fun observeForCollectible(collectibleId: Long): Flow<List<ValueSnapshotEntity>>

    /** Newest snapshot for an item — the debounce reference for "Snapshot today's price". */
    @Query("SELECT * FROM value_snapshots WHERE collectibleLocalId = :collectibleId ORDER BY snapshotAt DESC LIMIT 1")
    suspend fun latestForCollectible(collectibleId: Long): ValueSnapshotEntity?

    @Query("DELETE FROM value_snapshots WHERE collectibleLocalId = :collectibleId")
    suspend fun deleteForCollectible(collectibleId: Long)

    @Query("SELECT COUNT(*) FROM value_snapshots")
    suspend fun totalCount(): Int

    /**
     * Every snapshot with its item's current quantity and list — the flat input for the as-of portfolio and
     * per-list value series (computed in Kotlin by `AsOfValueSeries`; the equivalent correlated SQL took
     * tens of seconds at ~20k snapshots). Observes both tables, so a sync or a quantity edit re-emits.
     */
    @Query(
        """
        SELECT vs.collectibleLocalId AS collectibleLocalId, vs.snapshotAt AS snapshotAt,
          vs.valueCents AS valueCents, c.quantity AS quantity, c.listName AS listName
        FROM value_snapshots vs
        JOIN collectibles c ON c.localId = vs.collectibleLocalId
        ORDER BY vs.snapshotAt
        """,
    )
    fun observeSnapshotPoints(): Flow<List<SnapshotPointRow>>
}
