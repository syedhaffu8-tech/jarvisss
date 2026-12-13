
package com.jarvis.assistant

import android.content.Context
import android.content.Intent
import java.util.Locale

object AppLauncher {

    private val aliases = mapOf(
        "youtube" to "com.google.android.youtube",
        "whatsapp" to "com.whatsapp",
        "instagram" to "com.instagram.android",
        "facebook" to "com.facebook.katana",
        "bgmi" to "com.pubg.imobile",
        "pubg" to "com.pubg.imobile",
        "pubg mobile" to "com.pubg.imobile",
        "battlegrounds" to "com.pubg.imobile",
        "battlegrounds mobile india" to "com.pubg.imobile",
        "chrome" to "com.android.chrome",
        "play store" to "com.android.vending",
        "google maps" to "com.google.android.apps.maps",
        "gmail" to "com.google.android.gm",
        "free fire" to "com.dts.freefireth",
        "free fire max" to "com.dts.freefiremax"
    )

    fun launch(
        context: Context,
        spokenCommand: String
    ): String? {

        val command = spokenCommand
            .lowercase(Locale.ROOT)
            .replace("please", "")
            .replace("open", "")
            .replace("launch", "")
            .replace("start", "")
            .replace("khol do", "")
            .replace("kholo", "")
            .replace("khol", "")
            .replace("chalao", "")
            .trim()

        val packageName = aliases.entries
            .sortedByDescending { it.key.length }
            .firstOrNull { command.contains(it.key) }
            ?.value

        if (packageName != null) {
            return launchPackage(context, packageName)
        }

        val apps = context.packageManager
            .getInstalledApplications(0)

        val match = apps.firstOrNull { app ->
            val label = context.packageManager
                .getApplicationLabel(app)
                .toString()
                .lowercase(Locale.ROOT)

            label.isNotBlank() &&
                (command.contains(label) || label.contains(command))
        } ?: return null

        return launchPackage(context, match.packageName)
    }

    private fun launchPackage(
        context: Context,
        packageName: String
    ): String? {

        val intent = context.packageManager
            .getLaunchIntentForPackage(packageName)
            ?: return null

        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        return try {
            context.startActivity(intent)
            context.packageManager
                .getApplicationLabel(
                    context.packageManager
                        .getApplicationInfo(packageName, 0)
                ).toString()
        } catch (_: Exception) {
            null
        }
    }
}
