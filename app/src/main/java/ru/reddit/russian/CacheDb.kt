package ru.reddit.russian

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.security.MessageDigest

data class CachedPost(
    val id: String,
    val subreddit: String,
    val author: String,
    val title: String,
    val titleRu: String,
    val body: String,
    val bodyRu: String,
    val score: String,
    val numComments: String,
    val url: String,
    val permalink: String,
    val commentsJson: String,
    val updatedAt: Long
)

class CacheDb(context: Context) : SQLiteOpenHelper(context, "reddit_ru_cache.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS translation_cache (
                cache_key TEXT PRIMARY KEY,
                translated TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS cached_posts (
                id TEXT PRIMARY KEY,
                subreddit TEXT,
                author TEXT,
                title TEXT NOT NULL,
                title_ru TEXT,
                body TEXT,
                body_ru TEXT,
                score TEXT,
                num_comments TEXT,
                url TEXT,
                permalink TEXT,
                comments_json TEXT,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_posts_updated ON cached_posts(updated_at DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS translation_cache")
        db.execSQL("DROP TABLE IF EXISTS cached_posts")
        onCreate(db)
    }

    private fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun getTranslation(targetLang: String, text: String): String? {
        val key = sha256("$targetLang|$text")
        readableDatabase.rawQuery(
            "SELECT translated FROM translation_cache WHERE cache_key = ? LIMIT 1",
            arrayOf(key)
        ).use { c ->
            if (c.moveToFirst()) return c.getString(0)
        }
        return null
    }

    fun putTranslation(targetLang: String, original: String, translated: String) {
        if (original.isBlank() || translated.isBlank()) return
        val key = sha256("$targetLang|$original")
        val cv = ContentValues().apply {
            put("cache_key", key)
            put("translated", translated)
            put("created_at", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("translation_cache", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun upsertPost(post: CachedPost) {
        val db = writableDatabase
        // Preserve existing body/comments if new update only has feed summary
        var existingBody = ""
        var existingBodyRu = ""
        var existingComments = ""
        var existingTitleRu = ""
        db.rawQuery(
            "SELECT title_ru, body, body_ru, comments_json FROM cached_posts WHERE id = ? LIMIT 1",
            arrayOf(post.id)
        ).use { c ->
            if (c.moveToFirst()) {
                existingTitleRu = c.getString(0) ?: ""
                existingBody = c.getString(1) ?: ""
                existingBodyRu = c.getString(2) ?: ""
                existingComments = c.getString(3) ?: ""
            }
        }

        val cv = ContentValues().apply {
            put("id", post.id)
            put("subreddit", post.subreddit)
            put("author", post.author)
            put("title", post.title)
            put("title_ru", post.titleRu.ifBlank { existingTitleRu })
            put("body", post.body.ifBlank { existingBody })
            put("body_ru", post.bodyRu.ifBlank { existingBodyRu })
            put("score", post.score)
            put("num_comments", post.numComments)
            put("url", post.url)
            put("permalink", post.permalink)
            put("comments_json", post.commentsJson.ifBlank { existingComments })
            put("updated_at", post.updatedAt)
        }
        db.insertWithOnConflict("cached_posts", null, cv, SQLiteDatabase.CONFLICT_REPLACE)

        // Keep at most 400 recent posts to keep storage light
        db.execSQL(
            """
            DELETE FROM cached_posts WHERE id NOT IN (
                SELECT id FROM cached_posts ORDER BY updated_at DESC LIMIT 400
            )
            """.trimIndent()
        )
    }

    fun getPosts(query: String = "", limit: Int = 200): List<CachedPost> {
        val list = mutableListOf<CachedPost>()
        val sql: String
        val args: Array<String>?
        if (query.isBlank()) {
            sql = "SELECT id, subreddit, author, title, title_ru, body, body_ru, score, num_comments, url, permalink, comments_json, updated_at FROM cached_posts ORDER BY updated_at DESC LIMIT $limit"
            args = null
        } else {
            val q = "%${query.trim()}%"
            sql = """
                SELECT id, subreddit, author, title, title_ru, body, body_ru, score, num_comments, url, permalink, comments_json, updated_at
                FROM cached_posts
                WHERE title LIKE ? OR title_ru LIKE ? OR subreddit LIKE ? OR body LIKE ? OR body_ru LIKE ?
                ORDER BY updated_at DESC LIMIT $limit
            """.trimIndent()
            args = arrayOf(q, q, q, q, q)
        }
        readableDatabase.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                list.add(
                    CachedPost(
                        id = c.getString(0) ?: "",
                        subreddit = c.getString(1) ?: "",
                        author = c.getString(2) ?: "",
                        title = c.getString(3) ?: "",
                        titleRu = c.getString(4) ?: "",
                        body = c.getString(5) ?: "",
                        bodyRu = c.getString(6) ?: "",
                        score = c.getString(7) ?: "",
                        numComments = c.getString(8) ?: "",
                        url = c.getString(9) ?: "",
                        permalink = c.getString(10) ?: "",
                        commentsJson = c.getString(11) ?: "",
                        updatedAt = c.getLong(12)
                    )
                )
            }
        }
        return list
    }

    fun getPostById(id: String): CachedPost? {
        readableDatabase.rawQuery(
            "SELECT id, subreddit, author, title, title_ru, body, body_ru, score, num_comments, url, permalink, comments_json, updated_at FROM cached_posts WHERE id = ? LIMIT 1",
            arrayOf(id)
        ).use { c ->
            if (c.moveToFirst()) {
                return CachedPost(
                    id = c.getString(0) ?: "",
                    subreddit = c.getString(1) ?: "",
                    author = c.getString(2) ?: "",
                    title = c.getString(3) ?: "",
                    titleRu = c.getString(4) ?: "",
                    body = c.getString(5) ?: "",
                    bodyRu = c.getString(6) ?: "",
                    score = c.getString(7) ?: "",
                    numComments = c.getString(8) ?: "",
                    url = c.getString(9) ?: "",
                    permalink = c.getString(10) ?: "",
                    commentsJson = c.getString(11) ?: "",
                    updatedAt = c.getLong(12)
                )
            }
        }
        return null
    }

    fun getPostCount(): Int {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM cached_posts", null).use { c ->
            if (c.moveToFirst()) return c.getInt(0)
        }
        return 0
    }

    fun getTranslationCount(): Int {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM translation_cache", null).use { c ->
            if (c.moveToFirst()) return c.getInt(0)
        }
        return 0
    }

    fun clearAll() {
        writableDatabase.execSQL("DELETE FROM translation_cache")
        writableDatabase.execSQL("DELETE FROM cached_posts")
    }
}
