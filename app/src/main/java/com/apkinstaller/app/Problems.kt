package com.apkinstaller.app

/** Android's install errors in plain words: what happened, and what to do about it. */
class Problem(val title: String, val help: String,
              /** Package of the installed app that is in the way, when Android names it. */
              val owner: String? = null)

object Problems {
    // PackageInstaller.STATUS_* values
    const val BLOCKED = 2
    const val ABORTED = 3
    const val INVALID = 4
    const val CONFLICT = 5
    const val STORAGE = 6
    const val INCOMPATIBLE = 7
    const val TIMEOUT = 8

    fun explain(status: Int, message: String?): Problem {
        val m = message.orEmpty().uppercase()
        fun has(vararg s: String) = s.any { it in m }
        return when {
            has("VERIFICATION") && has("DEVELOPER") -> Problem("Android needs a verified developer",
                "The developer of this app is not registered with Google. On phones where this rule is on, turn on the advanced flow " +
                    "for unverified apps in Developer options, or install with ADB.")
            has("UPDATE_INCOMPATIBLE", "SIGNATURES DO NOT MATCH", "SHARED_USER_INCOMPATIBLE") -> signature
            has("VERSION_DOWNGRADE") -> downgrade
            has("MISSING_SPLIT") -> Problem("A part of the app is missing",
                "This APK needs more files. Download the full XAPK or APKM of the app.")
            has("NO_MATCHING_ABIS") -> cpu
            has("OLDER_SDK") -> Problem("Android is too old", "This app needs a newer Android version than this phone has.")
            has("DEPRECATED_SDK_VERSION") -> tooOld
            has("INSUFFICIENT_STORAGE") || status == STORAGE -> storage
            has("TEST_ONLY") -> Problem("This is a test build", "Android installs test-only apps through ADB only.")
            has("NO_CERTIFICATES", "PARSE_FAILED", "INVALID_APK", "BAD_MANIFEST") || status == INVALID ->
                Problem("The file is damaged", "Download it again and check that the download finished.")
            has("CONFLICTING_PROVIDER", "DUPLICATE_PERMISSION") -> clash(owner(message.orEmpty()))
            status == ABORTED -> cancelled
            status == BLOCKED -> Problem("The phone blocked it",
                "Play Protect, a work profile or the phone maker's own check stopped this app.")
            status == CONFLICT -> signature
            status == INCOMPATIBLE -> Problem("Not made for this phone", "The app does not support this phone or Android version.")
            status == TIMEOUT -> Problem("It took too long", "Android did not finish in time. Try again.")
            else -> Problem("Could not install", message?.takeIf { it.isNotBlank() } ?: "Android gave no reason. Try again.")
        }
    }

    /** "... provider name x (in package y) is already used by z", "... permission x already owned by z". */
    fun owner(message: String): String? =
        Regex("already (?:used|owned) by ([A-Za-z][\\w.]*\\w)").find(message)?.groupValues?.get(1)

    fun clash(owner: String?) = Problem("It clashes with another app",
        "Both apps use the same internal name, and Android allows each name only once. That is often a clone, a mod or another " +
            "version of the same app. Only one of the two can be installed.", owner)

    /** The number Android's install screen gives back, as the name the rest of the app knows. */
    fun oldCode(n: Int): String? = when (n) {
        -2 -> "INSTALL_FAILED_INVALID_APK"
        -4 -> "INSTALL_FAILED_INSUFFICIENT_STORAGE"
        -7 -> "INSTALL_FAILED_UPDATE_INCOMPATIBLE"
        -12 -> "INSTALL_FAILED_OLDER_SDK"
        -25 -> "INSTALL_FAILED_VERSION_DOWNGRADE"
        -28 -> "INSTALL_FAILED_MISSING_SPLIT"
        -113 -> "INSTALL_FAILED_NO_MATCHING_ABIS"
        else -> null
    }

    val cancelled = Problem("Not installed", "The install was cancelled, so nothing was changed. Tap Install if you want it after all.")
    val signature = Problem("Signature does not match",
        "The installed app is signed by someone else, so Android refuses the update. Uninstall it first; its data will be deleted.")
    val downgrade = Problem("A newer version is installed",
        "Android does not install an older version over a newer one. Uninstall the app first; its data will be deleted.")
    val cpu = Problem("Not made for this processor", "Look for the version of the app that matches this phone's processor.")
    val storage = Problem("Not enough space", "Free some space on the phone and try again.")
    val tooOld = Problem("The app is too old", "It was made for an Android version so old that this phone refuses it.")
}
