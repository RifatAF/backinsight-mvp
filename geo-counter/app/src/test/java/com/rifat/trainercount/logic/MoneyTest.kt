package com.rifat.trainercount.logic

import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MoneyTest {
    private val zone = ZoneId.systemDefault()
    private fun at(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d).atTime(10, 0).atZone(zone).toInstant().toEpochMilli()

    @Test fun onlyHeldSessionsCount() {
        // В расписании занятие стоит, но визитов нет: денег нет. Визиты по гео и вручную считаются.
        var d = AppData(clients = listOf(Client("a", "Анна", price = 30)))
        d = addRule(d, "a", 1, 10 * 60, null)
        d = d.copy(visits = listOf(
            Visit("v1", "a", at(2026, 10, 5), at(2026, 10, 5), 1, VisitKind.AUTO),
            Visit("v2", "a", at(2026, 10, 12), at(2026, 10, 12), 1, VisitKind.MANUAL),
            Visit("v3", "a", at(2026, 11, 2), at(2026, 11, 2), 1, VisitKind.BURNED),
        ))
        val s = incomeSeries(d, Period.MONTH, LocalDate.of(2026, 12, 3), zone)
        assertEquals(listOf(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 1)), s.map { it.from })
        assertEquals(listOf(60, 30, 0), s.map { it.money })
        assertEquals(listOf(2, 0, 0), s.map { it.sessions })
        assertEquals(30, s[1].burnedMoney)
    }

    @Test fun priceFromPackAtThatTime() {
        val c = Client("a", "Анна")
        val d = AppData(clients = listOf(c), packs = listOf(
            Pack("p1", "a", at(2026, 1, 1), 10, 200),
            Pack("p2", "a", at(2026, 6, 1), 10, 300),
        ))
        assertEquals(20, priceAt(d, c, at(2026, 3, 1)))
        assertEquals(30, priceAt(d, c, at(2026, 7, 1)))
        assertEquals(20, priceAt(d, c, at(2025, 12, 1)))
    }

    @Test fun seasonality() {
        assertEquals(1.0, (1..12).map { nicheSeason(it) }.average(), 1e-9)
        assertTrue(nicheSeason(1) < 1.0 && nicheSeason(10) > 1.0)
        val pts = (0 until 5).map { IncomePoint(LocalDate.of(2026, 7 + it, 1), 10, 1000, 0) }
        assertNull(ownSeason(pts, LocalDate.of(2026, 12, 3)))
        val line = seasonLine(pts, Period.MONTH, LocalDate.of(2026, 12, 3), 3, null)
        assertEquals(8, line.size)
        assertEquals(LocalDate.of(2027, 2, 1), line.last().first)
        assertTrue(line.first { it.first.monthValue == 1 }.second < line.first { it.first.monthValue == 10 }.second)
    }

    @Test fun spendingByCategoryAndPeriod() {
        val sp = listOf(
            Spend("1", at(2026, 11, 3), 12.0, "USD", "Coto", SpendKind.CARD, categoryOf("5411", "")),
            Spend("2", at(2026, 11, 4), 8.0, "USD", "Cafe", SpendKind.CARD, categoryOf("5814", "")),
            Spend("3", at(2026, 11, 5), -2.0, "USD", "Coto", SpendKind.CARD, categoryOf("5411", "")),
        )
        assertEquals(listOf("Продукты" to 10.0, "Кафе и рестораны" to 8.0), spendByCategory(sp))
        assertEquals(listOf(18.0, 0.0), spendSeries(sp, listOf(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 1)), Period.MONTH, zone))
    }

    @Test fun cardAmountUsesPaidCryptoWithoutPesoFee() {
        // Карта в песо: итог в ARS, списано 21.3 USDT, комиссия 950 в песо уже внутри списанного.
        val row = mapOf(
            "basicAmount" to "25000", "basicCurrency" to "ARS",
            "paidAmount" to "21.30", "paidCurrency" to "USDT",
            "foreignTransactionFee" to "950", "totalFees" to "950",
        )
        assertEquals(21.30 to "USDT", cardAmount { row[it].orEmpty() })
        // Карта в долларах: берём списанную крипту, а если её нет, итог в долларах.
        assertEquals(101.5 to "USD", cardAmount { mapOf("basicAmount" to "101.50", "basicCurrency" to "USD", "paidAmount" to "0", "paidCurrency" to "USDT")[it].orEmpty() })
        assertNull(cardAmount { mapOf("basicAmount" to "25000", "basicCurrency" to "ARS")[it].orEmpty() })
    }

    @Test fun transfersAreNotSpending() {
        val sp = listOf(
            Spend("1", at(2026, 12, 3), 20.0, "USDT", "Coto", SpendKind.CARD, "Продукты"),
            Spend("2", at(2026, 12, 4), 1500.0, "USDT", "Вывод на 12345678", SpendKind.WITHDRAW, TRANSFER_CAT),
            Spend("3", at(2026, 12, 5), 400.0, "USDT", "Вывод на 87654321", SpendKind.WITHDRAW, "Жильё"),
        )
        assertEquals(listOf("1", "3"), realSpends(sp).map { it.id })
        assertEquals(listOf(420.0), spendSeries(realSpends(sp), listOf(LocalDate.of(2026, 12, 1)), Period.MONTH, zone))
    }

    @Test fun paymentsAndIncomeByClient() {
        val a = Client("a", "Анна", price = 30)
        val b = Client("b", "Борис")
        val d = AppData(
            clients = listOf(a, b),
            packs = listOf(Pack("p1", "a", at(2026, 12, 2), 10, 300), Pack("p2", "a", at(2026, 11, 20), 5, 150)),
            visits = listOf(
                Visit("v1", "a", at(2026, 12, 3), at(2026, 12, 3), 1),
                Visit("v2", "a", at(2026, 12, 5), at(2026, 12, 5), 1, VisitKind.MANUAL),
                Visit("v3", "b", at(2026, 12, 6), at(2026, 12, 6), 2),
                Visit("v4", "a", at(2026, 11, 28), at(2026, 11, 28), 1),
            ),
        )
        val dec = LocalDate.of(2026, 12, 1)
        assertEquals(300, paymentsBetween(d, dec, dec.plusMonths(1), zone))
        val rows = incomeByClient(d, dec, dec.plusMonths(1), zone)
        assertEquals(listOf("a" to 60, "b" to 0), rows.map { it.client.id to it.money })
        assertEquals(0, rows.last().price)
        // Сумма по клиентам совпадает с доходом месяца.
        assertEquals(incomeSeries(d, Period.MONTH, LocalDate.of(2026, 12, 17), zone).last().money, rows.sumOf { it.money })
    }
}
