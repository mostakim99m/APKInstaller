package com.apkinstaller.app

import android.content.Intent
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.apkinstaller.app.Ui.col
import com.apkinstaller.app.Ui.dp
import com.apkinstaller.app.Ui.text
import kotlin.concurrent.thread

/** One file: its details first, then the progress and the result of the install. */
class InstallActivity : Page() {

    private lateinit var body: LinearLayout
    private var bundle: Bundle? = null
    private var error: String? = null
    private var ring: Ring? = null
    private var stageOf: Any? = null
    private lateinit var nameText: TextView
    private lateinit var stepText: TextView
    private lateinit var helpText: TextView
    private lateinit var stageEnd: LinearLayout
    /** Where notes and buttons go: the details, or the space under the ring. */
    private lateinit var into: LinearLayout
    private var visible = false
    /** Android's question was opened and is gone again. */
    private var answered = false
    private var noAnswer = false
    private val tooLong = Runnable {
        if (Installer.state === Installer.State.Confirm) { noAnswer = true; show() }
    }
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
        if (Installer.state === Installer.State.Confirm && Installer.confirmShown && !answered) {
            answered = true // back from Android's question; a big app may still need a while
            body.postDelayed(tooLong, 12_000L + (Installer.bundle?.installSize ?: 0L) / 20_000L)
        }
        Installer.listener = { show() }
        show()
    }

    override fun onPause() {
        visible = false
        super.onPause()
    }

    override fun onDestroy() {
        body.removeCallbacks(tooLong)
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

        when {
            error != null -> stage(this, getDrawable(R.drawable.ic_files), "Can not open this file", Ring.Mode.FAILED, null, error!!) {
                into.addView(plainButton("Close") { finish() }, button())
            }
            b == null -> stage(this, getDrawable(R.drawable.ic_files), "Reading the file…", Ring.Mode.WAIT, null, null) { }
            !mine || s === Installer.State.Idle -> {
                ring = null
                body.removeAllViews()
                into = body
                details(b)
            }
            s is Installer.State.Copying -> {
                val part = if (s.total <= 0) 0f else s.done.toFloat() / s.total
                stage(b, b.icon, b.label, Ring.Mode.PROGRESS, (if (s.obb) "Copying game data" else "Preparing") + "  ${(part * 100).toInt()}%",
                    "Keep this screen open until it is finished.", part) { }
            }
            s === Installer.State.Finishing -> stage(b, b.icon, b.label, Ring.Mode.WAIT, "Checking and installing", null) { }
            s === Installer.State.Confirm -> {
                // Android says at once when the question was cancelled, and then the page offers Install again.
                // The buttons here are only for a question that went away without any answer.
                stage(b, b.icon, b.label, Ring.Mode.WAIT, if (answered) "Installing" else "Waiting for your answer",
                    if (noAnswer) "This takes long. If you closed Android's question without answering, tap Install." else null) {
                    if (noAnswer) {
                        into.addView(mainButton("Install") { ask() }, button())
                        into.addView(plainButton("Cancel") { Installer.cancel(this) }, button())
                    }
                }
                if (!Installer.confirmShown && visible) ask()
            }
            s === Installer.State.Done -> done(b)
            s is Installer.State.Failed -> failed(b, s)
        }
    }

    /**
     * The ring with the app's icon, the name, the step it is at and what to know or do.
     * The ring stays the same view from step to step, so it moves on instead of starting again.
     */
    private fun stage(of: Any, icon: Drawable?, name: String, mode: Ring.Mode, step: String?, help: String?, part: Float = 0f, buttons: () -> Unit) {
        if (ring == null || stageOf !== of) {
            stageOf = of
            body.removeAllViews()
            if (of === this) icon?.mutate()?.setTint(col(R.color.muted))
            ring = Ring(this, icon ?: getDrawable(android.R.drawable.sym_def_app_icon))
            body.addView(ring, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(28) })
            nameText = text(22f, col(R.color.on_surface), true).apply { gravity = Gravity.CENTER; setPadding(dp(8), dp(24), dp(8), 0) }
            stepText = text(16f, col(R.color.accent), true).apply { gravity = Gravity.CENTER; setPadding(dp(8), dp(10), dp(8), 0) }
            helpText = text(15f, col(R.color.muted)).apply { gravity = Gravity.CENTER; setLineSpacing(0f, 1.15f); setPadding(dp(12), dp(10), dp(12), 0) }
            for (t in listOf(nameText, stepText, helpText)) body.addView(t, cardParams())
            stageEnd = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(16), 0, 0) }
            body.addView(stageEnd, cardParams())
        }
        ring?.mode = mode
        ring?.part = part
        nameText.text = name
        stepText.text = step
        stepText.visibility = if (step == null) View.GONE else View.VISIBLE
        stepText.setTextColor(col(when (mode) { Ring.Mode.DONE -> R.color.good; Ring.Mode.FAILED -> R.color.bad; else -> R.color.accent }))
        // a screen reader says each new step, but not every percent
        stepText.accessibilityLiveRegion = if (mode == Ring.Mode.PROGRESS) View.ACCESSIBILITY_LIVE_REGION_NONE else View.ACCESSIBILITY_LIVE_REGION_POLITE
        helpText.text = help
        helpText.visibility = if (help == null) View.GONE else View.VISIBLE
        stageEnd.removeAllViews()
        into = stageEnd
        buttons()
    }

    private fun ask() {
        Installer.confirmShown = true
        answered = false
        noAnswer = false
        body.removeCallbacks(tooLong)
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

        b.problem?.let { note(help(it), R.color.bad) }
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
        ownerButton(b.problem)
    }

    private fun summary(b: Bundle): String {
        val on = b.parts.filter { it.file in b.chosen }
        val rest = on.count { it.kind == Splits.Kind.FEATURE }
        val names = on.filter { it.kind != Splits.Kind.FEATURE }.map { Splits.describe(it) }.distinct()
        return (names + if (rest > 0) listOf("$rest more") else emptyList()).joinToString(", ").ifEmpty { "None" }
    }

    private fun chooseParts(b: Bundle) {
        val on = b.chosen.toMutableSet()
        popup { close ->
            addView(popupHead(null, "Parts to install", "The parts for this phone are already chosen."))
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

    private fun note(s: String, color: Int) = into.addView(text(14f, col(color)).apply {
        text = s; setLineSpacing(0f, 1.15f); setPadding(dp(6), dp(16), dp(6), 0)
    })

    private fun done(b: Bundle) = stage(b, b.icon, b.label, Ring.Mode.DONE, "Installed", "Version " + b.info.versionName.orEmpty().ifEmpty { "unknown" }) {
        when (Installer.marked) {
            true -> note("Android lists the Play Store as its installer.", R.color.good)
            false -> note("Android did not list the Play Store as its installer. On this phone that needs Shizuku.", R.color.warn)
            null -> { }
        }
        packageManager.getLaunchIntentForPackage(b.pkg)?.let { i ->
            into.addView(mainButton("Open") { try { startActivity(i) } catch (_: Exception) { } }, button())
        }
        into.addView(plainButton("Close") { finish() }, button())
    }

    private fun failed(b: Bundle, s: Installer.State.Failed) = stage(b, b.icon, b.label, Ring.Mode.FAILED, s.problem.title, help(s.problem)) {
        into.addView(mainButton(if (s.problem === Problems.cancelled) "Install" else "Try again") {
            if (s.appInstalled) Installer.copyObb(this, b) else Installer.start(this, b)
        }, button())
        if (s.problem === Problems.signature || s.problem === Problems.downgrade) uninstallButton(b)
        ownerButton(s.problem)
        if (s.appInstalled && !Phone.canReadFiles(this))
            into.addView(plainButton("Allow all files access") { Phone.askFiles(this) }, button())
        into.addView(plainButton("Close") { finish() }, button())
    }

    /** The app in the way: its name, and its package because clones often share a name. */
    private fun help(p: Problem): String {
        val pkg = p.owner ?: return p.help
        return "In the way: " + (Phone.app(this, pkg)?.let { it.label + " (" + pkg + ")" } ?: pkg) + "\n\n" + p.help
    }

    private fun ownerButton(p: Problem?) {
        val a = p?.owner?.let { Phone.app(this, it) } ?: return
        into.addView(plainButton("See " + a.label) {
            startActivity(Intent(this, AppActivity::class.java).putExtra(AppActivity.PKG, a.pkg))
            reload = true
        }, button())
    }

    private fun uninstallButton(b: Bundle) = into.addView(plainButton("Uninstall the installed app") {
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
