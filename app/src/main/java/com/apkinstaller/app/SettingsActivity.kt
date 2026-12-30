package com.apkinstaller.app

import android.os.Build
import android.widget.LinearLayout
import android.widget.Toast
import com.apkinstaller.app.Ui.col
import com.apkinstaller.app.Ui.dp
import com.apkinstaller.app.Ui.text
import rikka.shizuku.Shizuku

/** Settings: the two permissions, and who made the app. */
class SettingsActivity : Page() {

    private lateinit var box: LinearLayout
    private lateinit var play: LinearLayout
    private val answered = Shizuku.OnRequestPermissionResultListener { _, _ -> runOnUiThread { refresh() } }

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        Shizuku.addRequestPermissionResultListener(answered)
        scaffold("Settings", null, back = true, action = null)
        page.addView(section("Permissions", "Android may close the app for a moment when you change one of these."))
        box = card().apply { setPadding(dp(6), dp(6), dp(6), dp(6)) }
        page.addView(box, cardParams())
        page.addView(section("Install as Play Store", "Android lists the Play Store as the installer of the apps you install here. " +
            "Some apps, for example in Android Auto, check this. It does not get past license checks or Play Integrity."))
        play = card().apply { setPadding(dp(6), dp(6), dp(6), dp(6)) }
        page.addView(play, cardParams())
        footer()
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(answered)
        super.onDestroy()
    }

    private fun fillPlay() {
        play.removeAllViews()
        val on = PlayStore.on(this)
        play.addView(row("Install as Play Store", if (on) "On" else "Off", Toggle(this, on)) { PlayStore.set(this, !on); refresh() })
        if (!on) return
        play.addView(divider(dp(14)))
        val ready = Shell.ready()
        val state = if (ready) "Ready" else if (Shell.running()) "Allow" else "Open"
        play.addView(row("Shizuku", when {
            ready -> "Used for every install; Android's question is skipped"
            Build.VERSION.SDK_INT >= 34 -> "Needed on this Android version. No root needed."
            else -> "Needed for apps in parts (most XAPK and APKM files). No root needed."
        }, text(14f, col(if (ready) R.color.good else R.color.accent), true).apply { text = state }) {
            if (!ready && !Shell.ask(this)) Toast.makeText(this, "Install the Shizuku app first", Toast.LENGTH_LONG).show()
        })
    }

    override fun refresh() {
        fillPlay()
        box.removeAllViews()
        fun line(name: String, note: String, on: Boolean, ask: () -> Unit) = box.addView(row(name, note,
            text(14f, col(if (on) R.color.good else R.color.accent), true).apply { text = if (on) "Allowed" else "Allow" }, ask))
        line("Install apps", "Needed for every install", Phone.canInstall(this)) { Phone.askInstall(this) }
        box.addView(divider(dp(14)))
        line("All files access", "Optional: finds the files on your phone and copies game data (OBB)", Phone.canReadFiles(this)) { Phone.askFiles(this) }
    }
}
