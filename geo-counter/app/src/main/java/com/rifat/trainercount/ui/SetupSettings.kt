@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.rifat.trainercount.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.rifat.trainercount.data.Store
import com.rifat.trainercount.geo.GeoSync
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import com.rifat.trainercount.geo.Planner
import com.rifat.trainercount.logic.fDow
import com.rifat.trainercount.logic.fTime
import com.rifat.trainercount.logic.nextAlarm
import com.rifat.trainercount.logic.readyInDays
import androidx.compose.material3.Switch
import com.rifat.trainercount.geo.Perms
import com.rifat.trainercount.geo.Wifi
import com.rifat.trainercount.logic.AppData
import kotlinx.coroutines.launch

/** Проверка разрешений, без которых фоновый учёт не работает. */
@Composable
fun PermissionChecklist() {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val refresh: (Any?) -> Unit = { tick++ }
    val loc = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions(), refresh)
    val bg = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), refresh)
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), refresh)

    key(tick) {
    val hasLoc = Perms.location(ctx)
    Column {
        CheckRow(hasLoc, "Геолокация", "Нужна, чтобы узнавать адреса клиентов", "Разрешить") {
            loc.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
        CheckRow(
            Perms.background(ctx), "Геолокация «Всегда»",
            "В открывшемся окне выберите «Разрешить в любом режиме»", "Открыть",
        ) {
            if (!hasLoc) Toast.makeText(ctx, "Сначала разрешите геолокацию", Toast.LENGTH_SHORT).show()
            else bg.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        }
        CheckRow(Perms.notifications(ctx), "Уведомления", "Тихие сообщения о засчитанных тренировках", "Разрешить") {
            if (Build.VERSION.SDK_INT >= 33) notif.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        CheckRow(Perms.battery(ctx), "Батарея без ограничений", "Чтобы система не усыпляла учёт", "Открыть") {
            ctx.startActivity(
                Intent(AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))
            )
        }
    }
    }
}

/** Блок «Дом»: место + Wi‑Fi. */
@Composable
fun HomeBlock(data: AppData) {
    val ctx = LocalContext.current
    val s = data.settings
    var busy by remember { mutableStateOf(false) }
    var ssid by remember(s.homeSsid) { mutableStateOf(s.homeSsid) }
    Column {
        Text(
            if (s.hasHome) "Дом сохранён. Учёт рабочего времени: от выхода из дома до возвращения."
            else "Встаньте дома и нажмите кнопку: приложение запомнит место и домашний Wi‑Fi.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(8.dp))
        Button(enabled = !busy, onClick = {
            busy = true
            currentLocation(ctx) { l ->
                busy = false
                if (l == null) {
                    Toast.makeText(ctx, "Не удалось определить место. Включена ли геолокация?", Toast.LENGTH_LONG).show()
                    return@currentLocation
                }
                val cur = Wifi.currentSsid(ctx)
                Store.update { d ->
                    val names = d.settings.homeSsid.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                    val newSsid = if (cur != null && names.none { it.equals(cur, true) }) (names + cur).joinToString(", ")
                    else d.settings.homeSsid
                    d.copy(settings = d.settings.copy(homeLat = l.latitude, homeLng = l.longitude, homeSsid = newSsid))
                }
                GeoSync.sync(ctx)
                Toast.makeText(ctx, "Дом сохранён" + (cur?.let { ", Wi‑Fi «$it»" } ?: ""), Toast.LENGTH_SHORT).show()
            }
        }) {
            Icon(Icons.Default.Home, null)
            Text(if (busy) "  Определяю…" else if (s.hasHome) "  Я дома: обновить" else "  Я сейчас дома")
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = ssid,
            onValueChange = { ssid = it },
            label = { Text("Домашний Wi‑Fi (можно несколько через запятую)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (ssid != s.homeSsid) {
            TextButton(onClick = { Store.update { it.copy(settings = it.settings.copy(homeSsid = ssid.trim())) } }) {
                Text("Сохранить Wi‑Fi")
            }
        }
        if (s.hasHome) {
            Text("Радиус дома: ${s.homeRadius} м", style = MaterialTheme.typography.bodySmall)
            var r by remember(s.homeRadius) { mutableStateOf(s.homeRadius.toFloat()) }
            Slider(
                value = r, onValueChange = { r = it }, valueRange = 100f..300f, steps = 7,
                onValueChangeFinished = {
                    Store.update { it.copy(settings = it.settings.copy(homeRadius = r.toInt())) }
                    GeoSync.sync(ctx)
                },
            )
        }
    }
}

private val DAYS = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс")

@Composable
fun HoursBlock(data: AppData) {
    val ctx = LocalContext.current
    val s = data.settings
    Column {
        Text("Учёт работает только в эти часы и дни. В остальное время приложение ничего не считает.", style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
            OutlinedButton(onClick = {
                pickTime(ctx, s.startMin) { m -> Store.update { it.copy(settings = it.settings.copy(startMin = m)) } }
            }) { Text("с ${hm(s.startMin)}") }
            OutlinedButton(onClick = {
                pickTime(ctx, s.endMin) { m -> Store.update { it.copy(settings = it.settings.copy(endMin = m)) } }
            }) { Text("до ${hm(s.endMin)}") }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DAYS.forEachIndexed { i, name ->
                val day = i + 1
                FilterChip(
                    selected = day in s.days,
                    onClick = {
                        Store.update {
                            val days = if (day in it.settings.days) it.settings.days - day else it.settings.days + day
                            it.copy(settings = it.settings.copy(days = days))
                        }
                    },
                    label = { Text(name) },
                )
            }
        }
        val on = DAYS.filterIndexed { i, _ -> (i + 1) in s.days }
        val off = DAYS.filterIndexed { i, _ -> (i + 1) !in s.days }
        Text(
            when {
                off.isEmpty() -> "✓ Учёт каждый день"
                on.isEmpty() -> "✗ Не выбран ни один день: учёт выключен"
                else -> "Учёт: ${on.joinToString(", ")}. Выходные: ${off.joinToString(", ")}"
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (on.size < 3) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
        Text(
            "Выделенный день: учёт включён. Нажатие включает или выключает день.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun SetupScreen(data: AppData, nav: Nav) {
    val ctx = LocalContext.current
    Scaffold(topBar = { TopAppBar(title = { Text("Настройка за минуту") }) }) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
        ) {
            Text(
                "Приложение само считает тренировки по геопозиции: пробыли у клиента 30 минут и больше, значит тренировка была. " +
                    "Интернет не нужен, батарея почти не тратится.",
                style = MaterialTheme.typography.bodyMedium,
            )
            SectionTitle("1. Разрешения")
            Card { Column(Modifier.padding(12.dp)) { PermissionChecklist() } }
            SectionTitle("2. Дом")
            Card { Column(Modifier.padding(12.dp)) { HomeBlock(data) } }
            SectionTitle("3. Рабочие часы")
            Card { Column(Modifier.padding(12.dp)) { HoursBlock(data) } }
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = {
                    Store.update { it.copy(settings = it.settings.copy(setupDone = true)) }
                    GeoSync.sync(ctx)
                    nav.reset(Screen.Home)
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Готово") }
            if (!Perms.background(ctx)) {
                Text(
                    "Без геолокации «Всегда» учёт будет только ручным.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 6.dp).align(Alignment.CenterHorizontally),
                )
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
fun SettingsScreen(data: AppData, nav: Nav) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching { ctx.contentResolver.openOutputStream(uri)?.use { it.write(Store.exportJson().toByteArray()) } }
            .onSuccess { Toast.makeText(ctx, "Сохранено", Toast.LENGTH_SHORT).show() }
            .onFailure { Toast.makeText(ctx, "Ошибка: ${it.message}", Toast.LENGTH_LONG).show() }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val text = ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
                Store.importJson(text)
                GeoSync.sync(ctx)
            }.onSuccess { Toast.makeText(ctx, "Данные восстановлены", Toast.LENGTH_SHORT).show() }
                .onFailure { Toast.makeText(ctx, "Не тот файл: ${it.message}", Toast.LENGTH_LONG).show() }
        }
    }
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Настройки") },
            navigationIcon = { IconButton(onClick = nav::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") } },
        )
    }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            SectionTitle("Проверка работы")
            Card { Column(Modifier.padding(12.dp)) { PermissionChecklist() } }
            Spacer(Modifier.height(8.dp))
            GeoStateCard { nav.go(Screen.Log) }
            OutlinedButton(onClick = { nav.go(Screen.Log) }, modifier = Modifier.padding(top = 8.dp)) {
                Text("Журнал работы и проверка «Где я сейчас?»")
            }
            SectionTitle("Дом")
            Card { Column(Modifier.padding(12.dp)) { HomeBlock(data) } }
            SectionTitle("Рабочие часы")
            Card { Column(Modifier.padding(12.dp)) { HoursBlock(data) } }
            SectionTitle("Напоминания и будильник")
            Card { Column(Modifier.padding(12.dp)) { RemindersBlock(data) } }
            SectionTitle("Маршруты: метро и пешком")
            Card { Column(Modifier.padding(12.dp)) { RoutesBlock(data) } }
            SectionTitle("Telegram: план на завтра")
            Card { Column(Modifier.padding(12.dp)) { TelegramBlock(data) } }
            SectionTitle("Bybit: автоподтверждение оплат")
            Card { Column(Modifier.padding(12.dp)) { BybitBlock() } }
            SectionTitle("Менеджер на компьютере")
            Card { Column(Modifier.padding(12.dp)) { HubBlock() } }
            SectionTitle("Общие места")
            Card { Column(Modifier.padding(12.dp)) { PlacesBlock(data, nav) } }
            SectionTitle("Данные")
            Card {
                Column(Modifier.padding(12.dp)) {
                    Text(
                        "Данные хранятся только в телефоне и автоматически попадают в резервную копию Google. " +
                            "Можно сохранить файл вручную.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                        OutlinedButton(onClick = { export.launch("trenirovki-${java.time.LocalDate.now()}.json") }) { Text("Сохранить файл") }
                        OutlinedButton(onClick = { importer.launch(arrayOf("application/json", "application/octet-stream", "*/*")) }) {
                            Text("Восстановить")
                        }
                    }
                }
            }
            SectionTitle("Как считается")
            Text(
                "• Пробыли у клиента от 30 минут: 1 тренировка. Каждая следующая через длительность тренировки (+10 минут запаса). " +
                    "Пороги меняются в карточке клиента.\n" +
                    "• После выхода приходит тихое уведомление с кнопками «Отменить» и «+1».\n" +
                    "• Рабочее время: от выхода из дома до возвращения (по домашнему Wi‑Fi или по месту). " +
                    "Выходы без тренировок считаются личными, это можно поменять в статистике.\n" +
                    "• Общее место (кафе): если у клиентов задано расписание, занятия разбираются сами. " +
                    "Иначе после выхода приходит вопрос «С кем?».",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
fun RemindersBlock(data: AppData) {
    val ctx = LocalContext.current
    val s = data.settings
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    fun save(f: (com.rifat.trainercount.logic.Settings) -> com.rifat.trainercount.logic.Settings) {
        Store.update { it.copy(settings = f(it.settings)) }
        Planner.reschedule(ctx)
    }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Вечером: что завтра")
                Text("Сводка занятий и свободных окон на завтра", style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = s.eveningOn, onCheckedChange = { v -> save { it.copy(eveningOn = v) } })
        }
        if (s.eveningOn) OutlinedButton(onClick = {
            pickTime(ctx, s.eveningMin) { m -> save { it.copy(eveningMin = m) } }
        }) { Text("в ${hm(s.eveningMin)}") }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Будильник перед тренировкой")
                Text("Звонит до первой утренней тренировки дня", style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = s.alarmOn, onCheckedChange = { v -> save { it.copy(alarmOn = v) } })
        }
        if (s.alarmOn) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("За сколько", modifier = Modifier.weight(1f))
                Stepper(s.alarmLead, { v -> save { it.copy(alarmLead = v) } }, 15..120, 15) { "$it мин" }
            }
            OutlinedButton(onClick = {
                pickTime(ctx, s.alarmBefore) { m -> save { it.copy(alarmBefore = m) } }
            }) { Text("если тренировка раньше ${hm(s.alarmBefore)}") }
            AlarmSoundBlock(data)
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Напоминание перед тренировкой")
                Text("Короткий звук, видно на экране блокировки. Кроме утренней с будильником", style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = s.soonOn, onCheckedChange = { v -> save { it.copy(soonOn = v) } })
        }
        if (s.soonOn) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("За сколько", modifier = Modifier.weight(1f))
            Stepper(s.soonLead, { v -> save { it.copy(soonLead = v) } }, 10..90, 5) { "$it мин" }
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Дорога, если маршрута нет")
                Text("Для клиентов без места на карте. Маршруты: раздел ниже", style = MaterialTheme.typography.bodySmall)
            }
            Stepper(s.travelMin, { v -> save { it.copy(travelMin = v) } }, 0..90, 15) { "$it мин" }
        }
        key(tick) {
            if (!Planner.canExact(ctx)) CheckRow(false, "Точные будильники", "Нужно, чтобы будильник звонил вовремя", "Открыть") {
                if (Build.VERSION.SDK_INT >= 31) ctx.startActivity(
                    Intent(AndroidSettings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${ctx.packageName}"))
                )
            }
            val nm = ctx.getSystemService(android.app.NotificationManager::class.java)
            if (Build.VERSION.SDK_INT >= 34 && !nm.canUseFullScreenIntent()) CheckRow(
                false, "Будильник на весь экран", "Чтобы будильник открывался поверх блокировки", "Открыть",
            ) {
                ctx.startActivity(
                    Intent(AndroidSettings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${ctx.packageName}"))
                )
            }
        }
        val now = System.currentTimeMillis()
        val ready = readyInDays(data, now)
        val next = nextAlarm(data, now)
        Text(
            when {
                ready > 0 -> "Напоминания включатся через $ready дн., когда соберётся расписание"
                next != null -> "Ближайший будильник: ${fDow(next.first)} ${fTime(next.first)}"
                else -> "Ближайших утренних тренировок нет"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}


@Composable
fun AlarmSoundBlock(data: AppData) {
    val ctx = LocalContext.current
    val s = data.settings
    fun save(f: (com.rifat.trainercount.logic.Settings) -> com.rifat.trainercount.logic.Settings) =
        Store.update { it.copy(settings = f(it.settings)) }
    var vol by remember(s.alarmVolume) { mutableStateOf(s.alarmVolume.toFloat()) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        @Suppress("DEPRECATION")
        val uri = r.data?.getParcelableExtra<Uri>(android.media.RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
        if (r.resultCode == android.app.Activity.RESULT_OK && uri != null) save { it.copy(alarmTone = uri.toString()) }
    }
    val toneName = remember(s.alarmTone) {
        runCatching {
            android.media.RingtoneManager.getRingtone(ctx, com.rifat.trainercount.geo.AlarmService.toneUri(s.alarmTone))?.getTitle(ctx)
        }.getOrNull() ?: "Стандартная"
    }
    Column(Modifier.padding(top = 8.dp)) {
        Text("Громкость: ${vol.toInt()} %", style = MaterialTheme.typography.bodyMedium)
        Slider(
            value = vol, onValueChange = { vol = it }, valueRange = 5f..100f, steps = 18,
            onValueChangeFinished = { save { it.copy(alarmVolume = vol.toInt()) } },
        )
        Text(
            "От громкости будильников телефона. 50 % примерно вдвое тише.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Плавно нарастает (30 сек)", modifier = Modifier.weight(1f))
            Switch(checked = s.alarmFade, onCheckedChange = { v -> save { it.copy(alarmFade = v) } })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Вибрация", modifier = Modifier.weight(1f))
            Switch(checked = s.alarmVibrate, onCheckedChange = { v -> save { it.copy(alarmVibrate = v) } })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                picker.launch(
                    Intent(android.media.RingtoneManager.ACTION_RINGTONE_PICKER)
                        .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TYPE, android.media.RingtoneManager.TYPE_ALL)
                        .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                        .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, com.rifat.trainercount.geo.AlarmService.toneUri(s.alarmTone))
                        .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TITLE, "Мелодия будильника")
                )
            }) { Text("Мелодия: $toneName", maxLines = 1) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                save { it.copy(alarmVolume = vol.toInt()) }
                com.rifat.trainercount.geo.AlarmService.start(ctx, "Так будет звучать будильник", preview = true)
            }) { Text("Проверить звук") }
            TextButton(onClick = { com.rifat.trainercount.geo.AlarmService.stop(ctx) }) { Text("Стоп") }
        }
    }
}

@Composable
fun TelegramBlock(data: AppData) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val s = data.settings
    fun save(f: (com.rifat.trainercount.logic.Settings) -> com.rifat.trainercount.logic.Settings) {
        Store.update { it.copy(settings = f(it.settings)) }
        Planner.reschedule(ctx)
    }
    var token by remember(s.tgToken) { mutableStateOf(s.tgToken) }
    var bot by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf("") }
    var chats by remember { mutableStateOf<List<com.rifat.trainercount.geo.Telegram.Chat>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var aiKey by remember(s.aiKey) { mutableStateOf(s.aiKey) }
    var aiStatus by remember { mutableStateOf("") }

    fun io(block: suspend () -> Unit) {
        busy = true
        scope.launch {
            block()
            busy = false
        }
    }

    Column {
        Text(
            "Каждый вечер бот сам отправит жене план на завтра: кто, во сколько и где.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            "1. В Telegram откройте @BotFather, отправьте /newbot, придумайте имя. Он пришлёт токен вида 123456:ABC-DEF…\n" +
                "2. Вставьте токен ниже и нажмите «Проверить».\n" +
                "3. Жена находит вашего бота по имени и нажимает «Старт».\n" +
                "4. Нажмите «Найти чат» и выберите её.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        OutlinedTextField(
            value = token, onValueChange = { token = it.trim() }, label = { Text("Токен бота") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            OutlinedButton(enabled = !busy && token.isNotBlank(), onClick = {
                io {
                    val name = withContext(Dispatchers.IO) { com.rifat.trainercount.geo.Telegram.botName(token) }
                    bot = name
                    status = if (name != null) "✓ Бот @$name" else "✗ Токен не подошёл или нет интернета"
                    if (name != null) save { it.copy(tgToken = token, tgBotName = name) }
                }
            }) { Text("Проверить") }
            OutlinedButton(enabled = !busy && s.tgToken.isNotBlank(), onClick = {
                io {
                    // Пока бот работает, сообщения забирает он: берём чаты, которые он видел.
                    val found = if (s.tgBotOn) emptyList() else withContext(Dispatchers.IO) { com.rifat.trainercount.geo.Telegram.chats(s.tgToken) }
                    chats = (found + com.rifat.trainercount.geo.Telegram.seen(ctx)).distinctBy { it.id }
                    status = if (chats.isEmpty()) "Чатов нет: пусть жена откроет бота${bot?.let { " @$it" } ?: ""} и нажмёт «Старт», затем повторите"
                    else "Выберите, кому отправлять:"
                }
            }) { Text("Найти чат") }
        }
        if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            chats.forEach { c ->
                FilterChip(
                    selected = s.tgChatId == c.id,
                    onClick = { save { it.copy(tgChatId = c.id, tgChatName = c.name, tgOn = true) } },
                    label = { Text(c.name.ifBlank { c.id }) },
                )
            }
        }
        if (s.tgChatId.isNotBlank()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Отправлять: ${s.tgChatName.ifBlank { s.tgChatId }}")
                    Text("каждый вечер в ${hm(s.tgMin)}", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = s.tgOn, onCheckedChange = { v -> save { it.copy(tgOn = v) } })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { pickTime(ctx, s.tgMin) { m -> save { it.copy(tgMin = m) } } }) { Text("Время ${hm(s.tgMin)}") }
                OutlinedButton(onClick = {
                    com.rifat.trainercount.geo.Telegram.enqueue(
                        ctx, com.rifat.trainercount.logic.familyText(data, System.currentTimeMillis(), s.tgAddress),
                    )
                    Toast.makeText(ctx, "Отправляю, результат в журнале", Toast.LENGTH_SHORT).show()
                }) { Text("Отправить сейчас") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Писать адреса", modifier = Modifier.weight(1f))
                Switch(checked = s.tgAddress, onCheckedChange = { v -> save { it.copy(tgAddress = v) } })
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Отвечать на сообщения")
                    Text(
                        "Можно спросить «что в пятницу», «где Рифат», записать «30.10 17:00 стоматолог Лера». " +
                            "Работает без ИИ и бесплатно, нужен интернет. В шторке будет тихий значок «Бот на связи».",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(checked = s.tgBotOn, onCheckedChange = { v ->
                    save { it.copy(tgBotOn = v) }
                    com.rifat.trainercount.geo.BotService.sync(ctx)
                })
            }
            if (s.tgBotOn) {
                val known = (chats + com.rifat.trainercount.geo.Telegram.seen(ctx)).distinctBy { it.id }.filter { it.id != s.tgChatId }
                Text(
                    "Отвечает: ${s.tgChatName.ifBlank { s.tgChatId }}" + if (known.isNotEmpty()) ". Кому ещё можно (например, себе):" else
                        ". Чтобы писать боту самому, откройте его в своём Telegram, нажмите «Старт», затем «Найти чат».",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    known.forEach { c ->
                        FilterChip(
                            selected = c.id in s.tgAllowed,
                            onClick = { save { st -> st.copy(tgAllowed = if (c.id in st.tgAllowed) st.tgAllowed - c.id else st.tgAllowed + c.id) } },
                            label = { Text(c.name.ifBlank { c.id }) },
                        )
                    }
                }
                Text("Помощь ИИ (бесплатно, по желанию)", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
                Text(
                    "С ключом Gemini бот отвечает по-человечески и понимает свободные фразы: «где он закончит и куда мне подъехать?», " +
                        "«Лера в четверг после обеда к зубному». Для ответа в Google уходят сообщение, расписание на неделю с адресами " +
                        "и где вы сейчас. Без ключа бот отвечает по шаблону.\n" +
                        "1. Откройте в браузере aistudio.google.com и войдите своим Google-аккаунтом.\n" +
                        "2. Нажмите «Get API key», затем «Create API key».\n" +
                        "3. Скопируйте ключ (длинная строка, начинается с AIza… или AQ.…), вставьте ниже и нажмите «Проверить».",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = aiKey, onValueChange = { aiKey = it.trim() }, label = { Text("Ключ Gemini") },
                    singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                    OutlinedButton(enabled = !busy && aiKey.isNotBlank(), onClick = {
                        io {
                            // Проверяем по-настоящему: подбираем модель и задаём ей вопрос.
                            val r = withContext(Dispatchers.IO) {
                                runCatching {
                                    val m = com.rifat.trainercount.geo.Gemini.pickModel(aiKey)
                                    val answer = com.rifat.trainercount.geo.Gemini.ask(aiKey, m, "Ответь JSON {\"ok\": true}")
                                    if (answer.isBlank()) error("модель $m не ответила")
                                    m
                                }
                            }
                            aiStatus = r.fold(
                                { m -> save { it.copy(aiKey = aiKey, aiModel = m) }; "✓ Работает (модель $m)" },
                                { e -> "✗ Ключ не подошёл или нет интернета: ${e.message}" },
                            )
                        }
                    }) { Text("Проверить") }
                    if (s.aiKey.isNotBlank()) OutlinedButton(onClick = {
                        aiKey = ""; aiStatus = ""; save { it.copy(aiKey = "", aiModel = "") }
                    }) { Text("Убрать") }
                }
                if (aiStatus.isNotBlank()) Text(aiStatus, style = MaterialTheme.typography.bodySmall)
            }
            Text("Так будет выглядеть:", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
            Text(
                com.rifat.trainercount.logic.familyText(data, System.currentTimeMillis(), s.tgAddress),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun HubBlock() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var site by remember { mutableStateOf(com.rifat.trainercount.geo.Hub.site(ctx)) }
    var on by remember { mutableStateOf(com.rifat.trainercount.geo.Hub.on(ctx)) }
    var key by remember { mutableStateOf(com.rifat.trainercount.geo.Hub.key(ctx)) }
    var status by remember { mutableStateOf(com.rifat.trainercount.geo.Hub.status(ctx)) }
    var busy by remember { mutableStateOf(false) }
    fun copy(label: String, text: String) {
        ctx.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText(label, text))
        android.widget.Toast.makeText(ctx, "Скопировано", android.widget.Toast.LENGTH_SHORT).show()
    }
    Column {
        Text(
            "Приложение отправляет данные (расписание, визиты, деньги, отмены, расходы) на ваш сайт (bodypassport.app), " +
                "а менеджер в VS Code читает их оттуда и может давать команды обычными словами. " +
                "Обмен раз в 15 минут, при открытии приложения и раз в минуту, пока работает Telegram-бот.",
            style = MaterialTheme.typography.bodyMedium,
        )
        OutlinedTextField(
            value = site, onValueChange = { site = it.trim() }, label = { Text("Адрес сайта, например bodypassport.app") },
            singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
        Text("Ключ для менеджера: ${key.take(6)}…", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
            OutlinedButton(enabled = !busy && site.isNotBlank(), onClick = {
                busy = true
                com.rifat.trainercount.geo.Hub.save(ctx, site); on = true
                scope.launch {
                    status = withContext(Dispatchers.IO) { com.rifat.trainercount.geo.Hub.sync(ctx) }
                    busy = false
                }
            }) { Text(if (busy) "Отправляю…" else if (on) "Отправить сейчас" else "Подключить") }
            OutlinedButton(onClick = { copy("Ключ", key) }) { Text("Копировать ключ") }
        }
        if (on) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
            OutlinedButton(onClick = {
                copy("Менеджер", "TRAINER_URL=${com.rifat.trainercount.geo.Hub.endpoint(site)}\nTRAINER_KEY=$key")
            }) { Text("Копировать для .env") }
            androidx.compose.material3.TextButton(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    withContext(Dispatchers.IO) { com.rifat.trainercount.geo.Hub.newKey(ctx) }
                    key = com.rifat.trainercount.geo.Hub.key(ctx)
                    status = withContext(Dispatchers.IO) { com.rifat.trainercount.geo.Hub.sync(ctx) }
                    busy = false
                }
            }) { Text("Новый ключ") }
        }
        if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
fun BybitBlock() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var key by remember { mutableStateOf(com.rifat.trainercount.geo.Bybit.key(ctx)) }
    var secret by remember { mutableStateOf(com.rifat.trainercount.geo.Bybit.secret(ctx)) }
    var on by remember { mutableStateOf(com.rifat.trainercount.geo.Bybit.on(ctx)) }
    var status by remember { mutableStateOf(com.rifat.trainercount.geo.Bybit.lastStatus(ctx)) }
    var busy by remember { mutableStateOf(false) }
    Column {
        Text(
            "Клиенты платят USDT переводом внутри Bybit (по UID или e-mail)? Приложение раз в 15 минут смотрит входящие " +
                "переводы и само записывает оплату тем клиентам, у кого включено «Оплата через Bybit автоматически». " +
                "Остальные клиенты отмечаются вручную, как раньше. Ключ только для чтения: деньгами он управлять не может.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            "1. В приложении Bybit: профиль (иконка слева сверху) → API → «Создать новый ключ» → «Ключи, созданные системой».\n" +
                "2. Разрешения: «Только чтение». Торговлю и вывод не включайте. IP не привязывайте.\n" +
                "Для экрана «Деньги» отметьте в разрешениях чтение кошелька (Wallet) и карты (Bybit Card), если такой пункт есть: тогда покупки по карте и выводы попадут в расходы.\n" +
                "3. Скопируйте API Key и API Secret сюда и нажмите «Проверить».\n" +
                "4. У нужных клиентов: «Изменить» → включите «Оплата через Bybit» и впишите их UID или e-mail.\n" +
                "Учитываются USDT и USDC после подключения: переводы внутри Bybit и по сети (TRC20 и др.) с личного кошелька клиента. " +
                "Если клиент выводит с другой биржи, адрес отправителя у неё общий: такой перевод придёт уведомлением, его нужно внести вручную.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        OutlinedTextField(
            value = key, onValueChange = { key = it.trim() }, label = { Text("API Key") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = secret, onValueChange = { secret = it.trim() }, label = { Text("API Secret") },
            singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            OutlinedButton(enabled = !busy && key.isNotBlank() && secret.isNotBlank(), onClick = {
                busy = true
                scope.launch {
                    val r = withContext(Dispatchers.IO) {
                        runCatching { com.rifat.trainercount.geo.Bybit.deposits(key, secret, System.currentTimeMillis() - 7L * 24 * 3600_000).size }
                    }
                    status = r.fold(
                        { n ->
                            com.rifat.trainercount.geo.Bybit.save(ctx, key, secret); on = true
                            "✓ Работает. Входящих переводов за 7 дней: $n. Новые оплаты будут записываться сами."
                        },
                        { e -> "✗ Не получилось: ${e.message}. Проверьте ключ, секрет и что ключ «Только чтение» не удалён." },
                    )
                    busy = false
                }
            }) { Text("Проверить") }
            if (on) OutlinedButton(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    status = withContext(Dispatchers.IO) {
                        runCatching { "✓ " + com.rifat.trainercount.geo.Bybit.check(ctx) }.getOrElse { e -> com.rifat.trainercount.geo.Bybit.fail(ctx, e); "✗ ${e.message}" }
                    }
                    busy = false
                }
            }) { Text("Проверить оплаты") }
            if (on) OutlinedButton(onClick = {
                com.rifat.trainercount.geo.Bybit.clear(ctx); key = ""; secret = ""; on = false; status = ""
            }) { Text("Отключить") }
        }
        if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
fun RoutesBlock(data: AppData) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val R = com.rifat.trainercount.geo.Routes
    var key by remember { mutableStateOf(R.googleKey(ctx)) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var google by remember { mutableStateOf(key.isNotBlank()) }
    Column {
        Text(
            "Помощник сам считает дорогу между клиентами бесплатно: метро по схеме всех линий (A–E, H) с пересадками " +
                "и пешком по настоящим улицам (OpenStreetMap). Ничего настраивать не нужно. Автобусы не учитываются.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text("Запас к дороге", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
        Stepper(data.settings.travelExtra, { v -> Store.update { it.copy(settings = it.settings.copy(travelExtra = v)) } }, 0..30, step = 5) { "$it мин" }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            Text("Точнее через Google Maps (необязательно)", modifier = Modifier.weight(1f))
            Switch(checked = google, onCheckedChange = { google = it })
        }
        if (!google) return@Column
        Text(
            "С ключом Google считает и автобусы, и реальное расписание. Нужен проект в console.cloud.google.com с включёнными Routes API и оплатой.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        OutlinedTextField(
            // Ключ сохраняется сразу, даже если проверка не прошла.
            value = key, onValueChange = { key = it.trim(); R.setGoogleKey(ctx, key) }, label = { Text("Ключ Google Maps (Routes API)") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            OutlinedButton(enabled = !busy && key.isNotBlank(), onClick = {
                busy = true
                scope.launch {
                    // Проверка на настоящем маршруте: от Обелиска до станции Ministro Carranza.
                    val r = withContext(Dispatchers.IO) {
                        runCatching { R.google(key, -34.6037 to -58.3816, -34.5757 to -58.4354, System.currentTimeMillis() + 3600_000) }
                    }
                    status = r.fold(
                        { l -> if (l == null) "✓ Ключ принят, но Google не нашёл маршрут на транспорте для пробной точки." else "✓ Работает. Обелиск → Ministro Carranza: ${l.how}" },
                        { e -> "✗ " + R.explain(e.message.orEmpty()) + "\n\nОтвет Google: ${e.message}" },
                    )
                    busy = false
                }
            }) { Text("Проверить") }
            if (R.googleKey(ctx).isNotBlank()) OutlinedButton(onClick = { R.setGoogleKey(ctx, ""); key = ""; status = "" }) { Text("Убрать") }
        }
        if (status.isNotBlank()) androidx.compose.foundation.text.selection.SelectionContainer {
            Text(status, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
        }
        if (R.googleKey(ctx).isNotBlank() && status.isBlank()) Text("Ключ сохранён. Нажмите «Проверить».", style = MaterialTheme.typography.bodySmall)
    }
}
