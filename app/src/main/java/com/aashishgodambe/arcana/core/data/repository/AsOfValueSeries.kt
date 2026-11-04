package com.aashishgodambe.arcana.core.data.repository

import com.aashishgodambe.arcana.core.data.database.entity.SnapshotPointRow
import com.aashishgodambe.arcana.core.domain.model.PortfolioPoint
import java.time.Instant

/**
 * As-of value series, computed in one pass over the snapshots. For every **batch instant** (an instant
 * shared by more than one snapshot — a sync, not a single-item "Snapshot today's price"), the total value
 * with each item at its latest snapshot ≤ that instant (Σ valueCents × quantity). As-of so a partial or
 * cancelled sync shows the real value (unsynced items keep their prior value), not a subset-sum.
 *
 * This used to be a correlated SQL query (per batch × per item × per snapshot); with ~20k snapshots it
 * took tens of seconds and held the Portfolio screen at $0 on launch. A sweep in time order is O(n).
 */
internal object AsOfValueSeries {

    /** Aggregate portfolio series, oldest → newest. */
    fun portfolio(rows: List<SnapshotPointRow>): List<PortfolioPoint> {
        val out = mutableListOf<PortfolioPoint>()
        sweep(rows) { at, total, _ -> out += PortfolioPoint(at = at, totalValueCents = total.toInt()) }
        return out
    }

    /** Per-list series (named lists only), each oldest → newest. A list appears from its first valued item. */
    fun perList(rows: List<SnapshotPointRow>): Map<String, List<PortfolioPoint>> {
        val out = mutableMapOf<String, MutableList<PortfolioPoint>>()
        sweep(rows) { at, _, lists ->
            for ((name, total) in lists) {
                out.getOrPut(name) { mutableListOf() } += PortfolioPoint(at = at, totalValueCents = total.toInt())
            }
        }
        return out
    }

    private fun sweep(
        rows: List<SnapshotPointRow>,
        emit: (at: Instant, total: Long, lists: Map<String, Long>) -> Unit,
    ) {
        val sorted = rows.sortedBy { it.snapshotAt }
        val current = HashMap<Long, Long>()          // localId → its latest contribution (value × qty)
        val listTotals = LinkedHashMap<String, Long>()
        var total = 0L
        var i = 0
        while (i < sorted.size) {
            val at = sorted[i].snapshotAt
            var count = 0
            while (i < sorted.size && sorted[i].snapshotAt == at) {
                val row = sorted[i]
                val contribution = row.valueCents.toLong() * row.quantity
                val delta = contribution - (current.put(row.collectibleLocalId, contribution) ?: 0L)
                total += delta
                val list = row.listName
                if (!list.isNullOrEmpty()) listTotals[list] = (listTotals[list] ?: 0L) + delta
                count++
                i++
            }
            if (count > 1) emit(at, total, listTotals)
        }
    }
}
