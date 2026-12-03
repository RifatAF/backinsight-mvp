@file:OptIn(ExperimentalMaterial3Api::class)

package com.rifat.trainercount.ui

import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rifat.trainercount.geo.Spending
import com.rifat.trainercount.logic.AppData
import com.rifat.trainercount.logic.Period
import com.rifat.trainercount.logic.fDate
import com.rifat.trainercount.logic.fMoney
import com.rifat.trainercount.logic.fUsd
import com.rifat.trainercount.logic.incomeSeries
import com.rifat.trainercount.logic.nextPeriod
import com.rifat.trainercount.logic.nicheSeason
import com.rifat.trainercount.logic.ownSeason
import com.rifat.trainercount.logic.periodStart
import com.rifat.trainercount.logic.seasonLine
import com.rifat.trainercount.logic.spendByCategory
import com.rifat.trainercount.logic.spendSeries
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

private fun monthShort(m: Int) = java.time.Month.of(m).getDisplayName(TextStyle.SHORT_STANDALONE, RU).trimEnd('.')

private fun periodName(d: LocalDate, step: Period): String =
    if (step == Period.MONTH) java.time.Month.of(d.monthValue).getDisplayName(TextStyle.FULL_STANDALONE, RU)
        .replaceFirstChar { it.uppercase() } + " ${d.year}"
    else "Неделя с ${d.dayOfMonth}.${"%02d".format(d.monthValue)}"

@Composable
fun MoneyScreen(data: AppData, nav: Nav) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { Spending.load(ctx); runCatching { Spending.syncIfDue(ctx) } } }
    val spends by Spending.list.collectAsStateWithLifecycle()
    val status by Spending.status.collectAsStateWithLifecycle()
    var busy by remember { mutableStateOf(false) }
    var step by remember { mutableStateOf(Period.MONTH) }
    val today = LocalDate.now()
    val zone = ZoneId.systemDefault()

    val all = remember(data, step) { incomeSeries(data, step, today) }
    val points = if (step == Period.WEEK) all.takeLast(26) else all
    val spend = remember(spends, points, step) { spendSeries(spends, points.map { it.from }, step) }
    val monthly = remember(data) { incomeSeries(data, Period.MONTH, today) }
    val own = remember(monthly) { ownSeason(monthly, today) }
    val ahead = if (step == Period.MONTH) 3 else 8
    val season = remember(points, step, own) { seasonLine(points, step, today, ahead, own) }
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
                        MoneyChart(points.map { it.money.toDouble() }, spend, season.map { it.second }, points.map { it.from }, step, sel) { sel = it }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 8.dp)) {
                            Legend(MaterialTheme.colorScheme.primary, "доход")
                            if (spends.isNotEmpty()) Legend(SPEND, "расходы")
                            Legend(SEASON, if (own != null) "сезонность (ваша)" else "сезонность ниши")
                        }
                        Text(
                            "Нажмите на график, чтобы выбрать " + (if (step == Period.MONTH) "месяц" else "неделю") +
                                ". Жёлтая линия продолжается вперёд: это ожидаемый доход по сезону.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
            val p = points.getOrNull(sel) ?: points.last()
            val pEnd = nextPeriod(p.from, step)
            val pSpends = spends.filter {
                val dd = Instant.ofEpochMilli(it.time).atZone(zone).toLocalDate()
                dd >= p.from && dd < pEnd
            }
            val out = pSpends.sumOf { it.amount }
            item {
                Text(periodName(p.from, step), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatTile("доход: " + trainings(p.sessions), fMoney(p.money), Modifier.weight(1f))
                        StatTile("расходы Bybit", if (spends.isEmpty()) "—" else fUsd(out), Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatTile("остаток", if (spends.isEmpty()) "—" else fUsd(p.money - out), Modifier.weight(1f))
                        val exp = season.firstOrNull { it.first == p.from }?.second
                        StatTile("ожидалось по сезону", exp?.let { fUsd(it) } ?: "—", Modifier.weight(1f))
                    }
                }
                Text(
                    "Считаются только проведённые тренировки: визит по геолокации или внесённый вручную. " +
                        "Если занятие стояло в расписании, а вас там не было, оно не считается." +
                        if (p.burnedMoney > 0) " Из дохода ${fMoney(p.burnedMoney)} за поздние отмены со списанием." else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            item {
                SectionTitle("Сезонность")
                val idx = (1..12).map { m -> m to (own?.get(m) ?: nicheSeason(m)) }
                Text(
                    (if (own != null) "По вашей истории за год и больше." else "Пока теоретическая для персональных тренировок в Буэнос-Айресе: " +
                        "лето и отпуска (январь, февраль) и зимние каникулы (июль) ниже, март–май и весна перед летом выше. " +
                        "Ваша сезонность заменит её, когда наберётся 12 полных месяцев.") ,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    idx.joinToString("  ") { (m, v) -> monthShort(m) + " " + (if (v >= 1) "+" else "−") + "%.0f%%".format(kotlin.math.abs(v - 1) * 100) },
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            item {
                SectionTitle("Расходы с Bybit")
                Text(
                    when {
                        !com.rifat.trainercount.geo.Bybit.on(ctx) -> "Подключите Bybit в настройках (ключ «Только чтение»): покупки по карте и выводы появятся здесь."
                        status.isBlank() -> "Загружаю траты за последний год…"
                        else -> "Последняя загрузка: $status. Покупки по карте, снятие наличных и выводы в USD, USDT, USDC. " +
                            "Если карта не грузится, в ключе Bybit должно быть разрешение на чтение карты."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val cats = spendByCategory(pSpends)
            if (cats.isNotEmpty()) {
                item { Text("По категориям", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp)) }
                items(cats, key = { "cat" + it.first }) { (cat, sum) ->
                    Row(Modifier.fillMaxWidth()) {
                        Text(cat, modifier = Modifier.weight(1f))
                        Text(fUsd(sum) + "  " + "%.0f%%".format(if (out > 0) sum / out * 100 else 0.0), fontWeight = FontWeight.Medium)
                    }
                }
                item { Text("Операции", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp)) }
                items(pSpends.sortedByDescending { it.time }, key = { it.id }) { s ->
                    ListItem(
                        headlineContent = { Text(s.merchant) },
                        supportingContent = { Text(fDate(s.time) + " · " + s.category) },
                        trailingContent = { Text(fUsd(s.amount), color = if (s.amount < 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) },
                    )
                }
            } else if (spends.isNotEmpty()) item {
                Text("За этот период трат нет.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun Legend(c: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(14.dp, 4.dp)) { drawRect(c) }
        Text(" $text", style = MaterialTheme.typography.labelSmall)
    }
}

/** Линейный график: доход, расходы и сезонность (последняя может быть длиннее: прогноз). */
@Composable
private fun MoneyChart(
    income: List<Double>, spend: List<Double>, season: List<Double>, dates: List<LocalDate>, step: Period,
    sel: Int, onSelect: (Int) -> Unit,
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
                    fun x(i: Int) = if (n <= 1) 0f else w * i / (n - 1)
                    fun y(v: Double) = (h - (v / top * h)).toFloat()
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
                }
            }
        }
        // Подписи: начало, середина, конец (с прогнозом).
        val all = dates.toMutableList()
        while (all.size < n) all += nextPeriod(all.last(), step)
        Row(Modifier.fillMaxWidth().padding(start = 40.dp)) {
            listOf(0, (n - 1) / 2, n - 1).distinct().forEachIndexed { k, i ->
                val d = all[i]
                Text(
                    if (step == Period.MONTH) monthShort(d.monthValue) + " " + (d.year % 100) else "${d.dayOfMonth}.${"%02d".format(d.monthValue)}",
                    style = MaterialTheme.typography.labelSmall, color = label,
                    modifier = Modifier.weight(1f),
                    textAlign = when (k) { 0 -> androidx.compose.ui.text.style.TextAlign.Start; 1 -> androidx.compose.ui.text.style.TextAlign.Center; else -> androidx.compose.ui.text.style.TextAlign.End },
                )
            }
        }
    }
}

private fun niceMax(v: Double): Double {
    val p = Math.pow(10.0, Math.floor(Math.log10(v)))
    return listOf(1.0, 2.0, 2.5, 5.0, 10.0).map { it * p }.first { it >= v }
}

