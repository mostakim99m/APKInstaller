package com.apkinstaller.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.net.Uri
import android.provider.Settings
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import com.apkinstaller.app.Ui.col
import com.apkinstaller.app.Ui.dp
import com.apkinstaller.app.Ui.dpf
import com.apkinstaller.app.Ui.ripple
import com.apkinstaller.app.Ui.text
import java.util.Date

/** Everything about one installed app, and what can be done with it. */
class AppActivity : Page() {

    private lateinit var body: LinearLayout

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        scaffold("App info", null, back = true, action = null)
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(body, cardParams())
    }

    override fun refresh() {
        val pkg = intent.getStringExtra(PKG)
        val a = pkg?.let { Phone.app(this, it) } ?: return finish() // uninstalled meanwhile
        val info = try {
            packageManager.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS or Bundle.signingFlag())
        } catch (_: Exception) { return finish() }
        body.removeAllViews()
        head(a)
        actions(a)
        about(a, info)
        permissions(info)
        technical(a, info)
    }

    private fun head(a: Phone.App) {
        body.addView(ImageView(this).apply { setImageDrawable(packageManager.getApplicationIcon(a.info)) },
            LinearLayout.LayoutParams(dp(84), dp(84)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(12) })
        body.addView(text(24f, col(R.color.on_surface), true).apply { text = a.label; gravity = Gravity.CENTER; setPadding(0, dp(16), 0, 0) }, cardParams())
        body.addView(text(14f, col(R.color.muted)).apply {
            text = listOf(a.version, size(a.size)).filter { it.isNotEmpty() }.joinToString(" · "); gravity = Gravity.CENTER; setPadding(0, dp(6), 0, dp(20))
        }, cardParams())
    }

    private fun actions(a: Phone.App) {
        val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false }
        fun tile(icon: Int, name: String, danger: Boolean = false, run: () -> Unit) {
            val color = col(if (danger) R.color.bad else R.color.accent)
            line.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = ripple(Ui.round(col(R.color.surface), dpf(20f)), dpf(20f))
                contentDescription = name
                addView(ImageView(context).apply {
                    setImageResource(icon); imageTintList = ColorStateList.valueOf(color); scaleType = ImageView.ScaleType.CENTER
                }, LinearLayout.LayoutParams(MATCH_PARENT, dp(26)))
                addView(text(12f, col(if (danger) R.color.bad else R.color.on_surface), true).apply {
                    text = name; gravity = Gravity.CENTER; setPadding(0, dp(7), 0, 0)
                }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                setOnClickListener { safely(run) }
            }, LinearLayout.LayoutParams(0, dp(76), 1f).apply { if (line.childCount > 0) marginStart = dp(8) })
        }
        packageManager.getLaunchIntentForPackage(a.pkg)?.let { i -> tile(R.drawable.ic_open, "Open") { startActivity(i) } }
        tile(R.drawable.ic_save, "Save " + a.kind) { askSave(a) }
        tile(R.drawable.ic_settings, "Settings") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + a.pkg)))
        }
        tile(R.drawable.ic_delete, "Uninstall", danger = true) { startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.pkg))) }
        body.addView(line, cardParams())
    }

    private fun about(a: Phone.App, p: PackageInfo) = lines("About",
        Triple("Version", a.version + " (" + Bundle.code(p) + ")", null),
        Triple("Installed from", Phone.source(this, a.pkg), null),
        Triple("First installed", date(p.firstInstallTime), null),
        Triple("Last updated", date(p.lastUpdateTime), null),
        Triple("Size", size(a.size) + if (a.bundle) ", ${a.apks.size} parts" else "", null))

    private fun permissions(p: PackageInfo) {
        val names = p.requestedPermissions.orEmpty().toList()
        val flags = p.requestedPermissionsFlags ?: IntArray(0)
        val given = names.filterIndexed { i, _ -> (flags.getOrElse(i) { 0 } and PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0 }
            .map { it.substringAfterLast('.') }.toSet()
        val box = box("Permissions")
        for (label in Bundle.sensitive(p)) {
            val asks = Bundle.SENSITIVE.first { it.first == label }.second
            // these are switched in the phone's settings, and Android does not tell other apps how they are set
            val special = asks.any { it in SPECIAL }
            val on = asks.any { it in given }
            add(box, row(label.replaceFirstChar { it.uppercase() }, null, text(14f, col(if (special) R.color.muted else if (on) R.color.warn else R.color.good)).apply {
                text = if (special) "Asks for it" else if (on) "Allowed" else "Not allowed"
            }, null))
        }
        add(box, row("All permissions", null, text(14f, col(R.color.accent), true).apply { text = names.size.toString() },
            if (names.isEmpty()) null else ({
                popup { close ->
                    addView(popupHead(null, "All permissions", "What this app may ask Android for"))
                    val list = text(14f, col(R.color.on_surface)).apply {
                        text = names.map { it.substringAfterLast('.').replace('_', ' ').lowercase().replaceFirstChar { c -> c.uppercase() } }
                            .distinct().sorted().joinToString("\n")
                        setLineSpacing(dpf(8f), 1f); setPadding(dp(14), 0, dp(14), dp(8))
                    }
                    val tall = minOf(dp(28) * names.size + dp(16), resources.displayMetrics.heightPixels / 2)
                    addView(ScrollView(context).apply { addView(list) }, LinearLayout.LayoutParams(MATCH_PARENT, tall))
                    addView(mainButton("Close") { close() }, cardParams().apply { topMargin = dp(10); marginStart = dp(8); marginEnd = dp(8); bottomMargin = dp(4) })
                }
            })))
    }

    private fun technical(a: Phone.App, p: PackageInfo) {
        val key = Bundle.fingerprint(p)
        lines("Technical",
            Triple("Package", a.pkg) { copy("Package name", a.pkg) },
            Triple("Made for", android(a.info.targetSdkVersion), null),
            Triple("Needs at least", android(a.info.minSdkVersion), null),
            Triple("Signature", key?.take(23)?.plus("…") ?: "Unknown", key?.let { { copy("Signature (SHA-256)", it) } }))
        body.addView(text(13f, col(R.color.muted)).apply { text = "Tap the package or signature to copy it."; setPadding(dp(6), dp(12), dp(6), 0) })
    }

    private fun box(title: String): LinearLayout {
        body.addView(section(title, null))
        return card().apply { setPadding(dp(6), dp(6), dp(6), dp(6)) }.also { body.addView(it, cardParams()) }
    }

    private fun add(box: LinearLayout, v: View) {
        if (box.childCount > 0) box.addView(divider(dp(14)))
        box.addView(v)
    }

    private fun lines(title: String, vararg l: Triple<String, String, (() -> Unit)?>) {
        val b = box(title)
        for ((name, value, click) in l) add(b, row(name, null, text(14f, col(if (click != null) R.color.accent else R.color.muted)).apply {
            text = value; gravity = Gravity.END; maxWidth = dp(190); setLineSpacing(0f, 1.15f)
        }, click))
    }

    private fun date(t: Long) = DateFormat.getMediumDateFormat(this).format(Date(t))

    private fun android(api: Int) = (Phone.ANDROID[api]?.let { "Android $it" } ?: "Android") + " (API $api)"

    private fun copy(what: String, s: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(what, s))
        Toast.makeText(this, "$what copied", Toast.LENGTH_SHORT).show()
    }

    companion object {
        const val PKG = "pkg"
        private val SPECIAL = setOf("MANAGE_EXTERNAL_STORAGE", "SYSTEM_ALERT_WINDOW", "REQUEST_INSTALL_PACKAGES")
    }
}
