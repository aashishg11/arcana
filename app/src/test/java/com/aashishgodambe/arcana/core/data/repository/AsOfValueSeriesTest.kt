package com.aashishgodambe.arcana.core.data.repository

import com.aashishgodambe.arcana.core.data.database.entity.SnapshotPointRow
import com.aashishgodambe.arcana.core.domain.model.PortfolioPoint
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class AsOfValueSeriesTest {

    private val w1 = Instant.parse("2026-10-19T22:00:00Z")
    private val solo = Instant.parse("2026-10-21T12:00:00Z")
    private val w2 = Instant.parse("2026-10-26T22:00:00Z")

    private fun row(id: Long, at: Instant, cents: Int, qty: Int = 1, list: String? = "Marvel") =
        SnapshotPointRow(id, at, cents, qty, list)

    @Test
    fun `partial sync keeps unsynced items at their prior value`() {
        val rows = listOf(
            row(1, w1, 1_000), row(2, w1, 2_000, qty = 2), row(3, w1, 500, list = "Star Wars"),
            // w2 only re-prices items 1 and 3 (cancelled mid-sweep); item 2 stays at 2_000 × 2.
            row(1, w2, 1_500), row(3, w2, 700, list = "Star Wars"),
        )

        assertEquals(
            listOf(PortfolioPoint(w1, 5_500), PortfolioPoint(w2, 6_200)),
            AsOfValueSeries.portfolio(rows),
        )
        assertEquals(
            mapOf(
                "Marvel" to listOf(PortfolioPoint(w1, 5_000), PortfolioPoint(w2, 5_500)),
                "Star Wars" to listOf(PortfolioPoint(w1, 500), PortfolioPoint(w2, 700)),
            ),
            AsOfValueSeries.perList(rows),
        )
    }

    @Test
    fun `single-item snapshot is not a point but counts toward later ones`() {
        val rows = listOf(
            row(1, w1, 1_000), row(2, w1, 2_000),
            row(1, solo, 9_000),                 // "Snapshot today's price" — no point of its own
            row(2, w2, 2_500), row(3, w2, 100),
        )

        assertEquals(
            listOf(PortfolioPoint(w1, 3_000), PortfolioPoint(w2, 11_600)),
            AsOfValueSeries.portfolio(rows),
        )
    }

    @Test
    fun `list-less items count in the portfolio but not per list, and input order does not matter`() {
        val rows = listOf(row(2, w1, 300, list = null), row(1, w1, 200, list = ""), row(3, w1, 100))

        assertEquals(listOf(PortfolioPoint(w1, 600)), AsOfValueSeries.portfolio(rows))
        assertEquals(mapOf("Marvel" to listOf(PortfolioPoint(w1, 100))), AsOfValueSeries.perList(rows))
    }
}
