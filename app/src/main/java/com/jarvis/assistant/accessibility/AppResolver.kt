package com.jarvis.assistant.accessibility

import android.content.Context
import android.content.Intent
import java.util.Locale

data class ResolvedApp(val packageName: String, val label: String)

interface AppLookup {
    fun resolve(spokenName: String): ResolvedApp?
}

class AppResolver(context: Context) : AppLookup {
    private val pm = context.applicationContext.packageManager

    override fun resolve(spokenName: String): ResolvedApp? {
        val query = normalize(spokenName)
        if (query.isEmpty()) return null

        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val activities = try {
            pm.queryIntentActivities(launcherIntent, 0)
        } catch (_: Throwable) {
            return null
        }

        val queryTokens = query.split(' ').filter { it.isNotEmpty() }.toSet()
        var bestScore = -1
        var bestLabelLen = Int.MAX_VALUE
        var bestApp: ResolvedApp? = null

        for (resolveInfo in activities) {
            val pkg = resolveInfo.activityInfo?.packageName ?: continue
            val rawLabel = try {
                resolveInfo.loadLabel(pm)?.toString()
            } catch (_: Throwable) {
                null
            } ?: continue

            val normLabel = normalize(rawLabel)
            if (normLabel.isEmpty()) continue

            val rank = when {
                normLabel == query -> 5
                normLabel.startsWith(query) -> 4
                normLabel.contains(query) -> 3
                query.contains(normLabel) -> 2
                tokenOverlapRatio(queryTokens, normLabel) >= 0.6f -> 1
                else -> 0
            }

            if (rank > 0) {
                val len = normLabel.length
                if (rank > bestScore || (rank == bestScore && len < bestLabelLen)) {
                    bestScore = rank
                    bestLabelLen = len
                    bestApp = ResolvedApp(pkg, rawLabel)
                }
            }
        }
        return bestApp
    }

    private fun tokenOverlapRatio(queryTokens: Set<String>, normLabel: String): Float {
        if (queryTokens.isEmpty()) return 0f
        val labelTokens = normLabel.split(' ').filter { it.isNotEmpty() }.toSet()
        if (labelTokens.isEmpty()) return 0f
        val matches = queryTokens.count { it in labelTokens }
        return matches.toFloat() / maxOf(queryTokens.size, labelTokens.size).toFloat()
    }

    private fun normalize(input: String): String {
        return input.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
