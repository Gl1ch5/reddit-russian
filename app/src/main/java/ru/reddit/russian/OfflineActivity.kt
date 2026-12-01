package ru.reddit.russian

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

class OfflineActivity : AppCompatActivity() {

    private lateinit var db: CacheDb
    private lateinit var recyclerView: RecyclerView
    private lateinit var txtEmpty: TextView
    private lateinit var adapter: PostAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_offline)
        applySystemBarInsets(findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0))

        db = CacheDb(this)
        recyclerView = findViewById(R.id.recyclerView)
        txtEmpty = findViewById(R.id.txtEmpty)

        findViewById<TextView>(R.id.btnBack).setOnClickListener { finish() }

        adapter = PostAdapter { post ->
            val i = Intent(this, OfflinePostActivity::class.java)
            i.putExtra("post_id", post.id)
            startActivity(i)
        }

        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = adapter

        val etSearch = findViewById<EditText>(R.id.etSearch)
        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                loadPosts(s?.toString() ?: "")
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        loadPosts("")
    }

    private fun loadPosts(query: String) {
        val posts = db.getPosts(query)
        adapter.submit(posts)
        txtEmpty.visibility = if (posts.isEmpty()) View.VISIBLE else View.GONE
    }

    private class PostAdapter(
        private val onClick: (CachedPost) -> Unit
    ) : RecyclerView.Adapter<PostAdapter.VH>() {

        private var items: List<CachedPost> = emptyList()

        fun submit(newItems: List<CachedPost>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_cached_post, parent, false)
            return VH(v)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val p = items[position]
            val authorPart = if (p.author.isNotBlank()) " • u/${p.author}" else ""
            holder.txtMeta.text = "${p.subreddit}$authorPart • ↑ ${p.score} • 💬 ${p.numComments}"
            holder.txtTitle.text = p.titleRu.ifBlank { p.title }

            val snippet = p.bodyRu.ifBlank { p.body }
            if (snippet.isNotBlank()) {
                holder.txtSnippet.visibility = View.VISIBLE
                holder.txtSnippet.text = snippet
            } else {
                holder.txtSnippet.visibility = View.GONE
            }

            holder.itemView.setOnClickListener { onClick(p) }
        }

        override fun getItemCount(): Int = items.size

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val txtMeta: TextView = v.findViewById(R.id.txtMeta)
            val txtTitle: TextView = v.findViewById(R.id.txtTitle)
            val txtSnippet: TextView = v.findViewById(R.id.txtSnippet)
        }
    }
}
