package com.rifat.trainercount.logic

import java.time.LocalDate
import java.time.ZoneId

/**
 * Отмены и уходы. Занятие считается несостоявшимся, если оно стояло в расписании, а визита по гео
 * (или внесённого вручную) в этот день не было. Перенос на другой день отменой не считается.
 *
 * planned: снимок «кто стоял в расписании на этот день», который приложение копит фоном
 * (номер дня → id клиентов). Для дней без снимка расписание восстанавливается по текущим правилам.
 */
data class DayOutcome(
    val date: LocalDate,
    val planned: Int,
    val held: Int,
    /** Не было: стояли в расписании, но визита нет. */
    val lost: List<String>,
) {
    val avalanche get() = isAvalanche(planned, lost.size)
}

/** «Лавина отмен»: не пришли хотя бы двое и это 60% дня или больше. */
fun isAvalanche(planned: Int, lost: Int) = lost >= 2 && lost * 10 >= planned * 6

private const val RECENT_DAYS = 14L

fun dayOutcomes(
    d: AppData, from: LocalDate, to: LocalDate, planned: Map<Long, Set<String>>, zone: ZoneId = ZoneId.systemDefault(),
): List<DayOutcome> {
    val visitsByDay = d.visits.filter { it.kind != VisitKind.BURNED }.groupBy { dayOf(it.start, zone) }
    val byClient = d.visits.filter { it.kind != VisitKind.BURNED }.groupBy { it.clientId }
    val first = byClient.mapValues { (_, l) -> l.minOf { dayOf(it.start, zone) } }
    val last = byClient.mapValues { (_, l) -> l.maxOf { dayOf(it.start, zone) } }
    val clients = d.clients.associateBy { it.id }
    val out = mutableListOf<DayOutcome>()
    var date = from
    while (date <= to) {
        val day = date.toEpochDay()
        if (date.dayOfWeek.value in d.settings.days || planned[day] != null) {
            val moved = d.changes.filter { it.kind == ChangeKind.MOVE && it.date == day }.map { it.clientId }.toSet()
            val ids = (planned[day] ?: (occurrences(d, date).map { it.clientId } +
                d.changes.filter { it.kind == ChangeKind.CANCEL && it.date == day }.map { it.clientId }).toSet())
                .filter { id ->
                    val f = first[id]
                    // Клиент уже занимался и продолжил после этого дня (или день недавний): иначе это не отмена, а уход.
                    clients[id] != null && id !in moved && f != null && f <= date &&
                        (last.getValue(id) >= date || date >= to.minusDays(RECENT_DAYS))
                }.toSet()
            if (ids.isNotEmpty()) {
                val came = visitsByDay[date].orEmpty().map { it.clientId }.toSet()
                val lost = ids.filter { it !in came }
                out += DayOutcome(date, ids.size, ids.size - lost.size, lost)
            }
        }
        date = date.plusDays(1)
    }
    return out
}

data class PeriodCancels(val from: LocalDate, val planned: Int, val lost: Int, val avalanches: Int, val stopped: Int) {
    val rate get() = if (planned == 0) 0.0 else lost.toDouble() / planned
}

/** Ушедший клиент: ходил (3+ занятия) и не был 21 день и больше. Дата ухода: последний визит. */
data class Stop(val client: Client, val lastVisit: LocalDate, val sessions: Int)

fun stops(d: AppData, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): List<Stop> =
    d.visits.filter { it.kind != VisitKind.BURNED }.groupBy { it.clientId }.mapNotNull { (id, l) ->
        val c = d.client(id) ?: return@mapNotNull null
        val lastDay = l.maxOf { dayOf(it.start, zone) }
        val n = l.sumOf { it.count }
        if (n >= 3 && lastDay <= today.minusDays(21)) Stop(c, lastDay, n) else null
    }.sortedByDescending { it.lastVisit }

fun cancelSeries(days: List<DayOutcome>, stops: List<Stop>, periods: List<LocalDate>, step: Period): List<PeriodCancels> {
    val byP = days.groupBy { periodStart(it.date, step) }
    val st = stops.groupingBy { periodStart(it.lastVisit, step) }.eachCount()
    return periods.map { p ->
        val l = byP[p].orEmpty()
        PeriodCancels(p, l.sumOf { it.planned }, l.sumOf { it.lost.size }, l.count { it.avalanche }, st[p] ?: 0)
    }
}

/** Период отмен: доля отмен в полтора раза выше обычной и не меньше 25%, при 8+ занятиях в расписании. */
fun cancelHeavy(series: List<PeriodCancels>): Set<LocalDate> {
    val all = series.filter { it.planned > 0 }
    val base = all.sumOf { it.lost }.toDouble() / all.sumOf { it.planned }.coerceAtLeast(1)
    return all.filter { it.planned >= 8 && it.rate >= maxOf(0.25, base * 1.5) }.map { it.from }.toSet()
}

/** Волна уходов: двое и больше прекратили за 30 дней. Возвращает группы уходов. */
fun stopWaves(stops: List<Stop>): List<List<Stop>> {
    val s = stops.sortedBy { it.lastVisit }
    val out = mutableListOf<List<Stop>>()
    var i = 0
    while (i < s.size) {
        var j = i
        while (j + 1 < s.size && s[j + 1].lastVisit <= s[i].lastVisit.plusDays(30)) j++
        if (j > i) { out += s.subList(i, j + 1).toList(); i = j + 1 } else i++
    }
    return out
}
