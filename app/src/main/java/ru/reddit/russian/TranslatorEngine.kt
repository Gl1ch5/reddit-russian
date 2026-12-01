package ru.reddit.russian

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.regex.Pattern

class TranslatorEngine(
    private val prefs: Prefs,
    private val db: CacheDb
) {
    private val lingvaHosts = listOf(
        "https://lingva.ml",
        "https://lingva.lunar.icu",
        "https://translate.plausibility.cloud"
    )

    private data class ProtectedText(
        val masked: String,
        val tokens: List<String>
    )

    private fun protectExclusions(text: String): ProtectedText {
        val tokens = mutableListOf<String>()
        var result = text

        fun replaceWithPattern(regex: Regex) {
            result = regex.replace(result) { match ->
                val idx = tokens.size
                tokens.add(match.value)
                "⟦$idx⟧"
            }
        }

        if (prefs.skipUrls) {
            replaceWithPattern(Regex("""https?://[^\s<>"')\]]+""", RegexOption.IGNORE_CASE))
        }
        if (prefs.skipSubreddits) {
            replaceWithPattern(Regex("""(?<![A-Za-z0-9_])/?r/[A-Za-z0-9_]{2,32}"""))
        }
        if (prefs.skipUsernames) {
            replaceWithPattern(Regex("""(?<![A-Za-z0-9_])/?u/[A-Za-z0-9_-]{2,32}"""))
        }

        val customWords = prefs.getCustomExclusionList()
        if (customWords.isNotEmpty()) {
            // Sort longest first so multi-word phrases match before single words
            val sorted = customWords.sortedByDescending { it.length }
            for (word in sorted) {
                val escaped = Pattern.quote(word)
                val regex = Regex("""(?<![A-Za-zА-Яа-я0-9_])$escaped(?![A-Za-zА-Яа-я0-9_])""", RegexOption.IGNORE_CASE)
                replaceWithPattern(regex)
            }
        }

        if (prefs.skipQuoted) {
            replaceWithPattern(Regex(""""[^"\n]{1,40}""""))
        }
        if (prefs.skipAcronyms) {
            replaceWithPattern(Regex("""\b[A-Z]{2,8}\b"""))
        }

        return ProtectedText(result, tokens)
    }

    private fun restoreExclusions(translated: String, tokens: List<String>): String {
        if (tokens.isEmpty()) return translated
        return Regex("""⟦\s*(\d+)\s*⟧""").replace(translated) { m ->
            val idx = m.groupValues[1].toIntOrNull()
            if (idx != null && idx in tokens.indices) tokens[idx] else m.value
        }
    }

    private fun isLikelyRussianOrTarget(text: String, targetLang: String): Boolean {
        if (targetLang !in listOf("ru", "uk", "be")) return false
        var cyrillic = 0
        var latin = 0
        for (ch in text) {
            if (ch in '\u0400'..'\u04FF') cyrillic++
            else if (ch in 'A'..'Z' || ch in 'a'..'z') latin++
        }
        return cyrillic > 0 && cyrillic >= latin * 2
    }

    fun translateSingle(text: String): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.length < 2) return text
        val targetLang = prefs.targetLang
        if (isLikelyRussianOrTarget(trimmed, targetLang)) return text

        // Check SQLite cache
        db.getTranslation(targetLang, trimmed)?.let { return it }

        val protected = protectExclusions(trimmed)
        // If everything was excluded (e.g. just a URL or r/subreddit), return original
        val stripped = protected.masked.replace(Regex("""⟦\d+⟧"""), "").trim()
        if (stripped.isEmpty()) return text

        val rawTranslated = callConfiguredProvider(protected.masked, targetLang) ?: return text
        val restored = restoreExclusions(rawTranslated, protected.tokens)
        db.putTranslation(targetLang, trimmed, restored)
        return restored
    }

    fun translateBatch(items: List<String>): List<String> {
        if (items.isEmpty()) return emptyList()
        val targetLang = prefs.targetLang
        val results = MutableList(items.size) { "" }
        val toTranslateIndices = mutableListOf<Int>()
        val protectedList = mutableListOf<ProtectedText>()

        for (i in items.indices) {
            val orig = items[i]
            val trimmed = orig.trim()
            if (trimmed.length < 2 || isLikelyRussianOrTarget(trimmed, targetLang)) {
                results[i] = orig
                continue
            }
            val cached = db.getTranslation(targetLang, trimmed)
            if (cached != null) {
                results[i] = cached
                continue
            }
            val prot = protectExclusions(trimmed)
            val stripped = prot.masked.replace(Regex("""⟦\d+⟧"""), "").trim()
            if (stripped.isEmpty()) {
                results[i] = orig
                continue
            }
            toTranslateIndices.add(i)
            protectedList.add(prot)
        }

        if (toTranslateIndices.isEmpty()) return results

        // Chunk into batches <= 1600 chars using separator
        val sep = "\n⟪RR_SEP⟫\n"
        var start = 0
        while (start < toTranslateIndices.size) {
            var end = start
            var len = 0
            while (end < toTranslateIndices.size) {
                val itemLen = protectedList[end].masked.length + sep.length
                if (end > start && len + itemLen > 1600) break
                len += itemLen
                end++
            }

            if (end - start == 1) {
                val idx = toTranslateIndices[start]
                val prot = protectedList[start]
                val tr = callConfiguredProvider(prot.masked, targetLang)
                val finalStr = if (tr != null) restoreExclusions(tr, prot.tokens) else items[idx]
                if (tr != null) db.putTranslation(targetLang, items[idx].trim(), finalStr)
                results[idx] = finalStr
            } else {
                val joined = (start until end).joinToString(sep) { protectedList[it].masked }
                val trJoined = callConfiguredProvider(joined, targetLang)
                val parts = trJoined?.split(Regex("""\s*⟪\s*RR_SEP\s*⟫\s*"""))
                if (parts != null && parts.size == (end - start)) {
                    for (k in start until end) {
                        val idx = toTranslateIndices[k]
                        val prot = protectedList[k]
                        val restored = restoreExclusions(parts[k - start].trim(), prot.tokens)
                        db.putTranslation(targetLang, items[idx].trim(), restored)
                        results[idx] = restored
                    }
                } else {
                    // Fallback to individual translation if separator was altered
                    for (k in start until end) {
                        val idx = toTranslateIndices[k]
                        val prot = protectedList[k]
                        val tr = callConfiguredProvider(prot.masked, targetLang)
                        val finalStr = if (tr != null) restoreExclusions(tr, prot.tokens) else items[idx]
                        if (tr != null) db.putTranslation(targetLang, items[idx].trim(), finalStr)
                        results[idx] = finalStr
                    }
                }
            }
            start = end
        }

        return results
    }

    private fun callConfiguredProvider(text: String, targetLang: String): String? {
        return when (prefs.translatorEngine) {
            "google" -> translateGoogleGtx(text, targetLang) ?: translateGoogleClients5(text, targetLang)
            "lingva" -> translateLingva(text, targetLang)
            "mymemory" -> translateMyMemory(text, targetLang)
            else -> {
                // "auto": Google GTX -> Google Clients5 -> Lingva -> MyMemory
                translateGoogleGtx(text, targetLang)
                    ?: translateGoogleClients5(text, targetLang)
                    ?: translateLingva(text, targetLang)
                    ?: translateMyMemory(text, targetLang)
            }
        }
    }

    private fun translateGoogleGtx(text: String, targetLang: String): String? {
        return try {
            val encoded = URLEncoder.encode(text, "UTF-8")
            val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$targetLang&dt=t&q=$encoded"
            val body = httpGet(url) ?: return null
            val arr = JSONArray(body)
            val sentences = arr.optJSONArray(0) ?: return null
            val sb = StringBuilder()
            for (i in 0 until sentences.length()) {
                val seg = sentences.optJSONArray(i)?.optString(0)
                if (!seg.isNullOrEmpty()) sb.append(seg)
            }
            sb.toString().ifBlank { null }
        } catch (_: Exception) {
            null
        }
    }

    private fun translateGoogleClients5(text: String, targetLang: String): String? {
        return try {
            val encoded = URLEncoder.encode(text, "UTF-8")
            val url = "https://clients5.google.com/translate_a/t?client=dict-chrome-ex&sl=auto&tl=$targetLang&q=$encoded"
            val body = httpGet(url) ?: return null
            val trimmed = body.trim()
            if (trimmed.startsWith("[")) {
                val arr = JSONArray(trimmed)
                val first = arr.opt(0)
                when (first) {
                    is String -> first.ifBlank { null }
                    is JSONArray -> first.optString(0).ifBlank { null }
                    else -> null
                }
            } else null
        } catch (_: Exception) {
            null
        }
    }

    private fun translateLingva(text: String, targetLang: String): String? {
        val encoded = try {
            URLEncoder.encode(text, "UTF-8").replace("+", "%20")
        } catch (_: Exception) {
            return null
        }
        for (host in lingvaHosts) {
            try {
                val url = "$host/api/v1/auto/$targetLang/$encoded"
                val body = httpGet(url, timeoutMs = 5000) ?: continue
                val obj = JSONObject(body)
                val tr = obj.optString("translation", "")
                if (tr.isNotBlank()) return tr
            } catch (_: Exception) {
                continue
            }
        }
        return null
    }

    private fun translateMyMemory(text: String, targetLang: String): String? {
        return try {
            if (text.length > 490) return null
            val encoded = URLEncoder.encode(text, "UTF-8")
            val url = "https://api.mymemory.translated.net/get?q=$encoded&langpair=en|$targetLang"
            val body = httpGet(url, timeoutMs = 6000) ?: return null
            val obj = JSONObject(body)
            val resp = obj.optJSONObject("responseData") ?: return null
            val tr = resp.optString("translatedText", "")
            if (tr.isNotBlank() && !tr.contains("MYMEMORY WARNING", ignoreCase = true)) tr else null
        } catch (_: Exception) {
            null
        }
    }

    private fun httpGet(urlStr: String, timeoutMs: Int = 7000): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
            }
            if (conn.responseCode !in 200..299) return null
            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }
}
