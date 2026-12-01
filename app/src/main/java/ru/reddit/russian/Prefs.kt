package ru.reddit.russian

import android.content.Context
import android.content.SharedPreferences

class Prefs(context: Context) {
    private val sp: SharedPreferences =
        context.getSharedPreferences("reddit_ru_prefs", Context.MODE_PRIVATE)

    var translateEnabled: Boolean
        get() = sp.getBoolean("translate_enabled", true)
        set(v) = sp.edit().putBoolean("translate_enabled", v).apply()

    // "auto", "google", "lingva", "mymemory"
    var translatorEngine: String
        get() = sp.getString("translator_engine", "auto") ?: "auto"
        set(v) = sp.edit().putString("translator_engine", v).apply()

    // "all", "titles", "manual"
    var translateMode: String
        get() = sp.getString("translate_mode", "all") ?: "all"
        set(v) = sp.edit().putString("translate_mode", v).apply()

    var targetLang: String
        get() = sp.getString("target_lang", "ru") ?: "ru"
        set(v) = sp.edit().putString("target_lang", v).apply()

    // Exclusions
    var skipSubreddits: Boolean
        get() = sp.getBoolean("skip_subreddits", true)
        set(v) = sp.edit().putBoolean("skip_subreddits", v).apply()

    var skipUsernames: Boolean
        get() = sp.getBoolean("skip_usernames", true)
        set(v) = sp.edit().putBoolean("skip_usernames", v).apply()

    var skipUrls: Boolean
        get() = sp.getBoolean("skip_urls", true)
        set(v) = sp.edit().putBoolean("skip_urls", v).apply()

    var skipAcronyms: Boolean
        get() = sp.getBoolean("skip_acronyms", true)
        set(v) = sp.edit().putBoolean("skip_acronyms", v).apply()

    var skipQuoted: Boolean
        get() = sp.getBoolean("skip_quoted", false)
        set(v) = sp.edit().putBoolean("skip_quoted", v).apply()

    var customExclusions: String
        get() = sp.getString(
            "custom_exclusions",
            "Reddit, Steam, Valve, NVIDIA, AMD, Intel, Linux, Python, Android, iPhone, GitHub"
        ) ?: ""
        set(v) = sp.edit().putString("custom_exclusions", v).apply()

    // Optimization & Offline
    var blockTrackers: Boolean
        get() = sp.getBoolean("block_trackers", true)
        set(v) = sp.edit().putBoolean("block_trackers", v).apply()

    var dataSaver: Boolean
        get() = sp.getBoolean("data_saver", false)
        set(v) = sp.edit().putBoolean("data_saver", v).apply()

    var autoCachePosts: Boolean
        get() = sp.getBoolean("auto_cache_posts", true)
        set(v) = sp.edit().putBoolean("auto_cache_posts", v).apply()

    // "mobile" (www.reddit.com) or "old" (old.reddit.com)
    var redditSiteMode: String
        get() = sp.getString("reddit_site_mode", "mobile") ?: "mobile"
        set(v) = sp.edit().putString("reddit_site_mode", v).apply()

    // "system", "dark", "light"
    var themeMode: String
        get() = sp.getString("theme_mode", "system") ?: "system"
        set(v) = sp.edit().putString("theme_mode", v).apply()

    var lastUrl: String
        get() = sp.getString("last_url", "") ?: ""
        set(v) = sp.edit().putString("last_url", v).apply()

    fun getCustomExclusionList(): List<String> {
        return customExclusions
            .split(',', '\n', ';')
            .map { it.trim() }
            .filter { it.length >= 2 }
            .distinct()
    }

    fun getHomeUrl(): String {
        return if (redditSiteMode == "old") {
            "https://old.reddit.com/"
        } else {
            "https://www.reddit.com/"
        }
    }
}
