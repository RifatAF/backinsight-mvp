package com.rifat.trainercount.geo

import android.content.Context
import com.rifat.trainercount.logic.Spend
import com.rifat.trainercount.logic.STABLE_COINS
import com.rifat.trainercount.logic.SpendKind
import com.rifat.trainercount.logic.TRANSFER_CAT
import com.rifat.trainercount.logic.cardAmount
import com.rifat.trainercount.logic.categoryOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Расходы: покупки по карте Bybit и выводы с Bybit. Тем же ключом «только чтение», что и оплаты.
 * Хранятся в отдельном файле телефона и в выгрузку данных не попадают.
 */
object Spending {
    private const val DAY = 24 * 3600_000L
    private const val HISTORY_DAYS = 365L
    private val STABLE = STABLE_COINS
    /**
     * Версия подсчёта. 2: карта считается по реально списанной крипте без двойной комиссии в песо,
     * загружаются все страницы операций. При смене версии траты Bybit загружаются заново за год.
     */
    private const val VERSION = 2

    private val _list = MutableStateFlow<List<Spend>>(emptyList())
    val list: StateFlow<List<Spend>> = _list
    private val _status = MutableStateFlow("")
    val status: StateFlow<String> = _status
    @Volatile private var loaded = false

    private fun file(ctx: Context) = File(ctx.filesDir, "spend.json")
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("spend", Context.MODE_PRIVATE)

    @Synchronized
    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        _status.value = prefs(ctx).getString("status", "").orEmpty()
        val arr = runCatching { JSONArray(file(ctx).readText()) }.getOrNull()
        _list.value = if (arr == null) emptyList() else (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            Spend(
                o.optString("id"), o.optLong("t"), o.optDouble("a"), o.optString("c"), o.optString("m"),
                runCatching { SpendKind.valueOf(o.optString("k")) }.getOrDefault(SpendKind.CARD), o.optString("cat"),
            )
        }
        // Старый подсчёт завышал карту и терял операции: забываем траты Bybit, ручные оставляем, загрузим заново.
        if (prefs(ctx).getInt("ver", 0) < VERSION) forgetBybit(ctx)
    }

    @Synchronized
    private fun forgetBybit(ctx: Context) {
        save(ctx, _list.value.filter { it.kind == SpendKind.MANUAL })
        prefs(ctx).edit().putLong("at", 0).putInt("ver", VERSION).apply()
        setStatus(ctx, "")
    }

    /** Пересчитать всё: заново загрузить траты и выводы Bybit за год. Ручные расходы и выбранные категории сохраняются. */
    fun reload(ctx: Context): String {
        load(ctx)
        forgetBybit(ctx)
        return sync(ctx)
    }

    @Synchronized
    private fun save(ctx: Context, l: List<Spend>) {
        val arr = JSONArray()
        l.sortedBy { it.time }.forEach {
            arr.put(JSONObject().put("id", it.id).put("t", it.time).put("a", it.amount).put("c", it.currency)
                .put("m", it.merchant).put("k", it.kind.name).put("cat", it.category))
        }
        file(ctx).writeText(arr.toString())
        _list.value = l
    }

    /** Расход вручную (наличные, перевод с другой карты). */
    fun addManual(ctx: Context, amount: Double, category: String, note: String, time: Long) {
        load(ctx)
        save(ctx, _list.value + Spend("man:" + com.rifat.trainercount.logic.newId(), time, amount, "USD", note.ifBlank { category }, SpendKind.MANUAL, category))
    }

    fun remove(ctx: Context, id: String) {
        load(ctx)
        save(ctx, _list.value.filterNot { it.id == id })
    }

    /** Поменять категорию траты (и всех трат у того же продавца). */
    fun recategorize(ctx: Context, s: Spend, category: String) {
        load(ctx)
        save(ctx, _list.value.map { if (it.id == s.id || (s.kind != SpendKind.MANUAL && it.merchant == s.merchant)) it.copy(category = category) else it })
        prefs(ctx).edit().putString("cat:" + s.merchant, category).apply()
    }

    fun syncIfDue(ctx: Context) {
        load(ctx)
        if (System.currentTimeMillis() - prefs(ctx).getLong("at", 0) > 6 * 3600_000L) sync(ctx)
    }

    /** Подтянуть новые траты. Первый раз за год, дальше с последней проверки (с запасом 5 дней). */
    fun sync(ctx: Context): String {
        load(ctx)
        val key = Bybit.key(ctx)
        val secret = Bybit.secret(ctx)
        if (key.isBlank() || secret.isBlank()) return "Bybit не подключён".also { setStatus(ctx, it) }
        val now = System.currentTimeMillis()
        val last = prefs(ctx).getLong("at", 0)
        val from = if (last == 0L) now - HISTORY_DAYS * DAY else last - 5 * DAY
        val got = mutableListOf<Spend>()
        val problems = mutableListOf<String>()
        runCatching { got += card(key, secret, from, now) }.onFailure { problems += "карта: ${it.message}" }
        runCatching { got += withdrawals(key, secret, from, now) }.onFailure { problems += "выводы: ${it.message}" }
        val byId = _list.value.associateBy { it.id }.toMutableMap()
        val p = prefs(ctx)
        got.forEach { g -> byId[g.id] = p.getString("cat:" + g.merchant, null)?.let { g.copy(category = it) } ?: g }
        save(ctx, byId.values.toList())
        // Хотя бы одно получилось: следующий раз с этого места.
        if (problems.size < 2) prefs(ctx).edit().putLong("at", now).apply()
        val text = com.rifat.trainercount.logic.fTime(now) + ": " +
            (if (problems.isEmpty()) "✓ трат загружено: ${got.size}" else "✗ " + problems.joinToString("; "))
        if (problems.isNotEmpty()) Diag.add(ctx, "✗ Bybit расходы: " + problems.joinToString("; "))
        setStatus(ctx, text)
        return text
    }

    private fun setStatus(ctx: Context, s: String) {
        _status.value = s
        prefs(ctx).edit().putString("status", s).apply()
    }

    private fun windows(from: Long, to: Long): List<Pair<Long, Long>> {
        val out = mutableListOf<Pair<Long, Long>>()
        var a = from
        while (a < to) {
            val b = minOf(to, a + 29 * DAY)
            out += a to b
            a = b
        }
        return out
    }

    /** Операции по карте: списания, снятие наличных, комиссии минус возвраты. */
    private fun card(key: String, secret: String, from: Long, to: Long): List<Spend> {
        val financial = cardQuery(key, secret, from, to, "SIDE_QUERY_FINANCIAL_ALL")
        val rows = financial.ifEmpty { cardQuery(key, secret, from, to, "SIDE_QUERY_AUTH_ALL") }
        val out = mutableListOf<Spend>()
        for (o in rows) {
            // 2: отклонено, 3: отменено (reversal): денег не списали.
            if (o.optString("tradeStatus") in setOf("2", "3") || o.optString("status") == "2") continue
            val side = o.optString("side").toIntOrNull() ?: continue
            val sign = when (side) {
                3, 7, 12, 13 -> 1.0
                1 -> if (financial.isEmpty() && o.optString("tradeStatus") == "1") 1.0 else continue
                4, 5, 6 -> -1.0
                2 -> if (financial.isEmpty()) -1.0 else continue
                else -> continue
            }
            // Комиссии уже внутри списанной суммы и бывают в песо: отдельно не прибавляем.
            val (amt, cur) = cardAmount { o.optString(it) } ?: continue
            val cash = side == 13 || o.optString("mccCode") in setOf("6010", "6011")
            out += Spend(
                id = "card:" + o.optString("txnId").ifBlank { o.optString("orderNo") } + ":" + side,
                time = o.optLong("txnCreate"),
                amount = sign * amt,
                currency = cur,
                merchant = o.optString("merchName").trim().ifBlank { if (cash) "Банкомат" else "Карта" },
                kind = if (cash) SpendKind.CASH else SpendKind.CARD,
                category = if (cash) "Наличные" else if (side == 12) "Комиссии" else categoryOf(o.optString("mccCode"), o.optString("merchCategoryDesc")),
            )
        }
        return out
    }

    private fun cardQuery(key: String, secret: String, from: Long, to: Long, type: String): List<JSONObject> {
        val out = mutableListOf<JSONObject>()
        for ((a, b) in windows(from, to)) {
            var page = 1
            var got = 0
            while (page <= 50) {
                // Числа строкой: иначе Bybit отдаёт по 10 операций, и раньше всё после первых 10 за окно терялось.
                val r = Bybit.post(
                    key, secret, "/v5/card/transaction/query-asset-records",
                    JSONObject().put("type", type).put("createBeginTime", a).put("createEndTime", b).put("limit", "100").put("page", page.toString()),
                )
                val data = r.optJSONArray("data") ?: JSONArray()
                for (i in 0 until data.length()) data.optJSONObject(i)?.let { out += it }
                got += data.length()
                val total = r.optString("totalCount").toIntOrNull() ?: 0
                if (data.length() == 0 || got >= total) break
                page++
                Thread.sleep(300)
            }
        }
        return out
    }

    /**
     * Выводы с Bybit (по сети и на другой UID), только в $-монетах. В расходы не входят: обычно это перевод своих денег.
     * Если вывод был оплатой (аренда и т. п.), поменяйте ему категорию: тогда он считается расходом.
     */
    private fun withdrawals(key: String, secret: String, from: Long, to: Long): List<Spend> {
        val out = mutableListOf<Spend>()
        for ((a, b) in windows(from, to)) {
            var cursor = ""
            var n = 0
            while (n++ < 10) {
                val q = "withdrawType=2&limit=50&startTime=$a&endTime=$b" +
                    if (cursor.isNotEmpty()) "&cursor=" + java.net.URLEncoder.encode(cursor, "UTF-8") else ""
                val r = Bybit.get(key, secret, "/v5/asset/withdraw/query-record", q)
                val rows = r.optJSONArray("rows") ?: JSONArray()
                for (i in 0 until rows.length()) {
                    val x = rows.getJSONObject(i)
                    val coin = x.optString("coin").uppercase()
                    val st = x.optString("status").lowercase()
                    if (coin !in STABLE || st.contains("fail") || st.contains("cancel") || st.contains("reject")) continue
                    val amt = (x.optString("amount").toDoubleOrNull() ?: 0.0) + (x.optString("withdrawFee").toDoubleOrNull() ?: 0.0)
                    val internal = x.optInt("withdrawType") == 1
                    out += Spend(
                        id = "wd:" + x.optString("withdrawId"),
                        time = x.optString("createTime").toLongOrNull() ?: a,
                        amount = amt, currency = coin,
                        merchant = (if (internal) "Перевод на UID " else "Вывод на ") + x.optString("toAddress").takeLast(8),
                        kind = SpendKind.WITHDRAW, category = TRANSFER_CAT,
                    )
                }
                cursor = r.optString("nextPageCursor")
                if (cursor.isEmpty() || rows.length() == 0) break
            }
        }
        return out
    }
}
