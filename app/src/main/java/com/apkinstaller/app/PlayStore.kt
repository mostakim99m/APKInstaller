package com.apkinstaller.app

import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.Process
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.system.exitProcess
import rikka.shizuku.Shizuku

/**
 * "Install as Play Store": Android notes the Play Store as the app's installer. Two ways, neither needs root:
 * - Shizuku: every Android version and every file type.
 * - Android's own install screen: only Android 13 and older and only an app in one APK. Android 14, and
 *   newer security patches of 13, ignore the name there.
 */
object PlayStore {
    const val PACKAGE = "com.android.vending"

    enum class Way { OFF, SHIZUKU, SYSTEM, NONE }

    private fun prefs(c: Context) = c.getSharedPreferences("options", Context.MODE_PRIVATE)
    fun on(c: Context) = prefs(c).getBoolean("play", false)
    fun set(c: Context, on: Boolean) = prefs(c).edit().putBoolean("play", on).apply()

    fun way(c: Context, b: Bundle): Way = when {
        !on(c) -> Way.OFF
        Shell.ready() -> Way.SHIZUKU
        Build.VERSION.SDK_INT < 34 && b.chosen.isEmpty() -> Way.SYSTEM
        else -> Way.NONE
    }

    /** What Android really noted down; an older Android may have ignored the wish. */
    fun marked(c: Context, pkg: String): Boolean = try {
        val pm = c.packageManager
        @Suppress("DEPRECATION")
        PACKAGE == if (Build.VERSION.SDK_INT >= 30) pm.getInstallSourceInfo(pkg).installingPackageName else pm.getInstallerPackageName(pkg)
    } catch (_: Exception) { false }

    @Suppress("DEPRECATION")
    fun systemScreen(c: Context): Intent = Intent(Intent.ACTION_INSTALL_PACKAGE)
        .setData(Uri.parse("content://" + c.packageName + ".apk/base.apk"))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        .putExtra(Intent.EXTRA_INSTALLER_PACKAGE_NAME, PACKAGE)
        .putExtra(Intent.EXTRA_RETURN_RESULT, true)

    /** Installs through Shizuku. Returns null when it worked, else Android's error. */
    fun install(c: Context, b: Bundle, step: (Long) -> Unit, checking: () -> Unit): String? {
        val shell = Shell.connect(c)
        val user = (Process.myUid() / 100_000).toString()
        val made = shell.run(null, "cmd", "package", "install-create", "-r", "-i", PACKAGE, "--user", user, "-S", b.installSize.toString())
        val id = Regex("\\[(\\d+)]").find(made)?.groupValues?.get(1) ?: return made
        var finished = false
        try {
            fun send(name: String, size: Long, write: (OutputStream) -> Unit): String? {
                val (from, to) = ParcelFileDescriptor.createPipe()
                var broken: Throwable? = null
                val pump = thread(name = "pump") {
                    try { ParcelFileDescriptor.AutoCloseOutputStream(to).use(write) } catch (e: Throwable) { broken = e }
                }
                val said = from.use { shell.run(it, "cmd", "package", "install-write", "-S", size.toString(), id, name, "-") }
                pump.join()
                if (!said.startsWith("Success")) return said.ifEmpty { broken?.message ?: "Android gave no reason. Try again." }
                broken?.let { throw IOException(it.message, it) }
                return null
            }
            send("base.apk", b.base.length()) { o ->
                b.base.inputStream().use { i ->
                    val buf = ByteArray(1 shl 16)
                    while (true) { val n = i.read(buf); if (n < 0) break; o.write(buf, 0, n); step(n.toLong()) }
                }
            }?.let { return it }
            b.chosenEntries().forEachIndexed { n, e ->
                send("part$n.apk", e.size) { o -> b.zip.copy(e, o, step) }?.let { return it }
            }
            checking()
            val end = shell.run(null, "cmd", "package", "install-commit", id)
            finished = true
            return if (end.startsWith("Success")) null else end.ifEmpty { "Android gave no reason. Try again." }
        } finally {
            if (!finished) try { shell.run(null, "cmd", "package", "install-abandon", id) } catch (_: Exception) { }
        }
    }
}

/** Runs in a separate process started by Shizuku, with the shell user's rights. Shizuku creates it by name. */
class ShellService : Binder() {
    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean = when (code) {
        DESTROY -> exitProcess(0)
        RUN -> {
            data.enforceInterface(NAME)
            val input = if (data.readInt() == 1) data.readFileDescriptor() else null
            val command = data.createStringArrayList().orEmpty()
            val said = try {
                val p = ProcessBuilder(command).redirectErrorStream(true).start()
                val feed = thread {
                    try {
                        p.outputStream.use { o ->
                            if (input != null) ParcelFileDescriptor.AutoCloseInputStream(input).use { it.copyTo(o, 1 shl 16) }
                        }
                    } catch (_: IOException) { } // the command stopped reading: its own message says why
                }
                val text = p.inputStream.bufferedReader().readText().trim()
                p.waitFor()
                // a command that failed early must not leave the other side writing forever
                try { input?.close() } catch (_: IOException) { }
                feed.join(1000)
                text
            } catch (e: Exception) { e.message ?: "The command did not start" }
            reply?.writeNoException()
            reply?.writeString(said)
            true
        }
        else -> super.onTransact(code, data, reply, flags)
    }

    companion object {
        const val NAME = "com.apkinstaller.app.ShellService"
        const val RUN = IBinder.FIRST_CALL_TRANSACTION
        const val DESTROY = 16777115 // fixed by Shizuku
    }
}

/** The connection to [ShellService]. */
class Shell private constructor(private val binder: IBinder) {

    fun run(input: ParcelFileDescriptor?, vararg command: String): String {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(ShellService.NAME)
            data.writeInt(if (input != null) 1 else 0)
            if (input != null) data.writeFileDescriptor(input.fileDescriptor)
            data.writeStringList(command.toList())
            if (!binder.transact(ShellService.RUN, data, reply, 0)) throw IOException("Shizuku did not answer")
            reply.readException()
            return reply.readString().orEmpty()
        } catch (e: android.os.RemoteException) {
            throw IOException("Shizuku stopped. Start it again.", e)
        } finally { data.recycle(); reply.recycle() }
    }

    companion object {
        const val APP = "moe.shizuku.privileged.api"
        @Volatile private var open: Shell? = null

        fun running() = try { Shizuku.pingBinder() && !Shizuku.isPreV11() } catch (_: Exception) { false }

        fun ready() = running() && try { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED } catch (_: Exception) { false }

        /** Asks for Shizuku's permission, or opens Shizuku when it is not running. False when it is not installed. */
        fun ask(c: Context): Boolean {
            if (running()) { try { Shizuku.requestPermission(7) } catch (_: Exception) { }; return true }
            c.startActivity(c.packageManager.getLaunchIntentForPackage(APP) ?: return false)
            return true
        }

        /** Waits for the service; never call it on the main thread. */
        fun connect(c: Context): Shell {
            open?.takeIf { it.binder.pingBinder() }?.let { return it }
            val done = CountDownLatch(1)
            Handler(Looper.getMainLooper()).post {
                try {
                    Shizuku.bindUserService(Shizuku.UserServiceArgs(ComponentName(c.packageName, ShellService::class.java.name))
                        .daemon(false).processNameSuffix("shell").version(1), object : ServiceConnection {
                        override fun onServiceConnected(name: ComponentName?, b: IBinder?) {
                            if (b != null && b.pingBinder()) open = Shell(b)
                            done.countDown()
                        }
                        override fun onServiceDisconnected(name: ComponentName?) { open = null }
                    })
                } catch (_: Exception) { done.countDown() }
            }
            done.await(10, TimeUnit.SECONDS)
            return open?.takeIf { it.binder.pingBinder() } ?: throw IOException("Shizuku did not answer. Start it again.")
        }
    }
}

/** Hands the opened APK, and nothing else, to Android's install screen. */
class ApkProvider : ContentProvider() {
    private fun file() = File(File(context!!.cacheDir, "open"), "base.apk")
    override fun onCreate() = true
    override fun getType(uri: Uri) = "application/vnd.android.package-archive"
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r" || uri.path != "/base.apk") throw FileNotFoundException()
        return ParcelFileDescriptor.open(file(), ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor =
        MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply { addRow(arrayOf<Any>("base.apk", file().length())) }
    override fun insert(uri: Uri, v: ContentValues?): Uri? = null
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
}
