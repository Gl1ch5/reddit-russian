package ru.reddit.russian

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

class RedditBridge(
    private val context: Context,
    private val webView: WebView,
    private val prefs: Prefs,
    private val db: CacheDb,
    private val translator: TranslatorEngine,
    private val onStatusChange: (String) -> Unit,
    private val onCacheUpdated: () -> Unit
) {
    private val executor = Executors.newFixedThreadPool(3)
    private val mainHandler = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun translateBatch(reqId: String, jsonTexts: String) {
        executor.execute {
            try {
                mainHandler.post { onStatusChange("Перевод...") }
                val arr = JSONArray(jsonTexts)
                val inputs = List(arr.length()) { i -> arr.optString(i, "") }
                val translated = translator.translateBatch(inputs)
                val outArr = JSONArray()
                for (t in translated) outArr.put(t)

                val escapedJson = JSONObject.quote(outArr.toString())
                val escapedReqId = JSONObject.quote(reqId)
                mainHandler.post {
                    webView.evaluateJavascript(
                        "window.__rrOnTranslated && window.__rrOnTranslated($escapedReqId, $escapedJson);",
                        null
                    )
                    onStatusChange("Переведено")
                }
            } catch (_: Exception) {
                mainHandler.post { onStatusChange("") }
            }
        }
    }

    @JavascriptInterface
    fun cachePosts(jsonPosts: String) {
        if (!prefs.autoCachePosts) return
        executor.execute {
            try {
                val arr = JSONArray(jsonPosts)
                val now = System.currentTimeMillis()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "").trim()
                    val title = obj.optString("title", "").trim()
                    if (id.isEmpty() || title.isEmpty()) continue

                    val commentsArr = obj.optJSONArray("comments")
                    val commentsJson = if (commentsArr != null && commentsArr.length() > 0) {
                        commentsArr.toString()
                    } else ""

                    val post = CachedPost(
                        id = id,
                        subreddit = obj.optString("subreddit", "r/reddit"),
                        author = obj.optString("author", ""),
                        title = title,
                        titleRu = obj.optString("titleRu", ""),
                        body = obj.optString("body", ""),
                        bodyRu = obj.optString("bodyRu", ""),
                        score = obj.optString("score", "0"),
                        numComments = obj.optString("numComments", "0"),
                        url = obj.optString("url", ""),
                        permalink = obj.optString("permalink", ""),
                        commentsJson = commentsJson,
                        updatedAt = now
                    )
                    db.upsertPost(post)
                }
                mainHandler.post { onCacheUpdated() }
            } catch (_: Exception) {
            }
        }
    }

    @JavascriptInterface
    fun openSettings() {
        mainHandler.post {
            context.startActivity(Intent(context, SettingsActivity::class.java))
        }
    }

    @JavascriptInterface
    fun openOfflineCache() {
        mainHandler.post {
            context.startActivity(Intent(context, OfflineActivity::class.java))
        }
    }

    @JavascriptInterface
    fun toggleGlobalTranslate(): Boolean {
        val next = !prefs.translateEnabled
        prefs.translateEnabled = next
        return next
    }

    @JavascriptInterface
    fun getCachedCount(): Int {
        return db.getPostCount()
    }

    fun shutdown() {
        executor.shutdownNow()
    }
}
