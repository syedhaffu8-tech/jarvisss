
package com.jarvis.assistant

import android.content.Context

class MemoryManager(context: Context) {

    private val preferences = context.getSharedPreferences(
        "jarvis_memory",
        Context.MODE_PRIVATE
    )

    fun save(key: String, value: String) {
        preferences.edit()
            .putString(key.lowercase().trim(), value)
            .apply()
    }

    fun get(key: String): String? {
        return preferences.getString(
            key.lowercase().trim(),
            null
        )
    }

    fun delete(key: String) {
        preferences.edit()
            .remove(key.lowercase().trim())
            .apply()
    }

    fun saveConversation(message: String) {
        val oldHistory = get("conversation_history") ?: ""
        val updatedHistory = (oldHistory + "\n" + message)
            .takeLast(5000)

        save("conversation_history", updatedHistory)
    }

    fun getConversation(): String {
        return get("conversation_history") ?: ""
    }

    fun clearConversation() {
        delete("conversation_history")
    }
}
