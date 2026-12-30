package com.apkinstaller.app

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.apkinstaller.app.Ui.bars
import com.apkinstaller.app.Ui.col
import com.apkinstaller.app.Ui.dp
import com.apkinstaller.app.Ui.dpf
import com.apkinstaller.app.Ui.edgeToEdge
import com.apkinstaller.app.Ui.iconButton
import com.apkinstaller.app.Ui.isNight
import com.apkinstaller.app.Ui.pill
import com.apkinstaller.app.Ui.ripple
import com.apkinstaller.app.Ui.text

/** Shared frame for the app's screens: scrolling page, header, cards and rows. */
abstract class Page : Activity() {

    protected lateinit var page: LinearLayout

    /** Builds the page with a header: optional back arrow, title, optional action icon. */
    protected fun scaffold(title: String, subtitle: String?, back: Boolean, action: Triple<Int, String, () -> Unit>?) {
        edgeToEdge(!isNight())
        val scroll = ScrollView(this).apply { isFillViewport = true; overScrollMode = View.OVER_SCROLL_NEVER }
        page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(page)
        val padH = dp(20)
        scroll.setOnApplyWindowInsetsListener { _, insets ->
            val b = bars(insets)
            // the page scrolls between the system bars, never behind their icons
            scroll.setPadding(0, b[0], 0, b[1])
            page.setPadding(padH + b[2], dp(20), padH + b[3], dp(24))
            insets
        }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        if (back) head.addView(iconButton(R.drawable.ic_back, col(R.color.on_surface), "Back") { finish() },
            LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginStart = -dp(10); marginEnd = dp(4) })
        head.addView(text(if (back) 26f else 30f, col(R.color.on_surface), true).apply { text = title },
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        if (action != null) head.addView(iconButton(action.first, col(R.color.on_surface), action.second, action.third),
            LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = -dp(8) })
        page.addView(head, LinearLayout.LayoutParams(MATCH_PARENT, dp(56)))
        if (subtitle != null) page.addView(text(15f, col(R.color.muted)).apply {
            text = subtitle
            setPadding(0, dp(4), 0, dp(14))
        })
        setContentView(scroll)
    }

    /** The Settings page's last lines: the app's name and version, and who made it. */
    protected fun footer() {
        page.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        page.addView(text(15f, col(R.color.on_surface), true).apply {
            text = getString(R.string.app_name) + " " + packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
            gravity = Gravity.CENTER
            setPadding(0, dp(32), 0, 0)
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        page.addView(text(13f, col(R.color.muted)).apply {
            text = "Developed by Mostakim Alam"
            gravity = Gravity.CENTER
            setPadding(0, dp(2), 0, 0)
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    /** Shown once, the first time the app opens: what it is, its version and who made it. */
    protected fun firstRunAbout() {
        val prefs = getSharedPreferences("about", MODE_PRIVATE)
        if (prefs.getBoolean("shown", false)) return
        val dialog = android.app.Dialog(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = Ui.round(col(R.color.surface), dpf(28f))
            setPadding(dp(28), dp(28), dp(28), dp(22))
        }
        box.addView(ImageView(this).apply { setImageDrawable(packageManager.getApplicationIcon(packageName)) },
            LinearLayout.LayoutParams(dp(72), dp(72)))
        box.addView(text(24f, col(R.color.on_surface), true).apply { text = getString(R.string.app_name); gravity = Gravity.CENTER },
            LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(14) })
        box.addView(text(14f, col(R.color.muted)).apply {
            text = "Version " + packageManager.getPackageInfo(packageName, 0).versionName.orEmpty(); gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(2) })
        box.addView(text(15f, col(R.color.on_surface)).apply {
            text = "Install APK, XAPK, APKM and APKS files. The right parts for your phone are picked for you."
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(16) })
        box.addView(text(13f, col(R.color.muted)).apply { text = "Developed by Mostakim Alam"; gravity = Gravity.CENTER },
            LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(16) })
        box.addView(pill("Get started", col(R.color.accent_container), col(R.color.on_accent_container)) { dialog.dismiss() },
            LinearLayout.LayoutParams(MATCH_PARENT, dp(48)).apply { topMargin = dp(20) })
        dialog.setContentView(box)
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.86f).toInt().coerceAtMost(dp(380)), WRAP_CONTENT)
        dialog.setOnDismissListener { prefs.edit().putBoolean("shown", true).apply() }
        dialog.show()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    protected abstract fun refresh()

    protected fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = Ui.round(col(R.color.surface), dpf(24f))
        setPadding(dp(20), dp(20), dp(20), dp(20))
    }

    protected fun cardParams() = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)

    protected fun section(title: String, note: String?): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(4), dp(26), dp(4), dp(12)) }
        box.addView(text(14f, col(R.color.accent), true).apply { text = title })
        if (note != null) box.addView(text(13f, col(R.color.muted)).apply { text = note; setPadding(0, dp(4), 0, 0) })
        return box
    }

    protected fun divider(start: Int) = View(this).apply {
        setBackgroundColor(col(R.color.outline))
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 1).apply { marginStart = start; marginEnd = dp(14) }
    }

    /** A card in the middle of the screen; [fill] adds the content and may close it. */
    protected fun popup(fill: LinearLayout.(close: () -> Unit) -> Unit) {
        val dialog = android.app.Dialog(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.round(col(R.color.surface), dpf(28f))
            setPadding(dp(10), dp(12), dp(10), dp(12))
        }
        box.fill { dialog.dismiss() }
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        dialog.setContentView(box)
        dialog.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
            setLayout((resources.displayMetrics.widthPixels * 0.88f).toInt().coerceAtMost(dp(400)), WRAP_CONTENT)
            setGravity(Gravity.CENTER)
        }
        dialog.show()
    }

    /** Icon, name and a line under it, at the top of a popup. */
    protected fun popupHead(icon: android.graphics.drawable.Drawable?, title: String, note: String) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(14), dp(10), dp(14), dp(14))
        if (icon != null) addView(ImageView(context).apply { setImageDrawable(icon) },
            LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = dp(16) })
        val t = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        t.addView(text(19f, col(R.color.on_surface), true).apply { text = title })
        t.addView(text(13f, col(R.color.muted)).apply { text = note; setPadding(0, dp(4), 0, 0) })
        addView(t, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    }

    /** Asks before something that can not be undone. */
    protected fun confirm(title: String, note: String, yes: String, run: () -> Unit) = popup { close ->
        addView(popupHead(null, title, note))
        val line = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(10), dp(4), dp(10), dp(6)) }
        line.addView(plainButton("Cancel") { close() }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = dp(10) })
        line.addView(pill(yes, col(R.color.chip), col(R.color.bad)) { close(); run() }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(line, cardParams())
    }

    /** One action in a popup: a round icon and its name. */
    protected fun action(icon: Int, name: String, danger: Boolean = false, onClick: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(14), dp(8), dp(14), dp(8))
        background = ripple(null, dpf(18f))
        setOnClickListener { onClick() }
        addView(ImageView(context).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(col(if (danger) R.color.bad else R.color.accent))
            background = Ui.round(col(R.color.chip), dpf(20f))
            scaleType = ImageView.ScaleType.CENTER
        }, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(16) })
        addView(text(16f, col(if (danger) R.color.bad else R.color.on_surface), true).apply { text = name })
    }

    /** A main button in the soft colour, so it does not glare in the dark theme. */
    protected fun mainButton(label: String, onClick: () -> Unit) =
        pill(label, col(R.color.accent_container), col(R.color.on_accent_container), onClick)

    protected fun plainButton(label: String, onClick: () -> Unit) =
        pill(label, col(R.color.chip), col(R.color.on_surface), onClick)

    protected fun badge(label: String) = text(12f, col(R.color.on_surface), true).apply {
        text = label
        background = Ui.round(col(R.color.chip), dpf(8f))
        setPadding(dp(8), dp(4), dp(8), dp(4))
    }

    /** Title, a line under it, and something at the end; tappable when [onClick] is given. */
    protected fun row(title: String, note: String?, end: View?, onClick: (() -> Unit)?): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(60)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            if (onClick != null) { background = ripple(null, dpf(18f)); setOnClickListener { onClick() } }
        }
        val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, dp(10), 0) }
        t.addView(text(16f, col(R.color.on_surface), true).apply { text = title })
        if (note != null) t.addView(text(13f, col(R.color.muted)).apply { text = note; setPadding(0, dp(4), 0, 0) })
        row.addView(t, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        if (end != null) row.addView(end)
        return row
    }

    protected fun size(bytes: Long): String = android.text.format.Formatter.formatShortFileSize(this, bytes)

    protected fun safely(run: () -> Unit) {
        try { run() } catch (_: Exception) { Toast.makeText(this, "The phone did not allow this", Toast.LENGTH_SHORT).show() }
    }

    private var savingPkg: String? = null

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        savingPkg = savedInstanceState?.getString("saving")
    }

    override fun onSaveInstanceState(out: android.os.Bundle) {
        super.onSaveInstanceState(out)
        out.putString("saving", savingPkg)
    }

    /** Asks where to save an installed app; the saving itself starts with the answer. */
    protected fun askSave(a: Phone.App) {
        savingPkg = a.pkg
        val name = (a.label + "-" + a.version).replace(Regex("[\\\\/:*?\"<>|]"), "_") + "." + a.kind.lowercase()
        @Suppress("DEPRECATION")
        startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(if (a.bundle) "application/octet-stream" else "application/vnd.android.package-archive")
            .putExtra(Intent.EXTRA_TITLE, name), REQ_SAVE)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_SAVE && resultCode == RESULT_OK) data?.data?.let { uri -> savingPkg?.let { save(it, uri) } }
    }

    private fun save(pkg: String, uri: Uri) {
        val app = applicationContext
        Toast.makeText(app, "Saving…", Toast.LENGTH_SHORT).show()
        kotlin.concurrent.thread(name = "save") {
            val ok = try {
                val a = Phone.app(app, pkg)!!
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

    private companion object {
        const val REQ_SAVE = 20
    }
}
