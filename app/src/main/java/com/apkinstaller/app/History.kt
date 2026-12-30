package com.apkinstaller.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** The last installs, newest first; kept on the phone only. */
object History {
    class Item(val label: String, val pkg: String, val version: String, val type: String, val time: Long, val error: String?)

    private const val MAX = 100
    private fun prefs(c: Context) = c.getSharedPreferences("history", Context.MODE_PRIVATE)

    @Synchronized fun all(c: Context): List<Item> = try {
        val a = JSONArray(prefs(c).getString("items", "[]"))
        (0 until a.length()).map { a.getJSONObject(it) }.map {
            Item(it.getString("label"), it.getString("pkg"), it.getString("version"), it.getString("type"),
                it.getLong("time"), it.optString("error").ifEmpty { null })
        }
    } catch (_: Exception) { emptyList() }

    @Synchronized fun add(c: Context, item: Item) {
        val a = JSONArray()
        (listOf(item) + all(c)).take(MAX).forEach {
            a.put(JSONObject().put("label", it.label).put("pkg", it.pkg).put("version", it.version)
                .put("type", it.type).put("time", it.time).put("error", it.error.orEmpty()))
        }
        prefs(c).edit().putString("items", a.toString()).apply()
    }

    @Synchronized fun clear(c: Context) = prefs(c).edit().clear().apply()
}
