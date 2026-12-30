package com.apkinstaller.app

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import org.json.JSONObject

/** An opened APK, XAPK, APKM or APKS file: what is inside and how it fits this phone. */
class Bundle private constructor(
    val fileName: String,
    val type: String,
    val size: Long,
    val zip: Zip,
    /** The main APK as a file the system can read. */
    val base: File,
    /** The other APKs of a bundle; empty for a plain APK. */
    val parts: List<Splits.Part>,
    /** The parts to install, changed by the person on the details screen. */
    var chosen: Set<String>,
    val obb: List<Zip.Entry>,
    val info: PackageInfo,
    val label: String,
    val icon: Drawable?,
    val installed: PackageInfo?,
    /** Why it can not be installed; null when all is well. */
    val problem: Problem?,
) : Closeable {
    val pkg: String get() = info.packageName
    val obbSize get() = obb.sumOf { it.size }
    fun chosenEntries() = chosen.mapNotNull { zip[it] }
    val installSize get() = base.length() + chosenEntries().sumOf { it.size }
    /** Installing needs room for the copy and for the app itself. */
    val spaceNeeded get() = installSize * 2 + obbSize

    override fun close() = zip.close()

    companion object {
        val EXTENSIONS = listOf("apk", "xapk", "apkm", "apks")

        fun nameOf(c: Context, uri: Uri): String {
            if (uri.scheme == "file") return uri.lastPathSegment ?: "app.apk"
            val name = try {
                c.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { if (it.moveToFirst()) it.getString(0) else null }
            } catch (_: Exception) { null }
            return name ?: uri.lastPathSegment?.substringAfterLast('/') ?: "app.apk"
        }

        /** Reads the file; slow, never call it on the main thread. */
        fun open(c: Context, uri: Uri): Bundle {
            val dir = File(c.cacheDir, "open").apply { deleteRecursively(); mkdirs() }
            val pfd = try { c.contentResolver.openFileDescriptor(uri, "r") } catch (e: Exception) {
                throw IOException("The file can not be opened. Choose it again.", e)
            } ?: throw IOException("The file can not be opened. Choose it again.")
            var ch = ParcelFileDescriptor.AutoCloseInputStream(pfd).channel
            // files that come from the cloud are a pipe: there the file is copied first
            val seekable = try { ch.position(0); ch.size() > 0 } catch (_: Exception) { false }
            if (!seekable) {
                ch.close()
                val copy = File(dir, "copy")
                (c.contentResolver.openInputStream(uri) ?: throw IOException("The file can not be opened. Choose it again."))
                    .use { i -> copy.outputStream().use { i.copyTo(it, 1 shl 17) } }
                ch = FileInputStream(copy).channel
            }
            val zip = try { Zip(ch) } catch (e: Throwable) {
                ch.close()
                throw IOException("This is not a complete APK, XAPK or APKM file. It may be damaged, " +
                    "or an old encrypted APKM that only its own app can open.", e)
            }
            try { return read(c, nameOf(c, uri), ch.size(), zip, dir) } catch (e: Throwable) { zip.close(); throw e }
        }

        private fun read(c: Context, name: String, size: Long, zip: Zip, dir: File): Bundle {
            val base = File(dir, "base.apk")
            val pm = c.packageManager
            val parts: List<Splits.Part>
            val baseEntry: Zip.Entry?
            var title: String? = null
            if (zip["AndroidManifest.xml"] != null) {
                baseEntry = null
                parts = emptyList()
                base.outputStream().use { o -> zip.whole().use { it.copyTo(o, 1 shl 17) } }
            } else {
                val apks = zip.entries.filter { it.name.endsWith(".apk", true) && !it.isDir && !it.name.startsWith("__MACOSX") }
                if (apks.isEmpty()) throw IOException("There is no Android app in this file.")
                val json = (zip["manifest.json"] ?: zip["info.json"])?.let {
                    try { JSONObject(zip.text(it)) } catch (_: Exception) { null }
                }
                title = json?.optString("name")?.ifEmpty { null } ?: json?.optString("app_name")?.ifEmpty { null }
                val listed = json?.optJSONArray("split_apks")
                val named = listed?.let { a ->
                    (0 until a.length()).mapNotNull { a.optJSONObject(it) }.firstOrNull { it.optString("id") == "base" }?.optString("file")
                }
                val universal = apks.firstOrNull { it.fileName == "universal.apk" }
                if (universal == null && zip["toc.pb"] != null)
                    throw IOException("This APKS was made by bundletool for computers. Export it as a universal APK, or use an XAPK or APKM.")
                val pkg = json?.optString("package_name")?.ifEmpty { null }
                val baseName = universal?.name ?: Splits.base(apks.map { it.name to it.size }, named, pkg)
                    ?: throw IOException("The main APK is missing from this file.")
                baseEntry = zip[baseName]!!
                parts = if (universal != null) emptyList() else apks.filter { it.name != baseName }.map { Splits.part(it.name) }
                base.outputStream().use { zip.copy(baseEntry, it) }
            }

            val info = archive(pm, base) ?: throw IOException("Android can not read this app. The file may be damaged.")
            info.applicationInfo?.let { it.sourceDir = base.path; it.publicSourceDir = base.path }
            val label = info.applicationInfo?.let { a ->
                try { pm.getApplicationLabel(a).toString() } catch (_: Exception) { null }
            }?.takeIf { it.isNotBlank() && it != info.packageName } ?: title ?: info.packageName
            val icon = info.applicationInfo?.let { try { pm.getApplicationIcon(it) } catch (_: Exception) { null } }
            val installed = try { pm.getPackageInfo(info.packageName, signingFlag()) } catch (_: Exception) { null }

            val locales = c.resources.configuration.locales
            val choice = Splits.choose(parts, Build.SUPPORTED_ABIS.toList(), c.resources.displayMetrics.densityDpi,
                (0 until locales.size()).map { locales[it].language })
            val obb = zip.entries.filter { it.name.endsWith(".obb", true) && !it.isDir }
            val type = if (baseEntry == null) "APK" else name.substringAfterLast('.', "").uppercase()
                .takeIf { it in listOf("XAPK", "APKM", "APKS") } ?: "Bundle"
            return Bundle(name, type, size, zip, base, parts, choice.files, obb, info, label, icon, installed,
                check(pm, info, installed, choice.missingAbi))
        }

        @Suppress("DEPRECATION")
        fun signingFlag() = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

        private fun archive(pm: PackageManager, f: File): PackageInfo? =
            pm.getPackageArchiveInfo(f.path, PackageManager.GET_PERMISSIONS or PackageManager.GET_PROVIDERS or signingFlag())
                ?: pm.getPackageArchiveInfo(f.path, PackageManager.GET_PERMISSIONS)

        private fun check(pm: PackageManager, new: PackageInfo, old: PackageInfo?, missingAbi: Boolean): Problem? {
            val app = new.applicationInfo
            if (app != null && app.minSdkVersion > Build.VERSION.SDK_INT)
                return Problem("Android is too old", "This app needs Android API ${app.minSdkVersion}; this phone has API ${Build.VERSION.SDK_INT}.")
            if (missingAbi) return Problems.cpu
            val oldest = when { Build.VERSION.SDK_INT >= 35 -> 24; Build.VERSION.SDK_INT == 34 -> 23; else -> 0 }
            clash(pm, new)?.let { return Problems.clash(it) }
            if (old == null) return if (app != null && app.targetSdkVersion < oldest) Problems.tooOld else null
            val a = signers(new)
            val b = signers(old)
            if (a.isNotEmpty() && b.isNotEmpty() && a.none { it in b }) return Problems.signature
            if (code(new) < code(old)) return Problems.downgrade
            return null
        }

        /** The installed app that already owns one of this app's internal names; Android would refuse the install. */
        private fun clash(pm: PackageManager, new: PackageInfo): String? {
            for (name in new.providers.orEmpty().flatMap { it.authority.orEmpty().split(';') }) {
                val owner = (if (name.isEmpty()) null else pm.resolveContentProvider(name, PackageManager.MATCH_DISABLED_COMPONENTS))?.packageName
                if (owner != null && owner != new.packageName) return owner
            }
            for (perm in new.permissions.orEmpty()) {
                val owner = try { pm.getPermissionInfo(perm.name, 0).packageName } catch (_: Exception) { null }
                if (owner == null || owner == new.packageName || owner == "android") continue
                // apps with the same key may share a permission
                val theirs = try { signers(pm.getPackageInfo(owner, signingFlag())) } catch (_: Exception) { continue }
                if (signers(new).none { it in theirs }) return owner
            }
            return null
        }

        /** SHA-256 of the app's current key, the way keytool and apksigner show it. */
        @Suppress("DEPRECATION")
        fun fingerprint(p: PackageInfo): String? {
            val key = (if (Build.VERSION.SDK_INT >= 28) p.signingInfo?.apkContentsSigners else p.signatures)?.firstOrNull() ?: return null
            return java.security.MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString(":") { "%02X".format(it) }
        }

        /** Every key the app was ever signed with, so a changed key is not taken for a stranger's. */
        @Suppress("DEPRECATION")
        private fun signers(p: PackageInfo): Set<String> {
            val all = if (Build.VERSION.SDK_INT >= 28) p.signingInfo?.let {
                if (it.hasMultipleSigners()) it.apkContentsSigners else it.signingCertificateHistory
            } else p.signatures
            return all.orEmpty().filterNotNull().map { it.toCharsString() }.toSet()
        }

        @Suppress("DEPRECATION")
        fun code(p: PackageInfo): Long = if (Build.VERSION.SDK_INT >= 28) p.longVersionCode else p.versionCode.toLong()

        val SENSITIVE = listOf("SMS" to listOf("READ_SMS", "SEND_SMS", "RECEIVE_SMS"), "contacts" to listOf("READ_CONTACTS"),
                "call history" to listOf("READ_CALL_LOG"), "location" to listOf("ACCESS_FINE_LOCATION"),
                "microphone" to listOf("RECORD_AUDIO"), "camera" to listOf("CAMERA"),
                "all files" to listOf("MANAGE_EXTERNAL_STORAGE"), "drawing over other apps" to listOf("SYSTEM_ALERT_WINDOW"),
                "installing other apps" to listOf("REQUEST_INSTALL_PACKAGES"))

        /** Permissions worth a second look, in plain words. */
        fun sensitive(p: PackageInfo): List<String> {
            val asked = p.requestedPermissions.orEmpty().map { it.substringAfterLast('.') }.toSet()
            return SENSITIVE
                .filter { (_, names) -> names.any { it in asked } }.map { it.first }
        }
    }
}
