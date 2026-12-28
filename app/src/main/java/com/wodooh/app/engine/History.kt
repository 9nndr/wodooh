package com.wodooh.app.engine

import android.content.Context
import android.net.Uri

object History {
    private const val PREF = "wodooh"
    private const val KEY = "recent"
    private const val LIMIT = 30

    fun load(context: Context): List<Uri> {
        val raw = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, "") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.split("\n").filter { it.isNotBlank() }.mapNotNull { runCatching { Uri.parse(it) }.getOrNull() }
    }

    fun add(context: Context, uri: Uri) {
        val current = load(context).toMutableList()
        current.removeAll { it.toString() == uri.toString() }
        current.add(0, uri)
        while (current.size > LIMIT) current.removeAt(current.size - 1)
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString(KEY, current.joinToString("\n") { it.toString() })
            .apply()
    }

    fun remove(context: Context, uri: Uri) {
        val current = load(context).filter { it.toString() != uri.toString() }
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString(KEY, current.joinToString("\n") { it.toString() })
            .apply()
    }
}
