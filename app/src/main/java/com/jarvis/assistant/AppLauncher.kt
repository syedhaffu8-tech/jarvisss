
package com.jarvis.assistant

import android.content.Context
import android.content.Intent
import android.util.Log
import java.util.Locale

object AppLauncher {

    private const val TAG = "AppLauncher"

    private val aliases = mapOf(
        "youtube" to "com.google.android.youtube",
        "whatsapp" to "com.whatsapp",
        "instagram" to "com.instagram.android",
        "facebook" to "com.facebook.katana",
        "bgmi" to "com.pubg.imobile",
        "pubg" to "com.pubg.imobile",
        "pubg mobile" to "com.pubg.imobile",
        "battlegrounds" to "com.pubg.imobile",
        "chrome" to "com.android.chrome",
        "play store" to "com.android.vending",
        "google maps" to "com.google.android.apps.maps",
        "gmail" to "com.google.android.gm",
        "free fire" to "com.dts.freefireth",
        "free fire max" to "com.dts.freefiremax"
    )

    fun launch(context: Context, spokenCommand: String): String? {
        val command = spokenCommand.lowercase(Locale.ROOT)
            .replace("please", "")
            .replace("open", "")
            .replace("launch", "")
            .replace("start", "")
            .replace("khol do", "")
            .replace("kholo", "")
            .replace("khol", "")
            .replace("chalao", "")
            .trim()

        if (command.isBlank()) {
            Log.e(TAG, "App name is empty")
            return null
        }

        val packageName = aliases.entries
            .sortedByDescending { it.key.length }
            .firstOrNull { command.contains(it.key) }
            ?.value

        if (packageName == null) {
            Log.e(TAG, "No matching app: $command")
            return null
        }

        return launchPackage(context, packageName)
    }

    private fun launchPackage(
        context: Context,
        packageName: String
    ): String? {
        return try {
            val intent = context.packageManager
                .getLaunchIntentForPackage(packageName)

            if (intent == null) {
                Log.e(TAG, "No launch intent for: $packageName")
                return null
            }

            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)

            Log.i(TAG, "Launch requested: $packageName")
            packageName

        } catch (e: Exception) {
            Log.e(TAG, "Launch failed: $packageName", e)
            null
        }
    }
}
