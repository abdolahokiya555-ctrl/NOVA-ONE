package com.novaone.agent

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

data class InstalledApp(
    val label: String,
    val packageName: String
)

/** Reads only apps that expose a normal launcher activity. */
object InstalledAppCatalog {
    fun list(context: Context): List<InstalledApp> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val pm = context.packageManager
        val resolved = if (Build.VERSION.SDK_INT >= 33) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }
        return resolved.mapNotNull { info ->
            val packageName = info.activityInfo?.packageName ?: return@mapNotNull null
            val label = info.loadLabel(pm)?.toString()?.trim().orEmpty()
            if (label.isBlank()) null else InstalledApp(label, packageName)
        }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    fun find(context: Context, query: String): List<InstalledApp> {
        val needle = normalize(query)
        if (needle.isBlank()) return emptyList()
        val apps = list(context)
        val exact = apps.filter { normalize(it.label) == needle }
        if (exact.isNotEmpty()) return exact
        return apps.filter {
            val label = normalize(it.label)
            label.contains(needle) || needle.contains(label)
        }
    }

    private fun normalize(value: String): String =
        value.lowercase()
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
}
