@file:OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.rifat.trainercount.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rifat.trainercount.geo.DayLog
import com.rifat.trainercount.geo.Spending
import com.rifat.trainercount.logic.AppData
import com.rifat.trainercount.logic.DayOutcome
import com.rifat.trainercount.logic.Period
import com.rifat.trainercount.logic.PeriodCancels
import com.rifat.trainercount.logic.SPEND_CATEGORIES
import com.rifat.trainercount.logic.Spend
import com.rifat.trainercount.logic.SpendKind
import com.rifat.trainercount.logic.TRANSFER_CAT
import com.rifat.trainercount.logic.incomeByClient
import com.rifat.trainercount.logic.isTransfer
import com.rifat.trainercount.logic.paymentsBetween
import com.rifat.trainercount.logic.realSpends
import com.rifat.trainercount.logic.cancelHeavy
import com.rifat.trainercount.logic.cancelSeries
import com.rifat.trainercount.logic.dayOutcomes
import com.rifat.trainercount.logic.fDate
import com.rifat.trainercount.logic.fMoney
import com.rifat.trainercount.logic.fUsd
import com.rifat.trainercount.logic.incomeSeries
import com.rifat.trainercount.logic.nextPeriod
import com.rifat.trainercount.logic.nicheSeason
import com.rifat.trainercount.logic.ownSeason
import com.rifat.trainercount.logic.seasonLine
import com.rifat.trainercount.logic.spendByCategory
import com.rifat.trainercount.logic.spendSeries
import com.rifat.trainercount.logic.stopWaves
import com.rifat.trainercount.logic.stops
import com.rifat.trainercount.logic.trainings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

private val RU = Locale("ru")
private val SEASON = Color(0xFFF2B705)
private val SPEND = Color(0xFFE5484D)
private val CANCEL_BG = Color(0x33E5484D)
private val STOP = Color(0xFF8E4EC6)

private fun monthShort(m: Int) = java.time.Month.of(m).getDisplayName(TextStyle.SHORT_STANDALONE, RU).trimEnd('.')

private fun periodName(d: LocalDate, step: Period): String =
    if (step == Period.MONTH) java.time.Month.of(d.monthValue).getDisplayName(TextStyle.FULL_STANDALONE, RU)
        .replaceFirstChar { it.uppercase() } + " ${d.year}"
    else "Неделя с ${d.dayOfMonth}.${"%02d".format(d.monthValue)}"

private fun pct(v: Double) = "%.0f%%".format(v * 100)

private fun dayName(d: LocalDate) =
    d.dayOfWeek.getDisplayName(TextStyle.SHORT, RU) + " " + d.dayOfMonth + "." + "%02d".format(d.monthValue) + "." + (d.year % 100)

@Composable
fun MoneyScreen(data: AppData, nav: Nav) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var planned by remember { mutableStateOf<Map<Long, Set<String>>>(emptyMap()) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            Spending.load(ctx)
            runCatching { DayLog.record(ctx) }
            planned = DayLog.read(ctx)
            runCatching { Spending.syncIfDue(ctx) }
        }
    }
    val allSpends by Spending.list.collectAsStateWithLifecycle()
    // Выводы и переводы своих денег не траты: в расходы и остаток не входят.
    val spends = remember(allSpends) { realSpends(allSpends) }
    val transfers = remember(allSpends) { allSpends.filter { it.isTransfer } }
    val status by Spending.status.collectAsStateWithLifecycle()
    var busy by remember { mutableStateOf(false) }
    var step by remember { mutableStateOf(Period.MONTH) }
    var tab by remember { mutableIntStateOf(0) }
    var addSpend by remember { mutableStateOf(false) }
    var catFilter by remember { mutableStateOf<String?>(null) }
    var editCat by remember { mutableStateOf<Spend?>(null) }
    val today = LocalDate.now()
    val zone = ZoneId.systemDefault()

    val all = remember(data, step) { incomeSeries(data, step, today) }
    val points = if (step == Period.WEEK) all.takeLast(26) else all
    val dates = points.map { it.from }
    val spend = remember(spends, points, step) { spendSeries(spends, dates, step) }
    val monthly = remember(data) { incomeSeries(data, Period.MONTH, today) }
    val own = remember(monthly) { ownSeason(monthly, today) }
    val ahead = if (step == Period.MONTH) 3 else 8
    val season = remember(points, step, own) { seasonLine(points, step, today, ahead, own) }
    val days = remember(data, planned) {
        val first = monthly.firstOrNull()?.from ?: today
        dayOutcomes(data, first, today.minusDays(1), planned, zone)
    }
    val stopList = remember(data) { stops(data, today, zone) }
    val cancels = remember(days, stopList, dates, step) { cancelSeries(days, stopList, dates, step) }
    val heavy = remember(cancels) { cancelHeavy(cancels) }
    var sel by remember(step, points.size) { mutableIntStateOf(points.lastIndex) }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Деньги") },
            navigationIcon = { IconButton(onClick = nav::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") } },
            actions = {
                if (com.rifat.trainercount.geo.Bybit.on(ctx)) TextButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch { withContext(Dispatchers.IO) { runCatching { Spending.sync(ctx) } }; busy = false }
                }) { Text(if (busy) "Загружаю…" else "Обновить") }
            },
        )
    }) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(step == Period.MONTH, { step = Period.MONTH }, label = { Text("По месяцам") })
                    FilterChip(step == Period.WEEK, { step = Period.WEEK }, label = { Text("По неделям") })
                }
            }
            if (points.isEmpty()) {
                item { Text("Пока нет проведённых занятий: график появится после первых визитов.") }
                return@LazyColumn
            }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        MoneyChart(
                            points.map { it.money.toDouble() }, spend, season.map { it.second }, dates, step, sel,
                            heavy = dates.map { it in heavy }, avalanches = cancels.map { it.avalanches }, stopped = cancels.map { it.stopped },
                        ) { sel = it }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 8.dp)) {
                            Legend(MaterialTheme.colorScheme.primary, "доход")
                            if (spends.isNotEmpty()) Legend(SPEND, "расходы")
                            Legend(SEASON, if (own != null) "сезон (ваш)" else "сезон ниши")
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 2.dp)) {
                            Legend(CANCEL_BG, "много отмен", tall = true)
                            Legend(SPEND, "▲ лавина", dot = true)
                            Legend(STOP, "▼ ушли", dot = true)
                        }
                    }
                }
            }
            val p = points.getOrNull(sel) ?: points.last()
            val pc = cancels.getOrNull(sel)
            val pEnd = nextPeriod(p.from, step)
            fun inP(t: Long) = Instant.ofEpochMilli(t).atZone(zone).toLocalDate().let { it >= p.from && it < pEnd }
            val pSpends = spends.filter { inP(it.time) }
            val pTransfers = transfers.filter { inP(it.time) }
            val out = pSpends.sumOf { it.amount }
            val got = paymentsBetween(data, p.from, pEnd, zone)
            val byClient = incomeByClient(data, p.from, pEnd, zone)
            val pendingN = data.pending.count { inP(it.start) }
            item {
                Text(periodName(p.from, step), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
                TabRow(selectedTabIndex = tab, modifier = Modifier.padding(top = 4.dp)) {
                    listOf("Доход", "Отмены", "Расходы").forEachIndexed { i, t -> Tab(tab == i, { tab = i }, text = { Text(t) }) }
                }
            }
            when (tab) {
                0 -> {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                StatTile("за занятия: " + trainings(p.sessions), fMoney(p.money), Modifier.weight(1f))
                                StatTile("оплаты получены", fMoney(got), Modifier.weight(1f))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                StatTile("расходы", if (spends.isEmpty()) "—" else fUsd(out), Modifier.weight(1f))
                                StatTile("остаток по оплатам", if (spends.isEmpty()) "—" else fUsd(got - out), Modifier.weight(1f))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                StatTile("остаток по занятиям", if (spends.isEmpty()) "—" else fUsd(p.money - out), Modifier.weight(1f))
                                val exp = season.firstOrNull { it.first == p.from }?.second
                                StatTile("ожидалось по сезону", exp?.let { fUsd(it) } ?: "—", Modifier.weight(1f))
                            }
                        }
                        Text(
                            "«За занятия»: проведённые тренировки (визит по геолокации или внесённый вручную) × цена клиента. " +
                                "«Оплаты получены»: пакеты и оплаты, внесённые за этот период (вручную и из Bybit)." +
                                (if (p.burnedMoney > 0) " Из дохода ${fMoney(p.burnedMoney)} за поздние отмены со списанием." else "") +
                                (if (pendingN > 0) " Ещё $pendingN визитов в общих местах ждут ответа, с кем было: пока не посчитаны." else ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    if (byClient.isNotEmpty()) item {
                        SectionTitle("По клиентам")
                        byClient.forEach { ci ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                                Text(ci.client.name + " · " + trainings(ci.sessions), modifier = Modifier.weight(1f))
                                Text(
                                    if (ci.price > 0) fMoney(ci.money) else "цена не указана",
                                    color = if (ci.price > 0) MaterialTheme.colorScheme.onSurface else SPEND,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                        if (byClient.any { it.price == 0 }) Text(
                            "У клиентов с красной строкой нет цены и оплат: их занятия идут как $0. Укажите цену в карточке клиента.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    item {
                        SectionTitle("Сезонность")
                        Text(
                            if (own != null) "По вашей истории за год и больше." else "Пока теоретическая для персональных тренировок в Буэнос-Айресе: " +
                                "лето и отпуска (январь, февраль) и зимние каникулы (июль) ниже, март–май и весна перед летом выше. " +
                                "Ваша сезонность заменит её, когда наберётся 12 полных месяцев. Жёлтая линия продолжается вперёд: это прогноз.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            (1..12).joinToString("  ") { m -> val v = own?.get(m) ?: nicheSeason(m); monthShort(m) + " " + (if (v >= 1) "+" else "−") + pct(kotlin.math.abs(v - 1)) },
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
                1 -> cancelsTab(this, data, days, cancels, heavy, stopList, pc, p.from, pEnd, step)
                else -> {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val prevFrom = if (step == Period.MONTH) p.from.minusMonths(1) else p.from.minusWeeks(1)
                            val prev = spends.filter { Instant.ofEpochMilli(it.time).atZone(zone).toLocalDate().let { d -> d >= prevFrom && d < p.from } }.sumOf { it.amount }
                            val nDays = (if (pEnd > today) today.plusDays(1) else pEnd).toEpochDay() - p.from.toEpochDay()
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                StatTile("потрачено", fUsd(out), Modifier.weight(1f))
                                StatTile("в день", if (nDays > 0) fUsd(out / nDays) else "—", Modifier.weight(1f))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                StatTile("прошлый период", fUsd(prev), Modifier.weight(1f))
                                StatTile("доля от дохода", if (p.money > 0) pct(out / p.money) else "—", Modifier.weight(1f))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = { addSpend = true }) { Text("+ Расход вручную") }
                                if (com.rifat.trainercount.geo.Bybit.on(ctx)) TextButton(enabled = !busy, onClick = {
                                    busy = true
                                    scope.launch { withContext(Dispatchers.IO) { runCatching { Spending.reload(ctx) } }; busy = false }
                                }) { Text(if (busy) "Загружаю…" else "Пересчитать с Bybit") }
                            }
                            Text(
                                when {
                                    !com.rifat.trainercount.geo.Bybit.on(ctx) -> "Bybit не подключён (Настройки): пока только расходы вручную."
                                    status.isBlank() -> "Загружаю траты Bybit за последний год…"
                                    else -> "Bybit: $status. Карта (сколько реально списано в USDT/USDC), наличные и расходы вручную. " +
                                        "Выводы и переводы с Bybit в расходы не входят. Нажмите на операцию, чтобы поменять категорию (запомнится для этого продавца)."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    val cats = spendByCategory(pSpends)
                    val prevFrom = if (step == Period.MONTH) p.from.minusMonths(1) else p.from.minusWeeks(1)
                    val prevCats = spendByCategory(spends.filter { Instant.ofEpochMilli(it.time).atZone(zone).toLocalDate().let { d -> d >= prevFrom && d < p.from } }).toMap()
                    if (cats.isNotEmpty()) {
                        item { Text("По категориям (нажмите, чтобы отфильтровать)", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp)) }
                        items(cats, key = { "cat" + it.first }) { (cat, sum) ->
                            Column(Modifier.fillMaxWidth().clickable { catFilter = if (catFilter == cat) null else cat }.padding(vertical = 4.dp)) {
                                Row {
                                    Text((if (catFilter == cat) "● " else "") + cat, modifier = Modifier.weight(1f), fontWeight = if (catFilter == cat) FontWeight.SemiBold else null)
                                    val was = prevCats[cat] ?: 0.0
                                    val diff = if (was > 0) " " + (if (sum >= was) "↑" else "↓") + pct(kotlin.math.abs(sum / was - 1)) else ""
                                    Text(fUsd(sum) + "  " + pct(if (out > 0) sum / out else 0.0) + diff, fontWeight = FontWeight.Medium)
                                }
                                LinearProgressIndicator(progress = { (sum / cats.first().second).toFloat() }, modifier = Modifier.fillMaxWidth().padding(top = 2.dp))
                            }
                        }
                        val merchants = pSpends.filter { it.amount > 0 }.groupBy { it.merchant }
                            .map { (m, l) -> Triple(m, l.size, l.sumOf { it.amount }) }.sortedByDescending { it.third }.take(5)
                        item {
                            Text("Где больше всего", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                            merchants.forEach { (m, n, sum) ->
                                Row(Modifier.fillMaxWidth()) {
                                    Text("$m ×$n", modifier = Modifier.weight(1f))
                                    Text(fUsd(sum))
                                }
                            }
                        }
                        val ops = pSpends.filter { catFilter == null || it.category == catFilter }.sortedByDescending { it.time }
                        item { Text("Операции" + (catFilter?.let { ": $it" } ?: "") + " (${ops.size})", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp)) }
                        items(ops, key = { it.id }) { s ->
                            ListItem(
                                modifier = Modifier.clickable { editCat = s },
                                headlineContent = { Text(s.merchant) },
                                supportingContent = {
                                    Text(fDate(s.time) + " · " + s.category + when (s.kind) {
                                        SpendKind.MANUAL -> " · вручную"; SpendKind.WITHDRAW -> " · вывод"; SpendKind.CASH -> " · наличные"; else -> ""
                                    })
                                },
                                trailingContent = { Text(fUsd(s.amount), color = if (s.amount < 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) },
                            )
                        }
                    } else item {
                        Text("За этот период трат нет.", style = MaterialTheme.typography.bodySmall)
                    }
                    if (pTransfers.isNotEmpty()) {
                        item {
                            Text("Выводы и переводы, не в расходах: ${fUsd(pTransfers.sumOf { it.amount })}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                            Text(
                                "Обычно это перевод своих денег. Если это была оплата (аренда и т. п.), нажмите и выберите категорию: тогда вывод войдёт в расходы.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        items(pTransfers.sortedByDescending { it.time }, key = { "tr" + it.id }) { s ->
                            ListItem(
                                modifier = Modifier.clickable { editCat = s },
                                headlineContent = { Text(s.merchant) },
                                supportingContent = { Text(fDate(s.time) + " · " + s.currency) },
                                trailingContent = { Text(fUsd(s.amount)) },
                            )
                        }
                    }
                }
            }
        }
    }

    if (addSpend) SpendDialog(LocalDate.now()) { addSpend = false }
    editCat?.let { s ->
        AlertDialog(
            onDismissRequest = { editCat = null },
            title = { Text(s.merchant + " · " + fUsd(s.amount)) },
            text = {
                Column {
                    Text("Категория:", style = MaterialTheme.typography.bodySmall)
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        (if (s.kind == SpendKind.WITHDRAW) listOf(TRANSFER_CAT) + SPEND_CATEGORIES else SPEND_CATEGORIES).forEach { c ->
                            FilterChip(s.category == c, { Spending.recategorize(ctx, s, c); editCat = null }, label = { Text(c) })
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { editCat = null }) { Text("Закрыть") } },
            dismissButton = {
                if (s.kind == SpendKind.MANUAL) TextButton(onClick = { Spending.remove(ctx, s.id); editCat = null }) { Text("Удалить") }
            },
        )
    }
}

private fun cancelsTab(
    scope: androidx.compose.foundation.lazy.LazyListScope, data: AppData, days: List<DayOutcome>, cancels: List<PeriodCancels>,
    heavy: Set<LocalDate>, stopList: List<com.rifat.trainercount.logic.Quit>, pc: PeriodCancels?, from: LocalDate, to: LocalDate, step: Period,
) = with(scope) {
    val name = { id: String -> data.client(id)?.name ?: "?" }
    val total = cancels.filter { it.planned > 0 }
    val base = total.sumOf { it.lost }.toDouble() / total.sumOf { it.planned }.coerceAtLeast(1)
    item {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile("стояло в расписании", "${pc?.planned ?: 0}", Modifier.weight(1f))
                StatTile("не было", "${pc?.lost ?: 0} · " + pct(pc?.rate ?: 0.0), Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile("лавин отмен", "${pc?.avalanches ?: 0}", Modifier.weight(1f))
                StatTile("обычно не бывает", pct(base), Modifier.weight(1f))
            }
            if (pc != null && from in heavy) Text(
                "⚠ " + (if (step == Period.MONTH) "Месяц" else "Неделя") + " отмен: не было ${pct(pc.rate)} занятий при обычных ${pct(base)}.",
                color = SPEND, fontWeight = FontWeight.Medium,
            )
            Text(
                "Отмена: занятие стояло в расписании, а визита по гео в этот день не было. Перенос не считается. " +
                    "«Лавина»: в один день не пришли двое и больше, и это 60% дня и больше. " +
                    "Кто стоял в расписании, приложение запоминает фоном на две недели вперёд; до этого расписание восстановлено по текущим правилам, поэтому старые дни примерные.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    val pDays = days.filter { it.date >= from && it.date < to && it.lost.isNotEmpty() }.sortedByDescending { it.date }
    if (pDays.isNotEmpty()) {
        item { Text("Дни с отменами", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp)) }
        items(pDays, key = { "d" + it.date }) { d ->
            ListItem(
                headlineContent = { Text((if (d.avalanche) "▲ Лавина · " else "") + dayName(d.date), color = if (d.avalanche) SPEND else MaterialTheme.colorScheme.onSurface) },
                supportingContent = { Text("не было ${d.lost.size} из ${d.planned}: " + d.lost.joinToString(", ") { name(it) }) },
            )
        }
    }
    val avAll = days.filter { it.avalanche }.sortedByDescending { it.date }
    item {
        SectionTitle("Все лавины отмен: ${avAll.size}")
        if (avAll.isEmpty()) Text("Пока не было.", style = MaterialTheme.typography.bodySmall)
        avAll.take(15).forEach { d -> Text("${dayName(d.date)}: ${d.lost.size} из ${d.planned} (" + d.lost.joinToString(", ") { name(it) } + ")") }
        if (avAll.isNotEmpty()) {
            val byDow = avAll.groupingBy { it.date.dayOfWeek }.eachCount().maxByOrNull { it.value }
            if (byDow != null && byDow.value >= 2) Text(
                "Чаще всего: " + byDow.key.getDisplayName(TextStyle.FULL, RU) + " (${byDow.value})",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
    item {
        SectionTitle("Периоды отмен")
        val hs = cancels.filter { it.from in heavy }.sortedByDescending { it.from }
        if (hs.isEmpty()) Text("Не было: отмены в пределах обычного (${pct(base)}).", style = MaterialTheme.typography.bodySmall)
        hs.forEach { c -> Text("${periodName(c.from, step)}: не было ${c.lost} из ${c.planned} (${pct(c.rate)})") }
    }
    item {
        SectionTitle("Кто прекратил занятия")
        Text(
            "Ходил 3 раза и больше и не был 21 день и больше. «Волна»: двое и больше ушли в течение 30 дней.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val waves = stopWaves(stopList)
        waves.reversed().forEach { w ->
            Text(
                "▼ Волна ${fDateL(w.first().lastVisit)}–${fDateL(w.last().lastVisit)}: ушли ${w.size} (" + w.joinToString(", ") { it.client.name } + ")",
                color = STOP, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 4.dp),
            )
        }
        if (stopList.isEmpty()) Text("Пока никто.", style = MaterialTheme.typography.bodySmall)
        stopList.take(20).forEach { s -> Text("${s.client.name}: последний раз ${fDateL(s.lastVisit)}, всего ${trainings(s.sessions)}") }
    }
}

private fun fDateL(d: LocalDate) = "${d.dayOfMonth}.${"%02d".format(d.monthValue)}.${d.year % 100}"

@Composable
private fun SpendDialog(date: LocalDate, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var amount by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var cat by remember { mutableStateOf("Другое") }
    var daysAgo by remember { mutableIntStateOf(0) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Расход вручную") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    amount, { amount = it.replace(',', '.') }, label = { Text("Сумма, $") }, singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                OutlinedTextField(note, { note = it }, label = { Text("Что купил (необязательно)") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Сегодня" to 0, "Вчера" to 1).forEach { (t, n) -> FilterChip(daysAgo == n, { daysAgo = n }, label = { Text(t) }) }
                }
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SPEND_CATEGORIES.forEach { c -> FilterChip(cat == c, { cat = c }, label = { Text(c) }) }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = (amount.toDoubleOrNull() ?: 0.0) > 0, onClick = {
                val t = date.minusDays(daysAgo.toLong()).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                Spending.addManual(ctx, amount.toDouble(), cat, note.trim(), t)
                onClose()
            }) { Text("Добавить") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Отмена") } },
    )
}

@Composable
private fun Legend(c: Color, text: String, tall: Boolean = false, dot: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (!dot) Canvas(Modifier.size(14.dp, if (tall) 10.dp else 4.dp)) { drawRect(c) }
        Text(if (dot) text else " $text", style = MaterialTheme.typography.labelSmall, color = if (dot) c else Color.Unspecified)
    }
}

/** Линейный график: доход, расходы, сезонность (длиннее: прогноз), фон периодов отмен, лавины и уходы внизу. */
@Composable
private fun MoneyChart(
    income: List<Double>, spend: List<Double>, season: List<Double>, dates: List<LocalDate>, step: Period,
    sel: Int, heavy: List<Boolean>, avalanches: List<Int>, stopped: List<Int>, onSelect: (Int) -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    val label = MaterialTheme.colorScheme.onSurfaceVariant
    val n = maxOf(income.size, season.size).coerceAtLeast(2)
    val max = (income + spend + season).maxOrNull()?.takeIf { it > 0 } ?: 1.0
    val top = niceMax(max)
    Column {
        Row {
            Column(Modifier.height(200.dp).padding(end = 4.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Text(fUsd(top), style = MaterialTheme.typography.labelSmall, color = label)
                Text(fUsd(top / 2), style = MaterialTheme.typography.labelSmall, color = label)
                Text("$0", style = MaterialTheme.typography.labelSmall, color = label)
            }
            Box(Modifier.weight(1f).height(200.dp)) {
                Canvas(
                    Modifier.fillMaxSize().pointerInput(n, income.size) {
                        detectTapGestures { o ->
                            val i = Math.round(o.x / size.width * (n - 1)).coerceIn(0, income.lastIndex)
                            onSelect(i)
                        }
                    },
                ) {
                    val w = size.width
                    val h = size.height
                    val stepX = if (n <= 1) w else w / (n - 1)
                    fun x(i: Int) = if (n <= 1) 0f else w * i / (n - 1)
                    fun y(v: Double) = (h - (v / top * h)).toFloat()
                    heavy.forEachIndexed { i, b ->
                        if (b) drawRect(CANCEL_BG, Offset((x(i) - stepX / 2).coerceAtLeast(0f), 0f), Size(stepX, h))
                    }
                    for (k in 0..2) drawLine(grid, Offset(0f, h * k / 2), Offset(w, h * k / 2), 1f)
                    if (sel in income.indices) drawLine(grid, Offset(x(sel), 0f), Offset(x(sel), h), 2f)
                    fun line(vs: List<Double>, c: Color, width: Float, dashed: Boolean = false) {
                        if (vs.isEmpty()) return
                        val path = Path()
                        vs.forEachIndexed { i, v -> if (i == 0) path.moveTo(x(i), y(v)) else path.lineTo(x(i), y(v)) }
                        drawPath(path, c, style = Stroke(width, pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(14f, 10f)) else null))
                    }
                    line(season, SEASON, 5f, dashed = true)
                    if (spend.any { it != 0.0 }) line(spend, SPEND, 4f)
                    line(income, primary, 6f)
                    income.forEachIndexed { i, v -> drawCircle(primary, if (i == sel) 9f else 5f, Offset(x(i), y(v))) }
                    // Лавины: красные треугольники у нижнего края (по одному на лавину, до трёх). Уходы: фиолетовые.
                    fun marks(counts: List<Int>, c: Color, up: Boolean, base: Float) {
                        counts.forEachIndexed { i, cnt ->
                            repeat(minOf(cnt, 3)) { k ->
                                val cx = x(i)
                                val cy = base - k * 12f
                                val p = Path()
                                if (up) { p.moveTo(cx, cy - 9f); p.lineTo(cx - 7f, cy + 3f); p.lineTo(cx + 7f, cy + 3f) }
                                else { p.moveTo(cx, cy + 3f); p.lineTo(cx - 7f, cy - 9f); p.lineTo(cx + 7f, cy - 9f) }
                                p.close()
                                drawPath(p, c)
                            }
                        }
                    }
                    marks(avalanches, SPEND, true, h - 6f)
                    marks(stopped, STOP, false, h - 46f)
                }
            }
        }
        val all = dates.toMutableList()
        while (all.size < n) all += nextPeriod(all.last(), step)
        Row(Modifier.fillMaxWidth().padding(start = 40.dp)) {
            listOf(0, (n - 1) / 2, n - 1).distinct().forEachIndexed { k, i ->
                val d = all[i]
                Text(
                    if (step == Period.MONTH) monthShort(d.monthValue) + " " + (d.year % 100) else "${d.dayOfMonth}.${"%02d".format(d.monthValue)}",
                    style = MaterialTheme.typography.labelSmall, color = label,
                    modifier = Modifier.weight(1f),
                    textAlign = when (k) { 0 -> TextAlign.Start; 1 -> TextAlign.Center; else -> TextAlign.End },
                )
            }
        }
    }
}

private fun niceMax(v: Double): Double {
    val p = Math.pow(10.0, Math.floor(Math.log10(v)))
    return listOf(1.0, 2.0, 2.5, 5.0, 10.0).map { it * p }.first { it >= v }
}
