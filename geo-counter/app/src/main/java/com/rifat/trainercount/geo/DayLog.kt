package com.rifat.trainercount.geo

import android.content.Context
import com.rifat.trainercount.data.Store
import com.rifat.trainercount.logic.occurrences
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

/**
 * Фоновая статистика отмен: кто стоял в расписании на каждый день. Копится при каждом обновлении
 * расписания на две недели вперёд (объединением), поэтому отменённое заранее занятие тоже остаётся в снимке.
 */
object DayLog {
    private fun file(ctx: Context) = File(ctx.filesDir, "daylog.json")

    @Synchronized
    fun read(ctx: Context): Map<Long, Set<String>> {
        val o = runCatching { JSONObject(file(ctx).readText()) }.getOrNull() ?: return emptyMap()
        return o.keys().asSequence().associate { k -> k.toLong() to o.getString(k).split(',').filter { it.isNotBlank() }.toSet() }
    }

    @Synchronized
    fun record(ctx: Context) {
        val d = Store.data.value
        val m = read(ctx).toMutableMap()
        val today = LocalDate.now()
        var changed = false
        for (i in 0..13) {
            val date = today.plusDays(i.toLong())
            val ids = occurrences(d, date).map { it.clientId }.toSet()
            val day = date.toEpochDay()
            val old = m[day].orEmpty()
            if (!old.containsAll(ids)) { m[day] = old + ids; changed = true }
        }
        if (!changed) return
        val o = JSONObject()
        m.filterKeys { it >= today.minusYears(3).toEpochDay() }.forEach { (k, v) -> o.put(k.toString(), v.joinToString(",")) }
        file(ctx).writeText(o.toString())
    }
}
