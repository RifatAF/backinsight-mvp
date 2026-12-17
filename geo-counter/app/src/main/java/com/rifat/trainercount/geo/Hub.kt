package com.rifat.trainercount.geo

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.rifat.trainercount.data.Store
import com.rifat.trainercount.logic.Period
import com.rifat.trainercount.logic.dayOutcomes
import com.rifat.trainercount.logic.dayText
import com.rifat.trainercount.logic.incomeSeries
import com.rifat.trainercount.logic.isTransfer
import com.rifat.trainercount.logic.stops
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/**
 * Связь с менеджером на компьютере через сайт (bodypassport.app, /api/trainer): приложение отправляет снимок данных
 * и выполняет команды, которые менеджер туда положил. Ключ живёт только в телефоне и у менеджера.
 */
object Hub {
    private const val PREFS = "hub"
    @Volatile private var lastPoll = 0L

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun site(ctx: Context) = prefs(ctx).getString("site", "").orEmpty()
    fun on(ctx: Context) = site(ctx).isNotBlank()
    fun status(ctx: Context) = prefs(ctx).getString("status", "").orEmpty()

    /** Ключ создаётся один раз в телефоне: 40 случайных символов. */
    fun key(ctx: Context): String {
        val p = prefs(ctx)
        p.getString("key", null)?.let { return it }
        val abc = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"
        val rnd = java.security.SecureRandom()
        val k = (1..40).map { abc[rnd.nextInt(abc.length)] }.joinToString("")
        p.edit().putString("key", k).apply()
        return k
    }

    fun endpoint(site: String) = site.trim().trimEnd('/').let { if (it.startsWith("http")) it else "https://$it" } + "/api/trainer"

    fun save(ctx: Context, site: String) {
        prefs(ctx).edit().putString("site", site.trim()).apply()
        schedule(ctx)
    }

    fun clear(ctx: Context) {
        prefs(ctx).edit().remove("site").remove("status").apply()
        WorkManager.getInstance(ctx).cancelUniqueWork("hub")
    }

    /** Новый ключ: старый перестаёт работать у менеджера, на сервере всё стирается. */
    fun newKey(ctx: Context) {
        if (on(ctx)) runCatching { call(ctx, "POST", "reset", JSONObject()) }
        prefs(ctx).edit().remove("key").apply()
    }

    fun schedule(ctx: Context) {
        if (!on(ctx)) return
        val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
            "hub", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<HubWorker>(15, TimeUnit.MINUTES).setConstraints(net).build(),
        )
    }

    fun syncSoon(ctx: Context) {
        if (!on(ctx)) return
        val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(
            "hub-now", ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<HubWorker>().setConstraints(net).build(),
        )
    }

    /** Из цикла Telegram-бота: команды менеджера проверяются раз в минуту, пока бот работает. */
    fun pollFromBot(ctx: Context) {
        val now = System.currentTimeMillis()
        if (!on(ctx) || now - lastPoll < 60_000) return
        lastPoll = now
        Thread { runCatching { sync(ctx) } }.apply { isDaemon = true }.start()
    }

    private fun call(ctx: Context, method: String, op: String, body: JSONObject? = null, query: String = ""): String {
        val c = URL(endpoint(site(ctx)) + "?op=$op$query").openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.requestMethod = method
        c.setRequestProperty("Authorization", "Bearer " + key(ctx))
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
        }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        c.disconnect()
        if (code !in 200..299) error("сайт ответил $code: " + text.take(200))
        return text
    }

    /** Снимок для менеджера: все данные без ключей и паролей плюс готовые сводки. */
    fun snapshot(ctx: Context): JSONObject {
        val d = Store.data.value
        val now = System.currentTimeMillis()
        val today = LocalDate.now()
        val data = Store.toJson(d)
        data.optJSONObject("settings")?.let { s ->
            s.keys().asSequence().toList().filter { Regex("token|key|secret|pass", RegexOption.IGNORE_CASE).containsMatchIn(it) }.forEach { s.remove(it) }
        }
        val income = JSONArray().apply {
            incomeSeries(d, Period.MONTH, today).forEach {
                put(JSONObject().put("month", it.from.toString()).put("sessions", it.sessions).put("money", it.money).put("burnedMoney", it.burnedMoney))
            }
        }
        val first = d.visits.minOfOrNull { it.start }?.let { com.rifat.trainercount.logic.dayOf(it) } ?: today
        val days = dayOutcomes(d, first, today.minusDays(1), runCatching { DayLog.read(ctx) }.getOrDefault(emptyMap()))
        val names = { id: String -> d.client(id)?.name ?: id }
        val cancels = JSONArray().apply {
            days.filter { it.lost.isNotEmpty() }.takeLast(120).forEach {
                put(JSONObject().put("date", it.date.toString()).put("planned", it.planned).put("held", it.held)
                    .put("missed", JSONArray(it.lost.map(names))).put("avalanche", it.avalanche))
            }
        }
        val quits = JSONArray().apply {
            stops(d, today).forEach { put(JSONObject().put("client", it.client.name).put("lastVisit", it.lastVisit.toString()).put("sessions", it.sessions)) }
        }
        Spending.load(ctx)
        fun spendJson(l: List<com.rifat.trainercount.logic.Spend>) = JSONArray().apply {
            l.sortedByDescending { it.time }.take(500).forEach {
                put(JSONObject().put("time", it.time).put("amount", it.amount).put("currency", it.currency)
                    .put("merchant", it.merchant).put("category", it.category).put("kind", it.kind.name))
            }
        }
        // Выводы и переводы своих денег отдельно: это не траты.
        val all = Spending.list.value
        val spends = spendJson(com.rifat.trainercount.logic.realSpends(all))
        val transfers = spendJson(all.filter { it.isTransfer })
        val paid = JSONArray().apply {
            income.let { arr ->
                for (i in 0 until arr.length()) {
                    val from = LocalDate.parse(arr.getJSONObject(i).getString("month"))
                    put(JSONObject().put("month", from.toString()).put("money", com.rifat.trainercount.logic.paymentsBetween(d, from, from.plusMonths(1))))
                }
            }
        }
        return JSONObject()
            .put("app", "Тренировки")
            .put("at", now)
            .put("today", dayText(d, today, now, true, "Сегодня"))
            .put("tomorrow", dayText(d, today.plusDays(1), now, true, "Завтра"))
            .put("incomeByMonth", income)
            .put("cancelDays", cancels)
            .put("quitClients", quits)
            .put("spends", spends)
            .put("transfers", transfers)
            .put("paidByMonth", paid)
            .put("data", data)
    }

    /** Отправить снимок и выполнить новые команды менеджера. Возвращает итог для настроек. */
    @Synchronized
    fun sync(ctx: Context): String {
        Store.init(ctx)
        if (!on(ctx)) return "не подключено"
        var done = 0
        try {
            call(ctx, "POST", "push", snapshot(ctx))
            val q = JSONArray(call(ctx, "GET", "commands", query = "&status=new"))
            for (i in 0 until q.length()) {
                val c = q.getJSONObject(i)
                val text = c.optString("text")
                val (ok, result) = runCommand(ctx, text)
                call(ctx, "POST", "done", JSONObject().put("id", c.optString("id")).put("ok", ok).put("result", result))
                Diag.add(ctx, "Менеджер: «${text.take(60)}» → ${result.lineSequence().firstOrNull().orEmpty().take(80)}")
                done++
            }
            if (done > 0) call(ctx, "POST", "push", snapshot(ctx))
            val st = "✓ ${com.rifat.trainercount.logic.fTime(System.currentTimeMillis())}: данные отправлены" + if (done > 0) ", команд выполнено: $done" else ""
            prefs(ctx).edit().putString("status", st).apply()
            return st
        } catch (e: Exception) {
            val st = "✗ ${com.rifat.trainercount.logic.fTime(System.currentTimeMillis())}: ${e.message}"
            if (status(ctx) != st) Diag.add(ctx, "✗ Менеджер: ${e.message}")
            prefs(ctx).edit().putString("status", st).apply()
            return st
        }
    }

    /** Команда обычными словами, как помощнику в приложении. Изменения выполняются сразу (менеджер = вы). */
    private fun runCommand(ctx: Context, text: String): Pair<Boolean, String> {
        val p = Assistant.think(ctx, text, emptyList(), "команда от менеджера") ?: return false to "ИИ не ответил: проверьте ключ Gemini и интернет"
        if (!p.plan.hasChanges) return true to p.plan.text()
        val (_, done) = Assistant.apply(ctx, p)
        return true to (listOf(p.plan.reply, done).filter { it.isNotBlank() }.joinToString("\n"))
    }
}

class HubWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        Hub.sync(applicationContext)
        return Result.success()
    }
}
