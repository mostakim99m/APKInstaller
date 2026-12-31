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
                       val icon: (() -> Drawable?)?, val long: (() -> Unit)? = null, val click: () -> Unit)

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
        Installer.clean(this)
        firstRunAbout()
    }

    override fun onSaveInstanceState(out: android.os.Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("tab", tab)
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
            1 -> searchBox("Search apps", sortButton())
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
        val all = Phone.canReadFiles(this)
        // the list finds the files by itself, so the picker is then only a small button beside the search
        if (all) searchBox("Search files", sortButton(), iconButton(R.drawable.ic_folder, col(R.color.on_accent_container), "Choose file") { pick() }.apply {
            background = ripple(Ui.round(col(R.color.accent_container), dpf(18f)), dpf(18f))
        }) else top.addView(mainButton("Choose file") { pick() }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) })
        if (!Phone.canInstall(this)) setup("Allow installing apps", "Android asks for this once") { Phone.askInstall(this) }
        if (!all) { setup("Find files by itself", "Needs all files access; also for game data (OBB)") { Phone.askFiles(this) }; return }
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        chipViews.clear()
        FILTERS.forEachIndexed { i, f ->
            chips.addView(text(14f, col(R.color.on_surface), true).apply {
                text = f
                gravity = Gravity.CENTER
                minHeight = dp(36)
                setPadding(dp(11), 0, dp(11), 0)
                // only the list changes: rebuilding the buttons scrolled them back to the start
                setOnClickListener { filter = i; paintChips(); fill() }
            }.also { chipViews.add(it) }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = dp(6) })
        }
        paintChips()
        countChips()
        top.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) })
    }

    private fun pick() {
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQ_OPEN)
        } catch (_: Exception) { Toast.makeText(this, "This phone has no file picker", Toast.LENGTH_SHORT).show() }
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

    private val chipViews = ArrayList<TextView>()

    private fun paintChips() = chipViews.forEachIndexed { i, v ->
        val on = i == filter
        v.isSelected = on
        v.setTextColor(col(if (on) R.color.on_accent_container else R.color.on_surface))
        v.background = ripple(Ui.round(col(if (on) R.color.accent_container else R.color.surface), dpf(14f)), dpf(14f))
    }

    /** How many files of each type there are, on the filter buttons ("APK 12"); a type with none is hidden. */
    private fun countChips() {
        val l = files ?: return
        chipViews.forEachIndexed { i, v ->
            val n = if (i == 0) l.size else l.count { it.extension.equals(FILTERS[i], true) }
            v.text = FILTERS[i] + "  " + n
            v.visibility = if (i == 0 || n > 0) View.VISIBLE else View.GONE
        }
        if (chipViews.getOrNull(filter)?.visibility == View.GONE) { filter = 0; paintChips() }
    }

    private var searchField: EditText? = null

    private fun sortButton() = iconButton(R.drawable.ic_sort, col(R.color.on_surface), "Sort") { sortMenu() }.apply {
        background = ripple(Ui.round(col(R.color.surface), dpf(18f)), dpf(18f))
    }

    private val sortPrefs by lazy { getSharedPreferences("options", MODE_PRIVATE) }
    /** The order of the list in this tab (files or apps), kept for next time. */
    private var sort: Int
        get() = sortPrefs.getInt(if (tab == 1) "appSort" else "fileSort", 0)
        set(v) { sortPrefs.edit().putInt(if (tab == 1) "appSort" else "fileSort", v).apply() }

    private fun sortMenu() = popup { close ->
        addView(popupHead(null, if (tab == 1) "Sort apps" else "Sort files", "The list keeps this order"))
        (if (tab == 1) APP_SORTS else SORTS).forEachIndexed { i, name ->
            addView(row(name, null, if (i == sort) ImageView(context).apply {
                setImageResource(R.drawable.ic_check)
                imageTintList = ColorStateList.valueOf(col(R.color.accent))
            } else null) { sort = i; close(); fill() })
        }
    }

    private fun searchBox(name: String, vararg beside: View) {
        val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        line.addView(EditText(this).apply {
            searchField = this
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
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        beside.forEach { line.addView(it, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginStart = dp(8) }) }
        top.addView(line, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(6) })
    }

    private fun ago(t: Long) = DateUtils.getRelativeTimeSpanString(t, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()

    private fun fill() {
        val pm = packageManager
        var none = ""
        val items: List<Item> = when (tab) {
            0 -> {
                countChips()
                val l = files?.filter { (filter == 0 || it.extension.equals(FILTERS[filter], true)) && it.name.contains(search, true) }?.let { l ->
                    when (sort) {
                        1 -> l.sortedBy { it.lastModified() }
                        2 -> l.sortedBy { it.name.lowercase() }
                        3 -> l.sortedByDescending { it.length() }
                        else -> l   // newest first, as the phone gives them
                    }
                }
                none = when {
                    !Phone.canReadFiles(this) -> "Choose an APK, XAPK, APKM or APKS file,\nor open one from your file manager."
                    l == null -> "Looking for files…"
                    search.isNotEmpty() -> "No file matches."
                    else -> "No files here yet."
                }
                l.orEmpty().map { f ->
                    Item(f.path + f.lastModified(), f.name, size(f.length()) + " · " + ago(f.lastModified()), f.extension.uppercase(), false,
                        if (f.extension.equals("apk", true)) ({ apkIcon(f) }) else null, { fileMenu(f) }) { install(Uri.fromFile(f)) }
                }
            }
            1 -> {
                none = if (apps == null) "Reading your apps…" else "No app matches."
                apps?.let { searchField?.hint = "Search " + it.size + " apps" }   // how many there are
                apps.orEmpty().filter { search.isEmpty() || it.label.contains(search, true) || it.pkg.contains(search, true) }.let { l ->
                    when (sort) {
                        1 -> l.sortedByDescending { it.updated }
                        2 -> l.sortedByDescending { it.size }
                        else -> l   // by name, as the phone list gives them
                    }
                }.map { a ->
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

    /** Touch and hold a file: install, rename or delete it. */
    private fun fileMenu(f: File) {
        popup { close ->
            fun item(icon: Int, name: String, danger: Boolean = false, run: () -> Unit) =
                addView(action(icon, name, danger) { close(); safely(run) })
            addView(popupHead(icons[f.path + f.lastModified()], f.name, size(f.length()) + " · " + ago(f.lastModified())))
            item(R.drawable.ic_open, "Install") { install(Uri.fromFile(f)) }
            item(R.drawable.ic_edit, "Rename") { rename(f) }
            item(R.drawable.ic_delete, "Delete", danger = true) {
                confirm("Delete this file?", f.name, "Delete") {
                    if (f.delete()) { files = files?.filter { it != f }; fill() }
                    else Toast.makeText(this@MainActivity, "The phone did not allow this", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    /** A new name for a file; the type at the end (.apk, .xapk …) stays, so it still opens here. */
    private fun rename(f: File) = popup { close ->
        addView(popupHead(null, "Rename", "." + f.extension + " stays at the end"))
        val box = EditText(context).apply {
            isSingleLine = true
            textSize = 16f
            setTextColor(col(R.color.on_surface))
            background = Ui.round(col(R.color.chip), dpf(18f))
            setPadding(dp(18), dp(12), dp(18), dp(12))
            setText(f.nameWithoutExtension)
            setSelection(text.length)
        }
        addView(box, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(dp(14), 0, dp(14), dp(12)) })
        val line = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(10), dp(4), dp(10), dp(6)) }
        line.addView(plainButton("Cancel") { close() }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = dp(10) })
        line.addView(mainButton("Rename") {
            val name = box.text.toString().trim()
            val to = File(f.parentFile, name + "." + f.extension)
            when {
                name.isEmpty() || name.any { it in "\\/:*?\"<>|" } ->
                    Toast.makeText(this@MainActivity, "Use a name without / \\ : * ? \" < > |", Toast.LENGTH_SHORT).show()
                to == f -> close()
                to.exists() -> Toast.makeText(this@MainActivity, "A file with this name is already there", Toast.LENGTH_SHORT).show()
                f.renameTo(to) -> { close(); files = files?.map { if (it == f) to else it }; fill() }
                else -> Toast.makeText(this@MainActivity, "The phone did not allow this", Toast.LENGTH_SHORT).show()
            }
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(line, cardParams())
        box.requestFocus()
    }

    private fun appMenu(a: Phone.App) {
        val open = packageManager.getLaunchIntentForPackage(a.pkg)
        popup { close ->
            fun item(icon: Int, name: String, danger: Boolean = false, run: () -> Unit) =
                addView(action(icon, name, danger) { close(); safely(run) })
            addView(popupHead(packageManager.getApplicationIcon(a.info), a.label, a.version + " · " + size(a.size)))
            if (open != null) item(R.drawable.ic_open, "Open") { startActivity(open) }
            item(R.drawable.ic_info, "App info") { startActivity(Intent(this@MainActivity, AppActivity::class.java).putExtra(AppActivity.PKG, a.pkg)) }
            item(R.drawable.ic_save, "Save as " + a.kind) { askSave(a) }
            item(R.drawable.ic_delete, "Uninstall", danger = true) {
                startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.pkg)))
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        if (requestCode == REQ_OPEN) install(uri)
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
            val long = it.long
            if (long != null) v.setOnLongClickListener { _ -> long(); true } else v.setOnLongClickListener(null)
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
        val FILTERS = listOf("All", "APK", "XAPK", "APKM", "APKS")
        val SORTS = listOf("Newest first", "Oldest first", "Name", "Largest first")
        val APP_SORTS = listOf("Name", "Recently updated", "Largest first")
    }
}
