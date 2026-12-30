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
