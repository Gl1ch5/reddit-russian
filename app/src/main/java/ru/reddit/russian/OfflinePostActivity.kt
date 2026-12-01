package ru.reddit.russian

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray

class OfflinePostActivity : AppCompatActivity() {

    private var showRussian = true
    private lateinit var post: CachedPost

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_offline_post)
        applySystemBarInsets(findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0))

        val postId = intent.getStringExtra("post_id") ?: ""
        val db = CacheDb(this)
        val loaded = db.getPostById(postId)
        if (loaded == null) {
            finish()
            return
        }
        post = loaded

        findViewById<TextView>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<TextView>(R.id.txtHeaderSub).text = post.subreddit
        findViewById<TextView>(R.id.txtAuthor).text =
            "u/${post.author.ifBlank { "unknown" }} • ↑ ${post.score} • 💬 ${post.numComments}"

        val btnToggleLang = findViewById<TextView>(R.id.btnToggleLang)
        btnToggleLang.setOnClickListener {
            showRussian = !showRussian
            btnToggleLang.text = if (showRussian) "RU" else "ORIG"
            renderContent()
        }

        findViewById<Button>(R.id.btnOpenInWeb).setOnClickListener {
            val target = when {
                post.permalink.startsWith("http") -> post.permalink
                post.permalink.startsWith("/") -> "https://www.reddit.com${post.permalink}"
                post.url.startsWith("http") -> post.url
                else -> "https://www.reddit.com/"
            }
            val i = Intent(this, MainActivity::class.java).apply {
                data = Uri.parse(target)
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            startActivity(i)
            finish()
        }

        renderContent()
    }

    private fun renderContent() {
        val txtTitle = findViewById<TextView>(R.id.txtTitle)
        val txtBody = findViewById<TextView>(R.id.txtBody)
        val container = findViewById<LinearLayout>(R.id.commentsContainer)
        val txtCommentsHeader = findViewById<TextView>(R.id.txtCommentsHeader)

        txtTitle.text = if (showRussian && post.titleRu.isNotBlank()) post.titleRu else post.title

        val bodyText = if (showRussian && post.bodyRu.isNotBlank()) post.bodyRu else post.body
        if (bodyText.isNotBlank()) {
            txtBody.visibility = View.VISIBLE
            txtBody.text = bodyText
        } else {
            txtBody.visibility = View.GONE
        }

        container.removeAllViews()
        if (post.commentsJson.isNotBlank()) {
            try {
                val arr = JSONArray(post.commentsJson)
                txtCommentsHeader.text = "Комментарии (${arr.length()})"
                for (i in 0 until arr.length()) {
                    val c = arr.optJSONObject(i) ?: continue
                    val author = c.optString("author", "user")
                    val orig = c.optString("text", "")
                    val ru = c.optString("textRu", "")
                    val text = if (showRussian && ru.isNotBlank()) ru else orig
                    if (text.isBlank()) continue

                    val card = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setBackgroundResource(R.drawable.bg_card)
                        setPadding(24, 18, 24, 18)
                        val lp = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        )
                        lp.bottomMargin = 14
                        layoutParams = lp
                    }
                    val tvAuthor = TextView(this).apply {
                        this.text = "u/$author"
                        setTextColor(getColor(R.color.reddit_orange))
                        textSize = 12f
                    }
                    val tvBody = TextView(this).apply {
                        this.text = text
                        setTextColor(getColor(R.color.text_primary))
                        textSize = 13.5f
                        setPadding(0, 6, 0, 0)
                        setTextIsSelectable(true)
                    }
                    card.addView(tvAuthor)
                    card.addView(tvBody)
                    container.addView(card)
                }
            } catch (_: Exception) {
                txtCommentsHeader.text = "Комментарии (нет в кэше)"
            }
        } else {
            txtCommentsHeader.text = "Комментарии (откройте пост онлайн для кэширования)"
        }
    }
}
