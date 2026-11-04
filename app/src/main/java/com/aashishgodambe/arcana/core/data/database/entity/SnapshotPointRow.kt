package com.aashishgodambe.arcana.core.data.database.entity

import java.time.Instant

/**
 * One snapshot joined to its item's current quantity and list — the flat input the as-of portfolio and
 * per-list value series are computed from in Kotlin (see `AsOfValueSeries`).
 */
data class SnapshotPointRow(
    val collectibleLocalId: Long,
    val snapshotAt: Instant,
    val valueCents: Int,
    val quantity: Int,
    val listName: String?,
)
