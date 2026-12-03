package com.rifat.trainercount.logic

import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CancelsTest {
    private val zone = ZoneId.systemDefault()
    private fun at(date: LocalDate) = date.atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
    private fun v(id: String, c: String, date: LocalDate) = Visit(id, c, at(date), at(date) + 3600_000, 1)

    @Test fun avalancheDayFromGeo() {
        val mon = LocalDate.of(2026, 11, 2)
        val d = AppData(
            clients = listOf(Client("a", "Анна"), Client("b", "Борис"), Client("c", "Вера")),
            visits = listOf(
                v("1", "a", mon.minusWeeks(1)), v("2", "b", mon.minusWeeks(1)), v("3", "c", mon.minusWeeks(1)),
                // В понедельник пришла только Вера. Через неделю все снова ходят.
                v("4", "c", mon),
                v("5", "a", mon.plusWeeks(1)), v("6", "b", mon.plusWeeks(1)), v("7", "c", mon.plusWeeks(1)),
            ),
        )
        val planned = mapOf(mon.toEpochDay() to setOf("a", "b", "c"))
        val days = dayOutcomes(d, mon, mon, planned, zone)
        assertEquals(1, days.size)
        assertEquals(listOf("a", "b"), days[0].lost.sorted())
        assertTrue(days[0].avalanche)
        assertTrue(!isAvalanche(4, 1) && !isAvalanche(5, 2) && isAvalanche(3, 2))
    }

    @Test fun quittingIsNotCancelling() {
        val mon = LocalDate.of(2026, 9, 7)
        val d = AppData(
            clients = listOf(Client("a", "Анна")),
            visits = (0 until 4).map { v("$it", "a", mon.minusWeeks(it + 1L)) },
        )
        // После последнего визита Анна больше не приходила: это уход, а не отмена.
        val days = dayOutcomes(d, mon, mon.plusDays(60), mapOf(mon.toEpochDay() to setOf("a")), zone)
        assertTrue(days.isEmpty())
        val st = stops(d, LocalDate.of(2026, 12, 3), zone)
        assertEquals(listOf("a"), st.map { it.client.id })
        assertEquals(mon.minusWeeks(1), st[0].lastVisit)
    }

    @Test fun heavyMonthsAndWaves() {
        val s = listOf(
            PeriodCancels(LocalDate.of(2026, 8, 1), 40, 4, 0, 0),
            PeriodCancels(LocalDate.of(2026, 9, 1), 40, 16, 2, 0),
            PeriodCancels(LocalDate.of(2026, 10, 1), 40, 4, 0, 0),
        )
        assertEquals(setOf(LocalDate.of(2026, 9, 1)), cancelHeavy(s))
        val c = Client("a", "А")
        val w = stopWaves(listOf(
            Quit(c, LocalDate.of(2026, 3, 1), 5), Quit(c, LocalDate.of(2026, 3, 20), 5), Quit(c, LocalDate.of(2026, 7, 1), 5),
        ))
        assertEquals(1, w.size)
        assertEquals(2, w[0].size)
    }
}
