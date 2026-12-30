package com.apkinstaller.app

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.net.Uri
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import com.apkinstaller.app.Ui.bars
import com.apkinstaller.app.Ui.col
import com.apkinstaller.app.Ui.dp
import com.apkinstaller.app.Ui.dpf
import com.apkinstaller.app.Ui.edgeToEdge
import com.apkinstaller.app.Ui.iconButton
import com.apkinstaller.app.Ui.isNight
import com.apkinstaller.app.Ui.ripple
import com.apkinstaller.app.Ui.text
import java.io.File
import java.util.concurrent.Executors

/** Home: the files on the phone, the installed apps and the history, one tab each. */
class MainActivity : Page() {

    private class Item(val key: String, val title: String, val note: String, val end: String?, val bad: Boolean,
                       val icon: (() -> Drawable?)?, val click: () -> Unit)

    private var tab = 0
    private var filter = 0
    private var search = ""
    private var files: List<File>? = null
    private var apps: List<Phone.App>? = null

    private lateinit var title: TextView
    private lateinit var top: LinearLayout
    private lateinit var empty: TextView
    private lateinit var tabs: List<LinearLayout>
    private val adapter = Rows()
    private val io = Executors.newFixedThreadPool(2)
    private val icons = object : LinkedHashMap<String, Drawable?>(64, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Drawable?>) = size > 120
    }

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        tab = savedInstanceState?.getInt("tab") ?: 0
        savedInstanceState?.getString("saving")?.let { savingPkg = it }
        edgeToEdge(!isNight())
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        title = text(30f, col(R.color.on_surface), true)
        head.addView(title, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        head.addView(iconButton(R.drawable.ic_settings, col(R.color.on_surface), "Settings") {
            startActivity(Intent(this, SettingsActivity::class.java))
        }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = -dp(8) })
        root.addView(head, LinearLayout.LayoutParams(MATCH_PARENT, dp(56)))

        top = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(top, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        empty = text(15f, col(R.color.muted)).apply { gravity = Gravity.CENTER; setLineSpacing(0f, 1.2f); setPadding(dp(20), dp(40), dp(20), 0) }
        root.addView(empty, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        root.addView(ListView(this).apply {
            adapter = this@MainActivity.adapter
            divider = null
            selector = android.graphics.drawable.ColorDrawable(0)
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
            setPadding(0, dp(8), 0, dp(12))
        }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        val nav = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setBackgroundColor(col(R.color.surface)) }
        tabs = listOf(R.drawable.ic_files to "Files", R.drawable.ic_apps to "My apps", R.drawable.ic_history to "History")
            .mapIndexed { i, (icon, name) -> tabButton(icon, name) { if (tab != i) { tab = i; search = ""; refresh() } } }
        tabs.forEach { nav.addView(it, LinearLayout.LayoutParams(0, dp(72), 1f)) }

        val all = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        all.addView(root, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        all.addView(nav, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        all.setOnApplyWindowInsetsListener { _, insets: WindowInsets ->
            val b = bars(insets)
            root.setPadding(dp(20) + b[2], b[0] + dp(20), dp(20) + b[3], 0)
            nav.setPadding(b[2], 0, b[3], b[1])
            // while typing, the tabs make room and the list ends above the keyboard
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                val keyboard = insets.getInsets(WindowInsets.Type.ime()).bottom
                nav.visibility = if (keyboard > b[1]) View.GONE else View.VISIBLE
                all.setPadding(0, 0, 0, if (keyboard > b[1]) keyboard else 0)
            }
            insets
        }
        setContentView(all)
        firstRunAbout()
    }

    override fun onSaveInstanceState(out: android.os.Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("tab", tab)
        out.putString("saving", savingPkg)
    }

    override fun onDestroy() {
        io.shutdown()
        super.onDestroy()
    }

    private fun tabButton(icon: Int, name: String, onClick: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        background = ripple(null, dpf(20f))
        contentDescription = name
        addView(ImageView(context).apply { setImageResource(icon); scaleType = ImageView.ScaleType.CENTER }, LinearLayout.LayoutParams(dp(56), dp(30)))
        addView(text(12f, col(R.color.muted), true).apply { text = name; gravity = Gravity.CENTER; setPadding(0, dp(5), 0, 0) },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        setOnClickListener { onClick() }
    }

    override fun refresh() {
        title.text = if (tab == 0) getString(R.string.app_name) else if (tab == 1) "My apps" else "History"
        tabs.forEachIndexed { i, t ->
            val on = i == tab
            t.isSelected = on
            (t.getChildAt(0) as ImageView).apply {
                imageTintList = ColorStateList.valueOf(col(if (on) R.color.on_accent_container else R.color.muted))
                background = if (on) Ui.round(col(R.color.accent_container), dpf(15f)) else null
            }
            (t.getChildAt(1) as TextView).setTextColor(col(if (on) R.color.accent else R.color.muted))
        }
        top.removeAllViews()
        when (tab) {
            0 -> filesTop()
            1 -> searchBox("Search apps")
            else -> if (History.all(this).isNotEmpty()) top.addView(link("Clear history") {
                confirm("Clear history?", "The list of installs is deleted. Your apps and files stay as they are.", "Clear") {
                    History.clear(this); refresh()
                }
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        }
        fill()
        val now = tab
        if (now == 0 && Phone.canReadFiles(this)) io.execute {
            val l = try { Phone.files() } catch (_: Exception) { emptyList() }
            runOnUiThread { files = l; if (tab == 0) fill() }
        }
        if (now == 1) io.execute {
            val l = try { Phone.apps(this) } catch (_: Exception) { emptyList() }
            runOnUiThread { apps = l; if (tab == 1) fill() }
        }
    }

    private fun filesTop() {
        top.addView(mainButton("Choose file") {
            try {
                @Suppress("DEPRECATION")
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQ_OPEN)
            } catch (_: Exception) { Toast.makeText(this, "This phone has no file picker", Toast.LENGTH_SHORT).show() }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) })
        if (!Phone.canInstall(this)) setup("Allow installing apps", "Android asks for this once") { Phone.askInstall(this) }
        if (!Phone.canReadFiles(this)) { setup("Find files by itself", "Needs all files access; also for game data (OBB)") { Phone.askFiles(this) }; return }
        searchBox("Search files")
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        FILTERS.forEachIndexed { i, f ->
            val on = i == filter
            chips.addView(text(14f, col(if (on) R.color.on_accent_container else R.color.on_surface), true).apply {
                text = f
                gravity = Gravity.CENTER
                minHeight = dp(40)
                setPadding(dp(11), 0, dp(11), 0)
                background = ripple(Ui.round(col(if (on) R.color.accent_container else R.color.surface), dpf(14f)), dpf(14f))
                isSelected = on
                setOnClickListener { filter = i; refresh() }
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = dp(6) })
        }
        top.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(14) })
    }

    private fun setup(name: String, note: String, onClick: () -> Unit) {
        val box = card().apply { setPadding(dp(6), dp(6), dp(6), dp(6)) }
        box.addView(row(name, note, text(14f, col(R.color.accent), true).apply { text = "Allow" }, onClick))
        top.addView(box, cardParams().apply { topMargin = dp(12) })
    }

    private fun link(name: String, onClick: () -> Unit) = text(14f, col(R.color.accent), true).apply {
        text = name
        gravity = Gravity.CENTER
        minHeight = dp(44)
        setPadding(dp(12), 0, dp(12), 0)
        background = ripple(null, dpf(22f))
        setOnClickListener { onClick() }
    }

    private fun searchBox(name: String) {
        top.addView(EditText(this).apply {
            hint = name
            isSingleLine = true
            textSize = 16f
            setTextColor(col(R.color.on_surface))
            setHintTextColor(col(R.color.muted))
            background = Ui.round(col(R.color.surface), dpf(18f))
            setPadding(dp(18), 0, dp(18), 0)
            setText(search)
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable) { search = s.toString().trim(); fill() }
                override fun beforeTextChanged(s: CharSequence, a: Int, b: Int, c: Int) { }
                override fun onTextChanged(s: CharSequence, a: Int, b: Int, c: Int) { }
            })
        }, LinearLayout.LayoutParams(MATCH_PARENT, dp(52)).apply { topMargin = dp(10) })
    }

    private fun ago(t: Long) = DateUtils.getRelativeTimeSpanString(t, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()

    private fun fill() {
        val pm = packageManager
        var none = ""
        val items: List<Item> = when (tab) {
            0 -> {
                val l = files?.filter { (filter == 0 || it.extension.equals(FILTERS[filter], true)) && it.name.contains(search, true) }
                none = when {
                    !Phone.canReadFiles(this) -> "Choose an APK, XAPK, APKM or APKS file,\nor open one from your file manager."
                    l == null -> "Looking for files…"
                    search.isNotEmpty() -> "No file matches."
                    else -> "No files here yet."
                }
                l.orEmpty().map { f ->
                    Item(f.path + f.lastModified(), f.name, size(f.length()) + " · " + ago(f.lastModified()), f.extension.uppercase(), false,
                        if (f.extension.equals("apk", true)) ({ apkIcon(f) }) else null) { install(Uri.fromFile(f)) }
                }
            }
            1 -> {
                none = if (apps == null) "Reading your apps…" else "No app matches."
                apps.orEmpty().filter { search.isEmpty() || it.label.contains(search, true) || it.pkg.contains(search, true) }.map { a ->
                    Item(a.pkg + a.updated, a.label, a.version + " · " + size(a.size), null, false, { pm.getApplicationIcon(a.info) }) { appMenu(a) }
                }
            }
            else -> {
                none = "Installs you make here are listed here."
                History.all(this).map { h ->
                    Item(h.pkg, h.label + " " + h.version, (h.error ?: "Installed") + " · " + ago(h.time), h.type, h.error != null,
                        { try { pm.getApplicationIcon(h.pkg) } catch (_: Exception) { null } }) {
                        pm.getLaunchIntentForPackage(h.pkg)?.let { startActivity(it) }
                            ?: Toast.makeText(this, "This app is not installed", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
        empty.text = none
        empty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        adapter.items = items
        adapter.notifyDataSetChanged()
    }

    private fun apkIcon(f: File): Drawable? = packageManager.getPackageArchiveInfo(f.path, 0)?.applicationInfo?.let {
        it.sourceDir = f.path; it.publicSourceDir = f.path
        packageManager.getApplicationIcon(it)
    }

    private fun install(uri: Uri) = startActivity(Intent(this, InstallActivity::class.java).setData(uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))

    private fun appMenu(a: Phone.App) {
        val kind = if (a.bundle) "APKS" else "APK"
        val open = packageManager.getLaunchIntentForPackage(a.pkg)
        popup { close ->
            fun item(icon: Int, name: String, danger: Boolean = false, run: () -> Unit) = addView(action(icon, name, danger) {
                close()
                try { run() } catch (_: Exception) { Toast.makeText(this@MainActivity, "The phone did not allow this", Toast.LENGTH_SHORT).show() }
            })
            addView(popupHead(packageManager.getApplicationIcon(a.info), a.label, a.version + " · " + size(a.size)))
            if (open != null) item(R.drawable.ic_open, "Open") { startActivity(open) }
            item(R.drawable.ic_save, "Save as $kind") {
                savingPkg = a.pkg
                val name = (a.label + "-" + a.version).replace(Regex("[\\\\/:*?\"<>|]"), "_") + "." + kind.lowercase()
                @Suppress("DEPRECATION")
                startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType(if (a.bundle) "application/octet-stream" else "application/vnd.android.package-archive")
                    .putExtra(Intent.EXTRA_TITLE, name), REQ_SAVE)
            }
            item(R.drawable.ic_info, "App info") {
                startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + a.pkg)))
            }
            item(R.drawable.ic_delete, "Uninstall", danger = true) {
                startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.pkg)))
            }
        }
    }

    private var savingPkg: String? = null

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        if (requestCode == REQ_OPEN) install(uri)
        if (requestCode == REQ_SAVE) savingPkg?.let { save(it, uri) }
    }

    private fun save(pkg: String, uri: Uri) {
        val app = applicationContext
        Toast.makeText(app, "Saving…", Toast.LENGTH_SHORT).show()
        kotlin.concurrent.thread(name = "save") {
            val ok = try {
                val a = Phone.apps(app).first { it.pkg == pkg }
                app.contentResolver.openOutputStream(uri, "w")!!.use { Phone.save(a, it) }
                true
            } catch (_: Exception) {
                // never leave half a file behind
                try { android.provider.DocumentsContract.deleteDocument(app.contentResolver, uri) } catch (_: Exception) { }
                false
            }
            android.os.Handler(app.mainLooper).post {
                Toast.makeText(app, if (ok) "Saved" else "Could not save the app", Toast.LENGTH_LONG).show()
            }
        }
    }

    private inner class Rows : BaseAdapter() {
        var items: List<Item> = emptyList()
        override fun getCount() = items.size
        override fun getItem(i: Int) = items[i]
        override fun getItemId(i: Int) = i.toLong()

        inner class Holder(val icon: ImageView, val title: TextView, val note: TextView, val end: TextView)

        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            val v = old ?: create()
            val h = v.tag as Holder
            val it = items[i]
            h.title.text = it.title
            h.note.text = it.note
            h.note.setTextColor(col(if (it.bad) R.color.bad else R.color.muted))
            h.end.text = it.end
            h.end.visibility = if (it.end == null) View.GONE else View.VISIBLE
            v.setOnClickListener { _ -> it.click() }
            icon(h.icon, it)
            return v
        }

        private fun plain(v: ImageView) {
            v.setImageResource(R.drawable.ic_apps)
            v.imageTintList = ColorStateList.valueOf(col(R.color.muted))
            v.background = Ui.round(col(R.color.chip), dpf(12f))
            v.scaleType = ImageView.ScaleType.CENTER
        }

        private fun picture(v: ImageView, d: Drawable) {
            v.imageTintList = null
            v.background = null
            v.scaleType = ImageView.ScaleType.FIT_CENTER
            v.setImageDrawable(d)
        }

        private fun icon(v: ImageView, item: Item) {
            v.tag = item.key
            val known = icons[item.key]
            if (known != null) return picture(v, known)
            plain(v)
            val load = item.icon ?: return
            if (item.key in icons) return
            io.execute {
                val d = try { load() } catch (_: Throwable) { null }
                runOnUiThread { icons[item.key] = d; if (d != null && v.tag == item.key) picture(v, d) }
            }
        }

        private fun create(): View {
            val row = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(72)
                setPadding(dp(14), dp(10), dp(14), dp(10))
                background = ripple(Ui.round(col(R.color.surface), dpf(20f)), dpf(20f))
            }
            val icon = ImageView(this@MainActivity)
            row.addView(icon, LinearLayout.LayoutParams(dp(44), dp(44)))
            val t = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, dp(10), 0) }
            val title = text(16f, col(R.color.on_surface), true).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
            val note = text(13f, col(R.color.muted)).apply { setPadding(0, dp(5), 0, 0) }
            t.addView(title); t.addView(note)
            row.addView(t, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            val end = badge("")
            row.addView(end)
            return LinearLayout(this@MainActivity).apply {
                setPadding(0, dp(4), 0, dp(4))
                addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                tag = Holder(icon, title, note, end)
            }
        }
    }

    private companion object {
        const val REQ_OPEN = 1
        const val REQ_SAVE = 2
        val FILTERS = listOf("All", "APK", "XAPK", "APKM", "APKS")
    }
}
