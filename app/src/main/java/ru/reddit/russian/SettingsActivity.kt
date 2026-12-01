package ru.reddit.russian

import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class SettingsActivity : AppCompatActivity() {

    private lateinit var prefs: Prefs
    private lateinit var db: CacheDb

    private val engineKeys = listOf("auto", "google", "lingva", "mymemory")
    private val engineLabels = listOf(
        "Авто (Google → Lingva → MyMemory)",
        "Google Translate (бесплатно)",
        "Lingva Translate (прокси Google)",
        "MyMemory (бесплатный API)"
    )

    private val modeKeys = listOf("all", "titles", "manual")
    private val modeLabels = listOf(
        "Авто (лента и комментарии)",
        "Только заголовки (быстрее)",
        "Вручную (по кнопке)"
    )

    private val langKeys = listOf("ru", "uk", "be", "en")
    private val langLabels = listOf(
        "Русский (ru)",
        "Українська (uk)",
        "Беларуская (be)",
        "English (en)"
    )

    private val siteKeys = listOf("mobile", "old")
    private val siteLabels = listOf(
        "Мобильный (www.reddit.com)",
        "Лёгкий и быстрый (old.reddit.com)"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        applySystemBarInsets(findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0))

        prefs = Prefs(this)
        db = CacheDb(this)

        findViewById<TextView>(R.id.btnBack).setOnClickListener { finish() }

        val swTranslateEnabled = findViewById<Switch>(R.id.swTranslateEnabled)
        val spEngine = findViewById<Spinner>(R.id.spEngine)
        val spMode = findViewById<Spinner>(R.id.spMode)
        val spLang = findViewById<Spinner>(R.id.spLang)

        val swSkipSubreddits = findViewById<Switch>(R.id.swSkipSubreddits)
        val swSkipUsernames = findViewById<Switch>(R.id.swSkipUsernames)
        val swSkipUrls = findViewById<Switch>(R.id.swSkipUrls)
        val swSkipAcronyms = findViewById<Switch>(R.id.swSkipAcronyms)
        val swSkipQuoted = findViewById<Switch>(R.id.swSkipQuoted)
        val etCustomExclusions = findViewById<EditText>(R.id.etCustomExclusions)

        val swBlockTrackers = findViewById<Switch>(R.id.swBlockTrackers)
        val swDataSaver = findViewById<Switch>(R.id.swDataSaver)
        val swAutoCache = findViewById<Switch>(R.id.swAutoCache)
        val spSiteMode = findViewById<Spinner>(R.id.spSiteMode)
        val txtCacheStats = findViewById<TextView>(R.id.txtCacheStats)
        val btnClearCache = findViewById<Button>(R.id.btnClearCache)
        val btnSaveSettings = findViewById<Button>(R.id.btnSaveSettings)

        spEngine.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, engineLabels)
        spMode.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, modeLabels)
        spLang.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, langLabels)
        spSiteMode.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, siteLabels)

        swTranslateEnabled.isChecked = prefs.translateEnabled
        spEngine.setSelection(engineKeys.indexOf(prefs.translatorEngine).coerceAtLeast(0))
        spMode.setSelection(modeKeys.indexOf(prefs.translateMode).coerceAtLeast(0))
        spLang.setSelection(langKeys.indexOf(prefs.targetLang).coerceAtLeast(0))

        swSkipSubreddits.isChecked = prefs.skipSubreddits
        swSkipUsernames.isChecked = prefs.skipUsernames
        swSkipUrls.isChecked = prefs.skipUrls
        swSkipAcronyms.isChecked = prefs.skipAcronyms
        swSkipQuoted.isChecked = prefs.skipQuoted
        etCustomExclusions.setText(prefs.customExclusions)

        swBlockTrackers.isChecked = prefs.blockTrackers
        swDataSaver.isChecked = prefs.dataSaver
        swAutoCache.isChecked = prefs.autoCachePosts
        spSiteMode.setSelection(siteKeys.indexOf(prefs.redditSiteMode).coerceAtLeast(0))

        fun refreshStats() {
            txtCacheStats.text = "В кэше: ${db.getPostCount()} постов, ${db.getTranslationCount()} переводов"
        }
        refreshStats()

        btnClearCache.setOnClickListener {
            db.clearAll()
            refreshStats()
            Toast.makeText(this, "Кэш очищен", Toast.LENGTH_SHORT).show()
        }

        btnSaveSettings.setOnClickListener {
            prefs.translateEnabled = swTranslateEnabled.isChecked
            prefs.translatorEngine = engineKeys[spEngine.selectedItemPosition]
            prefs.translateMode = modeKeys[spMode.selectedItemPosition]
            prefs.targetLang = langKeys[spLang.selectedItemPosition]

            prefs.skipSubreddits = swSkipSubreddits.isChecked
            prefs.skipUsernames = swSkipUsernames.isChecked
            prefs.skipUrls = swSkipUrls.isChecked
            prefs.skipAcronyms = swSkipAcronyms.isChecked
            prefs.skipQuoted = swSkipQuoted.isChecked
            prefs.customExclusions = etCustomExclusions.text.toString()

            prefs.blockTrackers = swBlockTrackers.isChecked
            prefs.dataSaver = swDataSaver.isChecked
            prefs.autoCachePosts = swAutoCache.isChecked
            prefs.redditSiteMode = siteKeys[spSiteMode.selectedItemPosition]

            Toast.makeText(this, "Настройки сохранены", Toast.LENGTH_SHORT).show()
            finish()
        }
    }
}
