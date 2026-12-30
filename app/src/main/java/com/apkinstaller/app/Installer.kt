package com.apkinstaller.app

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import java.io.File
import java.io.IOException
import java.io.OutputStream
import kotlin.concurrent.thread

/** Installs one bundle at a time. Lives outside the screens, so turning the phone does not stop it. */
object Installer {
    sealed class State {
        object Idle : State()
        class Copying(val done: Long, val total: Long, val obb: Boolean) : State()
        object Confirm : State()
        object Finishing : State()
        object Done : State()
        class Failed(val problem: Problem, val appInstalled: Boolean = false) : State()
    }

    /** Changed and read on the main thread only. */
    var state: State = State.Idle
        private set
    var bundle: Bundle? = null
        private set
    var listener: (() -> Unit)? = null
    /** Android's own "install this app?" screen. */
    var confirm: Intent? = null
        private set
    /** False until that screen was opened once; after that it opens only when asked. */
    var confirmShown = false

    private val main = Handler(Looper.getMainLooper())
    private var session = -1
    /** True while Android's own install screen does the work (see [PlayStore]). */
    var system = false
        private set
    private var before = 0L
    /** After an install as Play Store: whether Android kept that name. Null when it was not asked. */
    var marked: Boolean? = null
        private set

    val busy get() = state is State.Copying || state === State.Confirm || state === State.Finishing

    private fun set(s: State) {
        state = s
        listener?.invoke()
    }

    /** Forgets a finished install, so the next file starts clean. */
    fun reset() {
        if (busy) return
        drop()
        bundle?.close()
        bundle = null
        confirm = null
        state = State.Idle
    }

    fun start(c: Context, b: Bundle) {
        if (busy) return
        val app = c.applicationContext
        if (bundle !== b) bundle?.close()
        bundle = b
        marked = null
        system = false
        val way = PlayStore.way(app, b)
        wanted = false
        if (way == PlayStore.Way.SYSTEM || way == PlayStore.Way.SHIZUKU) drop()
        if (way == PlayStore.Way.SYSTEM) {
            system = true
            before = updated(app, b.pkg)
            confirm = PlayStore.systemScreen(app)
            confirmShown = false
            return set(State.Confirm)
        }
        val total = b.installSize
        set(State.Copying(0, total, false))
        if (way == PlayStore.Way.SHIZUKU) {
            thread(name = "shizuku") {
                val error = try {
                    PlayStore.install(app, b, progress(total, false)) { main.post { set(State.Finishing) } }
                } catch (e: Exception) { e.message ?: "Shizuku did not answer. Start it again." }
                main.post { if (error == null) installed(app, b) else fail(app, b, Problems.explain(1, error)) }
            }
            return
        }
        wanted = true
        val c = copy?.takeIf { it.b === b && it.parts == b.chosen } ?: prepare(app, b)
        if (c.ready) commit(c) else set(State.Copying(c.done, total, false))
    }

    /** The app's files handed to Android, ready to be installed with [commit]. */
    private class Copy(val app: Context, val b: Bundle, val parts: Set<String>) {
        @Volatile var id = -1
        @Volatile var done = 0L
        @Volatile var dropped = false
        /** Main thread only. */
        var ready = false
    }

    private var copy: Copy? = null
    /** True when the person asked for the install; false while a copy is only kept ready. */
    private var wanted = false

    private fun abandon(c: Context, id: Int) {
        if (id >= 0) try { c.packageManager.packageInstaller.abandonSession(id) } catch (_: Exception) { }
    }

    /** Removes copies left over from an install that was cut off; they only take up space. */
    fun clean(c: Context) {
        if (busy || copy != null) return
        try { c.packageManager.packageInstaller.mySessions.forEach { abandon(c, it.sessionId) } } catch (_: Exception) { }
    }

    private fun drop() {
        val c = copy ?: return
        copy = null
        c.dropped = true
        // a copy still being written is removed by its own thread
        if (c.ready) abandon(c.app, c.id)
    }

    private fun prepare(app: Context, b: Bundle): Copy {
        drop()
        clean(app)
        val c = Copy(app, b, b.chosen.toSet())
        val total = b.installSize
        val entries = b.chosenEntries()
        copy = c
        thread(name = "install") {
            try {
                val pi = app.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                params.setAppPackageName(b.pkg)
                params.setSize(total)
                c.id = pi.createSession(params)
                var last = 0L
                val step = { n: Long ->
                    if (c.dropped) throw IOException("No longer needed")
                    c.done += n
                    val now = System.nanoTime()
                    if (now - last > 100_000_000L) {
                        last = now
                        main.post { if (copy === c && wanted && state is State.Copying) set(State.Copying(c.done, total, false)) }
                    }
                }
                pi.openSession(c.id).use { s ->
                    s.openWrite("base.apk", 0, b.base.length()).use { o ->
                        b.base.inputStream().use { i ->
                            val buf = ByteArray(1 shl 17)
                            while (true) { val n = i.read(buf); if (n < 0) break; o.write(buf, 0, n); step(n.toLong()) }
                        }
                        s.fsync(o)
                    }
                    entries.forEachIndexed { n, e ->
                        s.openWrite("part$n.apk", 0, e.size).use { o -> b.zip.copy(e, o, step); s.fsync(o) }
                    }
                }
                main.post {
                    c.ready = true
                    if (c.dropped) abandon(app, c.id) else if (wanted) commit(c)
                }
            } catch (e: Exception) {
                abandon(app, c.id)
                val p = if (e is IOException && (b.spaceNeeded > freeSpace() || "ENOSPC" in e.message.orEmpty())) Problems.storage
                    else Problem("Could not install", e.message ?: "Android gave no reason. Try again.")
                main.post { if (copy === c) { copy = null; if (wanted) fail(app, b, p) } }
            }
        }
        return c
    }

    private fun commit(c: Copy) {
        copy = null
        wanted = false
        session = c.id
        set(State.Finishing)
        thread(name = "commit") {
            try {
                val back = Intent(c.app, InstallReceiver::class.java).setPackage(c.app.packageName)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                val sender = PendingIntent.getBroadcast(c.app, c.id, back, flags).intentSender
                c.app.packageManager.packageInstaller.openSession(c.id).use { it.commit(sender) }
            } catch (e: Exception) {
                abandon(c.app, c.id)
                main.post {
                    if (session == c.id) { session = -1; fail(c.app, c.b, Problem("Could not install", e.message ?: "Android gave no reason. Try again.")) }
                }
            }
        }
    }

    /** The answer from Android, sent to [InstallReceiver]. */
    fun onResult(c: Context, i: Intent) {
        val b = bundle ?: return
        if (i.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1) != session) return
        when (val status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                confirm = i.getParcelableExtra(Intent.EXTRA_INTENT)
                confirmShown = false
                set(State.Confirm)
            }
            PackageInstaller.STATUS_SUCCESS -> { session = -1; installed(c, b) }
            else -> {
                session = -1
                fail(c, b, Problems.explain(status, i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)))
            }
        }
    }

    /** Android's own install screen was closed. Its answer differs per version, so the app itself is checked. */
    fun onSystemResult(c: Context, code: Int, data: Intent?) {
        val b = bundle ?: return
        if (!system || state !== State.Confirm) return
        system = false
        if (updated(c, b.pkg) > before) return installed(c.applicationContext, b)
        @Suppress("DEPRECATION")
        val why = data?.getIntExtra("android.intent.extra.INSTALL_RESULT", 0) ?: 0
        fail(c.applicationContext, b, Problems.explain(if (code == android.app.Activity.RESULT_CANCELED) Problems.ABORTED else 1, Problems.oldCode(why)))
    }

    private fun updated(c: Context, pkg: String) = try { c.packageManager.getPackageInfo(pkg, 0).lastUpdateTime } catch (_: Exception) { 0L }

    private fun installed(c: Context, b: Bundle) {
        confirm = null
        if (PlayStore.on(c)) marked = PlayStore.marked(c, b.pkg)
        if (b.obb.isEmpty()) done(c, b) else copyObb(c, b)
    }

    /** Gives up while Android's question is still open. */
    fun cancel(c: Context) {
        val b = bundle ?: return
        if (state !== State.Confirm) return
        val id = session
        session = -1
        system = false
        if (id >= 0) try { c.packageManager.packageInstaller.abandonSession(id) } catch (_: Exception) { }
        fail(c.applicationContext, b, Problems.explain(Problems.ABORTED, null))
    }

    /** Games keep big data in Android/obb. Android lets an app that may install others write there. */
    fun copyObb(c: Context, b: Bundle) {
        val app = c.applicationContext
        set(State.Copying(0, b.obbSize, true))
        thread(name = "obb") {
            var part: File? = null
            try {
                val dir = File(Environment.getExternalStorageDirectory(), "Android/obb/${b.pkg}")
                if (!dir.isDirectory && !dir.mkdirs()) throw IOException("no access")
                val step = progress(b.obbSize, true)
                for (e in b.obb) {
                    val name = e.fileName
                    if (name.contains('\\') || name == "..") throw IOException("bad name")
                    val tmp = File(dir, "$name.part").also { part = it }
                    tmp.outputStream().use { o: OutputStream -> b.zip.copy(e, o, step) }
                    val to = File(dir, name)
                    to.delete()
                    if (!tmp.renameTo(to)) throw IOException("rename failed")
                    part = null
                }
                main.post { done(app, b) }
            } catch (_: Exception) {
                part?.delete()
                val p = if (freeSpace() < b.obbSize) Problem("Game data was not copied",
                    "The app is installed, but there is not enough space for its data. Free some space and try again.")
                else Problem("Game data was not copied",
                    "The app is installed, but Android did not let its data into Android/obb. Allow all files access in Settings, " +
                        "close APK Installer, open it again and retry.")
                main.post { fail(app, b, p, appInstalled = true) }
            }
        }
    }

    fun freeSpace(): Long = Environment.getDataDirectory().usableSpace

    /** Counts bytes and tells the screen about ten times a second. */
    private fun progress(total: Long, obb: Boolean): (Long) -> Unit {
        var done = 0L
        var last = 0L
        return { n ->
            done += n
            val now = System.nanoTime()
            if (now - last > 100_000_000L) {
                last = now
                val d = done
                main.post { if (state is State.Copying) set(State.Copying(d, total, obb)) }
            }
        }
    }

    private fun done(c: Context, b: Bundle) {
        History.add(c, item(b, null))
        set(State.Done)
    }

    private fun fail(c: Context, b: Bundle, p: Problem, appInstalled: Boolean = false) {
        History.add(c, item(b, p.title))
        confirm = null
        wanted = false
        set(State.Failed(p, appInstalled))
        // Android deletes its copy when its question is cancelled. A new one is made in the background,
        // so Install goes straight to the question; closing the page removes it.
        if (p === Problems.cancelled && b.spaceNeeded < freeSpace() &&
            PlayStore.way(c, b).let { it == PlayStore.Way.OFF || it == PlayStore.Way.NONE }) prepare(c.applicationContext, b)
    }

    private fun item(b: Bundle, error: String?) =
        History.Item(b.label, b.pkg, b.info.versionName.orEmpty(), b.type, System.currentTimeMillis(), error)
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) = Installer.onResult(c.applicationContext, i)
}
