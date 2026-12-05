package com.rifat.trainercount.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rifat.trainercount.data.Store
import com.rifat.trainercount.geo.GeoSync
import com.rifat.trainercount.geo.Notifier
import com.rifat.trainercount.geo.Planner
import com.rifat.trainercount.geo.Tracker

sealed interface Screen {
    data object Setup : Screen
    data object Home : Screen
    data object Stats : Screen
    data object Settings : Screen
    data class ClientView(val id: String) : Screen
    data class Edit(val id: String?, val fromStay: Boolean = false) : Screen
    data class EditPlace(val id: String?) : Screen
    data object Log : Screen
    data object Schedule : Screen
    data object FindWindow : Screen
    data object Chat : Screen
    data object Money : Screen
}

class Nav(private val stack: SnapshotStateList<Screen>) {
    val current get() = stack.last()
    /** Открыть вопрос «с кем было занятие» на главном экране. */
    var openPending by mutableStateOf<String?>(null)
    /** Открыть расписание на этом дне. */
    var scheduleDate by mutableStateOf<java.time.LocalDate?>(null)
    /** Открыть вопрос «было ли занятие» после долгой стоянки. */
    var openStay by mutableStateOf(false)
    fun go(s: Screen) = stack.add(s)
    fun back() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }
    fun reset(s: Screen) {
        stack.clear()
        stack.add(s)
    }
}

class MainActivity : ComponentActivity() {
    private val stack = mutableStateListOf<Screen>()
    private val nav = Nav(stack)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Store.init(this)
        stack.add(if (Store.data.value.settings.setupDone) Screen.Home else Screen.Setup)
        openFrom(intent)
        setContent {
            AppTheme {
                var crash by androidx.compose.runtime.remember { mutableStateOf(Store.takeCrash(this)) }
                crash?.let { text ->
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { crash = null },
                        title = { androidx.compose.material3.Text("Приложение закрылось с ошибкой") },
                        text = {
                            androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                                androidx.compose.material3.Text("Скопируйте и пришлите текст, чтобы её исправить.\n\n$text", style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                            }
                        },
                        confirmButton = {
                            androidx.compose.material3.TextButton(onClick = {
                                getSystemService(android.content.ClipboardManager::class.java)
                                    ?.setPrimaryClip(android.content.ClipData.newPlainText("Ошибка", text))
                                crash = null
                            }) { androidx.compose.material3.Text("Копировать") }
                        },
                        dismissButton = { androidx.compose.material3.TextButton(onClick = { crash = null }) { androidx.compose.material3.Text("Закрыть") } },
                    )
                }
                val data by Store.data.collectAsStateWithLifecycle()
                BackHandler(enabled = stack.size > 1) { nav.back() }
                when (val s = nav.current) {
                    Screen.Setup -> SetupScreen(data, nav)
                    Screen.Home -> HomeScreen(data, nav)
                    Screen.Stats -> StatsScreen(data, nav)
                    Screen.Settings -> SettingsScreen(data, nav)
                    is Screen.ClientView -> ClientScreen(data, s.id, nav)
                    is Screen.Edit -> EditClientScreen(data, s.id, nav, s.fromStay)
                    is Screen.EditPlace -> EditPlaceScreen(data, s.id, nav)
                    Screen.Log -> LogScreen(nav)
                    Screen.Schedule -> ScheduleScreen(data, nav)
                    Screen.FindWindow -> FindWindowScreen(data, nav)
                    Screen.Chat -> ChatScreen(data, nav)
                    Screen.Money -> MoneyScreen(data, nav)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFrom(intent)
    }

    private fun openFrom(i: Intent?) {
        if (i == null || !Store.data.value.settings.setupDone) return
        if (i.getBooleanExtra(Planner.EXTRA_SCHEDULE, false)) {
            i.removeExtra(Planner.EXTRA_SCHEDULE)
            nav.reset(Screen.Home)
            nav.go(Screen.Schedule)
            return
        }
        if (i.getStringExtra(Notifier.EXTRA_STAY) != null) {
            i.removeExtra(Notifier.EXTRA_STAY)
            nav.reset(Screen.Home)
            nav.openStay = true
            return
        }
        i.getStringExtra(Notifier.EXTRA_PENDING)?.let { pid ->
            i.removeExtra(Notifier.EXTRA_PENDING)
            nav.reset(Screen.Home)
            nav.openPending = pid
            return
        }
        val id = i.getStringExtra(Notifier.EXTRA_CLIENT) ?: return
        i.removeExtra(Notifier.EXTRA_CLIENT)
        if (Store.data.value.settings.setupDone && nav.current != Screen.ClientView(id)) nav.go(Screen.ClientView(id))
    }

    override fun onResume() {
        super.onResume()
        GeoSync.sync(this)
        Tracker.checkWifiNow(this)
        Planner.refresh(this)
        com.rifat.trainercount.geo.BotService.sync(this)
        com.rifat.trainercount.geo.Bybit.checkSoon(this)
        com.rifat.trainercount.geo.Hub.syncSoon(this)
        com.rifat.trainercount.geo.Notifier.askEvents(this)
    }
}
