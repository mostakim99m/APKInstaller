package com.apkinstaller.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import java.io.File
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** What the app needs from the phone: its two permissions, the files on it, the installed apps. */
object Phone {
    fun canInstall(c: Context) = c.packageManager.canRequestPackageInstalls()

    fun canReadFiles(c: Context) = if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else c.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    fun askInstall(a: Activity) = open(a, Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Settings.ACTION_SECURITY_SETTINGS)

    fun askFiles(a: Activity) {
        if (Build.VERSION.SDK_INT >= 30)
            open(a, Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
        else a.requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 9)
    }

    private fun open(a: Activity, action: String, fallback: String) {
        try { a.startActivity(Intent(action, Uri.parse("package:" + a.packageName))) }
        catch (_: Exception) { try { a.startActivity(Intent(fallback)) } catch (_: Exception) { } }
    }

    /** Every APK, XAPK, APKM and APKS on the phone, newest first. Slow. */
    fun files(): List<File> {
        val root = Environment.getExternalStorageDirectory()
        val skip = File(root, "Android")
        return root.walkTopDown().maxDepth(8)
            .onEnter { it != skip && (it == root || !it.name.startsWith(".")) }
            .filter { it.isFile && it.extension.lowercase() in Bundle.EXTENSIONS }
            .toList().sortedByDescending { it.lastModified() }
    }

    class App(val info: ApplicationInfo, val label: String, val version: String, val updated: Long) {
        val pkg: String get() = info.packageName
        val apks: List<File> get() = (listOf(info.sourceDir) + info.splitSourceDirs.orEmpty()).map { File(it) }
        val size = apks.sumOf { it.length() }
        val bundle get() = info.splitSourceDirs?.isNotEmpty() == true
        val kind get() = if (bundle) "APKS" else "APK"
    }

    /** The apps the person installed. Slow. */
    fun apps(c: Context): List<App> {
        val pm = c.packageManager
        return pm.getInstalledPackages(0).mapNotNull { p ->
            val a = p.applicationInfo ?: return@mapNotNull null
            val system = a.flags and ApplicationInfo.FLAG_SYSTEM != 0 && a.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP == 0
            if (system || p.packageName == c.packageName) null
            else App(a, a.loadLabel(pm).toString(), p.versionName.orEmpty(), p.lastUpdateTime)
        }.sortedBy { it.label.lowercase() }
    }

    fun app(c: Context, pkg: String): App? = try {
        val p = c.packageManager.getPackageInfo(pkg, 0)
        p.applicationInfo?.let { App(it, it.loadLabel(c.packageManager).toString(), p.versionName.orEmpty(), p.lastUpdateTime) }
    } catch (_: Exception) { null }

    /** Who installed the app, by name. */
    fun source(c: Context, pkg: String): String {
        val pm = c.packageManager
        val from = try {
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT >= 30) pm.getInstallSourceInfo(pkg).installingPackageName else pm.getInstallerPackageName(pkg)
        } catch (_: Exception) { null }
        return when {
            from == null -> "Unknown"
            from == PlayStore.PACKAGE -> "Play Store"
            from.endsWith(".packageinstaller") -> "A file"
            else -> try { pm.getApplicationLabel(pm.getApplicationInfo(from, 0)).toString() } catch (_: Exception) { from }
        }
    }

    val ANDROID = mapOf(21 to "5.0", 22 to "5.1", 23 to "6", 24 to "7.0", 25 to "7.1", 26 to "8.0", 27 to "8.1", 28 to "9", 29 to "10",
        30 to "11", 31 to "12", 32 to "12L", 33 to "13", 34 to "14", 35 to "15", 36 to "16")

    /** Saves an installed app: one APK as it is, an app in parts as an APKS that this app can open. */
    fun save(app: App, out: OutputStream) {
        if (!app.bundle) { app.apks[0].inputStream().use { it.copyTo(out, 1 shl 17) }; return }
        ZipOutputStream(out).use { z ->
            z.setLevel(Deflater.NO_COMPRESSION) // APKs are compressed already
            app.apks.forEachIndexed { i, f ->
                z.putNextEntry(ZipEntry(if (i == 0) "base.apk" else f.name))
                f.inputStream().use { it.copyTo(z, 1 shl 17) }
                z.closeEntry()
            }
        }
    }
}
