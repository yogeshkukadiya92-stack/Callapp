package com.callflow.app.data.session

import android.content.Context
import org.json.JSONArray

/**
 * Extra call-note fields (e.g. Turnover, Team size) that each salesperson sets up
 * for themselves. The list is stored per signed-in account, so other salespeople
 * on this or any other phone never see it.
 */
class CustomNoteFieldStore(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("callflow_custom_note_fields", Context.MODE_PRIVATE)
    private val owner: String
        get() = app.getSharedPreferences("callflow_data_owner", Context.MODE_PRIVATE).getString("owner", null) ?: "default"

    fun fields(): List<String> {
        val raw = prefs.getString("fields:$owner", null) ?: return DEFAULT_FIELDS
        return runCatching { JSONArray(raw).let { array -> (0 until array.length()).map(array::getString) } }.getOrDefault(DEFAULT_FIELDS)
    }

    fun save(fields: List<String>) {
        val clean = fields.map(String::trim).filter(String::isNotBlank).distinctBy(String::lowercase).take(MAX_FIELDS)
        prefs.edit().putString("fields:$owner", JSONArray(clean).toString()).apply()
    }

    companion object {
        const val MAX_FIELDS = 10
        val DEFAULT_FIELDS = listOf("Turnover", "Team size", "Business type", "Location")
    }
}

/** Puts filled-in field values ahead of the free-text note, one per line. */
internal fun combineNoteWithFields(note: String, values: Map<String, String>): String {
    val lines = values.filterValues(String::isNotBlank).map { (field, value) -> "$field: ${value.trim()}" }
    return (lines + note.trim()).filter(String::isNotBlank).joinToString("\n")
}
