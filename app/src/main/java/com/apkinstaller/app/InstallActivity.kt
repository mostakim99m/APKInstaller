package com.apkinstaller.app

import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Toast
import com.apkinstaller.app.Ui.col
import com.apkinstaller.app.Ui.dp
import com.apkinstaller.app.Ui.dpf
import com.apkinstaller.app.Ui.text
import kotlin.concurrent.thread

/** One file: its details first, then the progress and the result of the install. */
class InstallActivity : Page() {

    private lateinit var body: LinearLayout
    private var bundle: Bundle? = null
    private var error: String? = null
    private var bar: ProgressBar? = null
    private var barText: android.widget.TextView? = null
    private var visible = false
    private var loading = 0

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        scaffold("Install", null, back = true, action = null)
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(12), 0, 0) }
        page.addView(body, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        load(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        load(intent)
    }

    @Suppress("DEPRECATION")
    private fun load(i: Intent) {
        val uri: Uri? = i.data ?: i.getParcelableExtra(Intent.EXTRA_STREAM)
        // the screen was turned, or opened again while its own install is running
        if (Installer.busy || (Installer.bundle != null && uri != null && uri == current)) {
            bundle = Installer.bundle
            return show()
        }
        Installer.reset()
        bundle?.close()
        bundle = null
        error = null
        current = uri
        val turn = ++loading
        show()
        if (uri == null) { error = "No file was given."; return show() }
        thread(name = "open") {
            val r = synchronized(lock) { runCatching { Bundle.open(applicationContext, uri) } }
            runOnUiThread {
                if (isDestroyed || turn != loading) { r.getOrNull()?.close(); return@runOnUiThread }
                bundle = r.getOrNull()
                error = r.exceptionOrNull()?.let { it.message ?: "This file can not be read." }
                show()
            }
        }
    }

    override fun refresh() {
        visible = true
        Installer.listener = { show() }
        show()
    }

    override fun onPause() {
        visible = false
        super.onPause()
    }

    override fun onDestroy() {
        if (Installer.bundle !== bundle) bundle?.close()
        if (isFinishing) { Installer.reset(); if (!Installer.busy) current = null }
        super.onDestroy()
    }

    private fun show() {
        val s = Installer.state
        val b = bundle
        val mine = b != null && b === Installer.bundle
        if (mine && Installer.busy) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        if (mine && s is Installer.State.Copying && bar != null) return moveBar(s)
        bar = null
        body.removeAllViews()
        when {
            error != null -> message(R.drawable.ic_close, "Can not open this file", error!!)
            b == null -> waiting("Reading the file…")
            !mine || s === Installer.State.Idle -> details(b)
            s is Installer.State.Copying -> {
                head(b)
                progress()
                moveBar(s)
            }
            s === Installer.State.Finishing -> { head(b); waiting("Android is checking the app…") }
            s === Installer.State.Confirm -> {
                head(b)
                waiting(if (Installer.confirmShown) "Waiting for Android…" else "Android asks if you want to install it.")
                body.addView(mainButton("Show the question") { ask() }, button())
                body.addView(plainButton("Cancel") { Installer.cancel(this) }, button())
                if (!Installer.confirmShown && visible) ask()
            }
            s === Installer.State.Done -> done(b)
            s is Installer.State.Failed -> failed(b, s)
        }
    }

    private fun ask() {
        Installer.confirmShown = true
        val i = Installer.confirm ?: return
        @Suppress("DEPRECATION")
        try { if (Installer.system) startActivityForResult(i, REQ_SYSTEM) else startActivity(i) } catch (_: Exception) { Installer.cancel(this) }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_SYSTEM) Installer.onSystemResult(this, resultCode, data)
    }

    private fun button() = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(12) }

    /** Icon, name, package and file type. */
    private fun head(b: Bundle) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4), 0, dp(4), dp(18)) }
        row.addView(ImageView(this).apply { setImageDrawable(b.icon ?: getDrawable(android.R.drawable.sym_def_app_icon)) },
            LinearLayout.LayoutParams(dp(56), dp(56)))
        val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), 0, dp(10), 0) }
        t.addView(text(20f, col(R.color.on_surface), true).apply { text = b.label })
        t.addView(text(13f, col(R.color.muted)).apply { text = b.pkg; setPadding(0, dp(4), 0, 0) })
        row.addView(t, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        row.addView(badge(b.type))
        body.addView(row)
    }

    private fun details(b: Bundle) {
        head(b)
        val box = card().apply { setPadding(dp(6), dp(6), dp(6), dp(6)) }
        fun line(name: String, value: String, color: Int = R.color.muted, onClick: (() -> Unit)? = null) {
            if (box.childCount > 0) box.addView(divider(dp(14)))
            box.addView(row(name, null, text(14f, col(color)).apply {
                text = value; gravity = Gravity.END; maxWidth = dp(190); setLineSpacing(0f, 1.15f)
            }, onClick))
        }
        val old = b.installed
        val new = b.info.versionName.orEmpty().ifEmpty { "unknown" }
        line("Version", when {
            old == null -> new
            Bundle.code(old) == Bundle.code(b.info) -> "$new, already installed"
            else -> "${old.versionName.orEmpty()} → $new"
        })
        if (b.problem == null) line("This phone", "Compatible", R.color.good) else line("This phone", b.problem.title, R.color.bad)
        if (b.parts.isNotEmpty()) line("Parts for this phone", summary(b), R.color.accent) { chooseParts(b) }
        if (b.obb.isNotEmpty()) line("Game data (OBB)", size(b.obbSize))
        line("Install size", size(b.installSize + b.obbSize))
        when (PlayStore.way(this, b)) {
            PlayStore.Way.OFF -> { }
            PlayStore.Way.NONE -> line("Install as Play Store", "Needs Shizuku", R.color.warn) {
                if (!Shell.ask(this)) Toast.makeText(this, "Install the Shizuku app first", Toast.LENGTH_LONG).show()
            }
            else -> line("Install as Play Store", "On", R.color.good)
        }
        val free = Installer.freeSpace()
        line("Free space", size(free), if (free < b.spaceNeeded) R.color.bad else R.color.muted)
        body.addView(box, cardParams())

        b.problem?.let { note(it.help, R.color.bad) }
        val asks = Bundle.sensitive(b.info)
        if (asks.isNotEmpty()) note("Asks for: " + asks.joinToString(", "), R.color.warn)
        if (b.obb.isNotEmpty() && !Phone.canReadFiles(this)) {
            note("Its game data can only be copied with all files access.", R.color.warn)
            body.addView(plainButton("Allow all files access") { Phone.askFiles(this) }, button())
        }

        if (!Phone.canInstall(this)) {
            note("Android needs your permission before this app may install others.", R.color.muted)
            body.addView(mainButton("Allow installing") { Phone.askInstall(this) }, button())
        } else {
            body.addView(mainButton(when {
                b.problem != null -> "Try anyway"
                old == null -> "Install"
                Bundle.code(old) == Bundle.code(b.info) -> "Install again"
                else -> "Update"
            }) { Installer.start(this, b) }, button().apply { topMargin = dp(20) })
        }
        if (b.problem === Problems.signature || b.problem === Problems.downgrade) uninstallButton(b)
    }

    private fun summary(b: Bundle): String {
        val on = b.parts.filter { it.file in b.chosen }
        val rest = on.count { it.kind == Splits.Kind.FEATURE }
        val names = on.filter { it.kind != Splits.Kind.FEATURE }.map { Splits.describe(it) }.distinct()
        return (names + if (rest > 0) listOf("$rest more") else emptyList()).joinToString(", ").ifEmpty { "None" }
    }

    private fun chooseParts(b: Bundle) {
        val on = b.chosen.toMutableSet()
        sheet { close ->
            addView(sheetHead(null, "Parts to install", "The parts for this phone are already chosen."))
            val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            for (p in b.parts) {
                val t = Toggle(context, p.file in on)
                list.addView(row(Splits.describe(p).ifEmpty { p.file }, null, t) {
                    t.on = !t.on
                    if (t.on) on += p.file else on -= p.file
                })
            }
            val tall = minOf(dp(60) * b.parts.size, resources.displayMetrics.heightPixels / 2)
            addView(android.widget.ScrollView(context).apply { addView(list) }, LinearLayout.LayoutParams(MATCH_PARENT, tall))
            addView(mainButton("Done") { b.chosen = on; close(); show() }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                topMargin = dp(10); marginStart = dp(8); marginEnd = dp(8); bottomMargin = dp(4)
            })
        }
    }

    private fun note(s: String, color: Int) = body.addView(text(14f, col(color)).apply {
        text = s; setLineSpacing(0f, 1.15f); setPadding(dp(6), dp(16), dp(6), 0)
    })

    private fun waiting(s: String) {
        body.addView(ProgressBar(this).apply { indeterminateTintList = ColorStateList.valueOf(col(R.color.accent)) },
            LinearLayout.LayoutParams(dp(40), dp(40)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(28) })
        body.addView(text(15f, col(R.color.muted)).apply { text = s; gravity = Gravity.CENTER; setPadding(0, dp(16), 0, dp(16)) },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    private fun progress() {
        val box = card()
        barText = text(15f, col(R.color.on_surface)).also { box.addView(it) }
        bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            progressTintList = ColorStateList.valueOf(col(R.color.accent))
        }.also { box.addView(it, LinearLayout.LayoutParams(MATCH_PARENT, dp(20)).apply { topMargin = dp(10) }) }
        body.addView(box, cardParams())
        note("Keep this screen open until it is finished.", R.color.muted)
    }

    private fun moveBar(s: Installer.State.Copying) {
        val part = if (s.total <= 0) 0.0 else s.done.toDouble() / s.total
        bar?.progress = (part * 1000).toInt()
        barText?.text = (if (s.obb) "Copying game data" else "Preparing the app") + "  ${(part * 100).toInt()}%"
    }

    private fun message(icon: Int, title: String, help: String, good: Boolean = false) {
        val box = card().apply { gravity = Gravity.CENTER_HORIZONTAL }
        box.addView(ImageView(this).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(col(if (good) R.color.good else R.color.bad))
            background = Ui.round(col(R.color.chip), dpf(28f))
            scaleType = ImageView.ScaleType.CENTER
        }, LinearLayout.LayoutParams(dp(56), dp(56)))
        box.addView(text(19f, col(R.color.on_surface), true).apply { text = title; gravity = Gravity.CENTER; setPadding(0, dp(16), 0, 0) })
        box.addView(text(15f, col(R.color.muted)).apply {
            text = help; gravity = Gravity.CENTER; setLineSpacing(0f, 1.15f); setPadding(0, dp(8), 0, 0)
        })
        body.addView(box, cardParams())
    }

    private fun done(b: Bundle) {
        head(b)
        message(R.drawable.ic_check, "Installed", b.label + " " + b.info.versionName.orEmpty() + " is ready.", good = true)
        when (Installer.marked) {
            true -> note("Android lists the Play Store as its installer.", R.color.good)
            false -> note("Android did not list the Play Store as its installer. On this phone that needs Shizuku.", R.color.warn)
            null -> { }
        }
        packageManager.getLaunchIntentForPackage(b.pkg)?.let { i ->
            body.addView(mainButton("Open") { try { startActivity(i) } catch (_: Exception) { } }, button())
        }
        body.addView(plainButton("Close") { finish() }, button())
    }

    private fun failed(b: Bundle, s: Installer.State.Failed) {
        head(b)
        message(R.drawable.ic_close, s.problem.title, s.problem.help)
        body.addView(mainButton("Try again") {
            if (s.appInstalled) Installer.copyObb(this, b) else Installer.start(this, b)
        }, button())
        if (s.problem === Problems.signature || s.problem === Problems.downgrade) uninstallButton(b)
        if (s.appInstalled && !Phone.canReadFiles(this))
            body.addView(plainButton("Allow all files access") { Phone.askFiles(this) }, button())
        body.addView(plainButton("Close") { finish() }, button())
    }

    private fun uninstallButton(b: Bundle) = body.addView(plainButton("Uninstall the installed app") {
        startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:" + b.pkg)))
        // the details are read again when the person comes back
        reload = true
    }, button())

    private var reload = false

    override fun onRestart() {
        super.onRestart()
        if (reload && !Installer.busy) { reload = false; current = null; Installer.reset(); load(intent) }
    }

    private companion object {
        const val REQ_SYSTEM = 3
        /** The file the running or finished install belongs to. */
        var current: Uri? = null
        /** Two files are never unpacked into the cache at the same time. */
        val lock = Any()
    }
}
