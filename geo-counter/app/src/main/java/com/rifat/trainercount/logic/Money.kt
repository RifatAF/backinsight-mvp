package com.rifat.trainercount.logic

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Деньги: доход только за проведённые занятия (визит по гео или внесённый вручную),
 * плюс списанные поздние отмены. Занятие из расписания без визита денег не приносит.
 */

/** Расход с карты Bybit или вывод. amount в $ (USD, USDT, USDC); refund отрицательный. */
data class Spend(
    val id: String,
    val time: Long,
    val amount: Double,
    val currency: String,
    val merchant: String,
    val kind: SpendKind,
    val category: String,
)

enum class SpendKind { CARD, CASH, WITHDRAW, MANUAL }

val SPEND_CATEGORIES = listOf("Продукты", "Кафе и рестораны", "Транспорт", "Бензин", "Жильё", "Здоровье", "Связь и подписки", "Одежда и магазины", "Техника", "Спорт", "Наличные", "Путешествия", "Семья", "Работа", "Другое")

/** Цена занятия на момент визита: цена в карточке, иначе по пакету, действовавшему тогда. */
fun priceAt(d: AppData, c: Client, t: Long): Int {
    if (c.price > 0) return c.price
    val packs = d.packs.filter { it.clientId == c.id && it.sessions > 0 }.sortedBy { it.paidAt }
    val p = packs.lastOrNull { it.paidAt <= t } ?: packs.firstOrNull() ?: return 0
    return p.amount / p.sessions
}

/** Одна точка дохода: занятия и деньги за период. */
data class IncomePoint(val from: LocalDate, val sessions: Int, val money: Int, val burnedMoney: Int)

enum class Period { WEEK, MONTH }

fun periodStart(date: LocalDate, step: Period): LocalDate =
    if (step == Period.MONTH) date.withDayOfMonth(1) else date.minusDays(date.dayOfWeek.value - 1L)

fun nextPeriod(date: LocalDate, step: Period): LocalDate =
    if (step == Period.MONTH) date.plusMonths(1) else date.plusWeeks(1)

/** Доход по периодам от первого визита до сегодняшнего периода включительно, без пропусков. */
fun incomeSeries(d: AppData, step: Period, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): List<IncomePoint> {
    val byId = d.clients.associateBy { it.id }
    val visits = d.visits.filter { byId[it.clientId] != null }
    if (visits.isEmpty()) return emptyList()
    val acc = mutableMapOf<LocalDate, IntArray>() // занятия, деньги, за отмены
    for (v in visits) {
        val c = byId.getValue(v.clientId)
        val k = periodStart(Instant.ofEpochMilli(v.start).atZone(zone).toLocalDate(), step)
        val a = acc.getOrPut(k) { IntArray(3) }
        val money = v.count * priceAt(d, c, v.start)
        a[1] += money
        if (v.kind == VisitKind.BURNED) a[2] += money else a[0] += v.count
    }
    val out = mutableListOf<IncomePoint>()
    var k = acc.keys.min()
    val last = periodStart(today, step)
    while (k <= last) {
        val a = acc[k] ?: IntArray(3)
        out += IncomePoint(k, a[0], a[1], a[2])
        k = nextPeriod(k, step)
    }
    return out
}

/** Расходы по тем же периодам (вычитая возвраты). */
fun spendSeries(spends: List<Spend>, periods: List<LocalDate>, step: Period, zone: ZoneId = ZoneId.systemDefault()): List<Double> {
    val acc = spends.groupBy { periodStart(Instant.ofEpochMilli(it.time).atZone(zone).toLocalDate(), step) }
        .mapValues { (_, l) -> l.sumOf { it.amount } }
    return periods.map { acc[it] ?: 0.0 }
}

/**
 * Теоретическая сезонность персональных тренировок в Буэнос-Айресе (1.0 = средний месяц).
 * Январь и февраль: лето и отпуска, многие уезжают. Март–май: возвращаются к режиму.
 * Июль: зимние каникулы. Сентябрь–ноябрь: весна и подготовка к лету. Декабрь: праздники.
 * Это оценка ниши, а не данные: своя сезонность считается по истории, когда наберётся год.
 */
private val NICHE = doubleArrayOf(0.70, 0.75, 1.10, 1.10, 1.05, 0.95, 0.85, 1.00, 1.10, 1.15, 1.15, 0.90)

fun nicheSeason(month: Int): Double = NICHE[month - 1] / NICHE.average()

/** Своя сезонность по истории: средний доход месяца года к среднему месяцу. null: меньше 12 полных месяцев. */
fun ownSeason(monthly: List<IncomePoint>, today: LocalDate): Map<Int, Double>? {
    val full = monthly.filter { YearMonth.from(it.from) < YearMonth.from(today) }
    if (full.size < 12) return null
    val avg = full.map { it.money }.average()
    if (avg <= 0) return null
    return full.groupBy { it.from.monthValue }.mapValues { (_, l) -> l.map { it.money }.average() / avg }
}

/**
 * Жёлтая линия: ожидаемый доход периода по сезонности (своей, если есть, иначе ниши),
 * масштабированный под средний уровень. Продлевается на ahead периодов вперёд как прогноз.
 */
fun seasonLine(points: List<IncomePoint>, step: Period, today: LocalDate, ahead: Int, own: Map<Int, Double>?): List<Pair<LocalDate, Double>> {
    if (points.isEmpty()) return emptyList()
    fun idx(date: LocalDate): Double {
        val mid = if (step == Period.WEEK) date.plusDays(3) else date
        return own?.get(mid.monthValue) ?: nicheSeason(mid.monthValue)
    }
    // Текущий период ещё идёт: в уровень не берём. Берём последние полгода (или 26 недель), чтобы учесть рост.
    val done = points.filter { it.from < periodStart(today, step) }.takeLast(if (step == Period.MONTH) 6 else 26)
        .filter { it.money > 0 }
    if (done.isEmpty()) return emptyList()
    val level = done.map { it.money / idx(it.from) }.average()
    val dates = points.map { it.from }.toMutableList()
    repeat(ahead) { dates += nextPeriod(dates.last(), step) }
    return dates.map { it to level * idx(it) }
}

/** Категория покупки по коду MCC. */
fun categoryOf(mcc: String, desc: String): String {
    val m = mcc.toIntOrNull() ?: return desc.ifBlank { "Другое" }
    return when (m) {
        5411, 5412, 5422, 5441, 5451, 5462, 5499 -> "Продукты"
        5812, 5813, 5814 -> "Кафе и рестораны"
        4111, 4112, 4121, 4131, 4789 -> "Транспорт"
        5541, 5542, 5983 -> "Бензин"
        5912, 8011, 8021, 8043, 8062, 8099 -> "Здоровье"
        4812, 4814, 4899 -> "Связь и подписки"
        5651, 5655, 5661, 5691, 5699, 5311, 5399, 5310 -> "Одежда и магазины"
        5732, 5734, 5045, 5946 -> "Техника"
        5940, 5941, 7941, 7997 -> "Спорт"
        6010, 6011 -> "Наличные"
        5815, 5816, 5817, 5818 -> "Цифровые покупки"
        4511, 3000 -> "Путешествия"
        7011 -> "Отели"
        else -> if (m in 3000..3299) "Путешествия" else desc.ifBlank { "Другое" }
    }
}

/** Траты по категориям за период: от большей к меньшей. */
fun spendByCategory(spends: List<Spend>): List<Pair<String, Double>> =
    spends.groupBy { it.category }.mapValues { (_, l) -> l.sumOf { it.amount } }
        .filter { it.value > 0.005 }.toList().sortedByDescending { it.second }

fun fUsd(v: Double): String = (if (v < 0) "−$" else "$") + "%,.0f".format(java.util.Locale.US, kotlin.math.abs(v))

fun daysBetween(a: LocalDate, b: LocalDate) = ChronoUnit.DAYS.between(a, b)
