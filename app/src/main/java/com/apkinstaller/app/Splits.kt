package com.apkinstaller.app

import kotlin.math.abs

/** Works out what each APK inside a bundle is for, and which ones this phone needs. */
object Splits {
    enum class Kind { FEATURE, ABI, DENSITY, LANGUAGE }

    class Part(val file: String, val kind: Kind, val module: String, val value: String)

    private val ABIS = mapOf("armeabi" to "armeabi", "armeabi_v7a" to "armeabi-v7a", "arm64_v8a" to "arm64-v8a",
        "x86" to "x86", "x86_64" to "x86_64", "mips" to "mips", "mips64" to "mips64", "riscv64" to "riscv64")
    private val DENSITIES = mapOf("ldpi" to 120, "mdpi" to 160, "tvdpi" to 213, "hdpi" to 240,
        "xhdpi" to 320, "xxhdpi" to 480, "xxxhdpi" to 640)
    private val LANGUAGE = Regex("[a-z]{2,3}([_-]r?[A-Za-z]{2,4})?")

    /** "split_config.arm64_v8a.apk", "config.bn.apk", "split_maps.config.xhdpi.apk", "maps.apk" ... */
    fun part(file: String): Part {
        val stem = file.substringAfterLast('/').removeSuffix(".apk").removePrefix("split_")
        val at = stem.lastIndexOf("config.")
        if (at < 0 || (at > 0 && stem[at - 1] !in "._")) return Part(file, Kind.FEATURE, stem, "")
        val module = stem.substring(0, at).trimEnd('.', '_')
        val value = stem.substring(at + 7)
        val key = value.replace('-', '_')
        return when {
            key in ABIS -> Part(file, Kind.ABI, module, ABIS.getValue(key))
            value in DENSITIES -> Part(file, Kind.DENSITY, module, value)
            LANGUAGE.matches(value) -> Part(file, Kind.LANGUAGE, module, language(value))
            else -> Part(file, Kind.FEATURE, module, value)
        }
    }

    /** Android still writes three languages with their old codes. */
    fun language(code: String): String = when (val l = code.substringBefore('_').substringBefore('-').lowercase()) {
        "in" -> "id"; "iw" -> "he"; "ji" -> "yi"; else -> l
    }

    class Choice(val files: Set<String>, val missingAbi: Boolean)

    /** One processor type and one density per module, the phone's languages, and every feature. */
    fun choose(parts: List<Part>, abis: List<String>, density: Int, languages: List<String>): Choice {
        val out = LinkedHashSet<String>()
        var missing = false
        for ((_, group) in parts.groupBy { it.module }) {
            group.filter { it.kind == Kind.FEATURE }.forEach { out += it.file }

            val cpu = group.filter { it.kind == Kind.ABI }
            if (cpu.isNotEmpty()) {
                val best = abis.firstNotNullOfOrNull { a -> cpu.firstOrNull { it.value == a } }
                if (best == null) missing = true else out += best.file
            }

            // the smallest density that is still sharp enough, else the closest one
            val dpi = group.filter { it.kind == Kind.DENSITY }
            (dpi.filter { DENSITIES.getValue(it.value) >= density }.minByOrNull { DENSITIES.getValue(it.value) }
                ?: dpi.minByOrNull { abs(DENSITIES.getValue(it.value) - density) })?.let { out += it.file }

            val wanted = languages.map { language(it) }.toSet()
            val lang = group.filter { it.kind == Kind.LANGUAGE }
            val mine = lang.filter { it.value in wanted }
            (mine.ifEmpty { lang.filter { it.value == "en" } }).forEach { out += it.file }
        }
        return Choice(out, missing)
    }

    /** The main APK of a bundle: named by the manifest, or by the usual names, or the biggest that is left. */
    fun base(files: List<Pair<String, Long>>, named: String?, pkg: String?): String? {
        val names = files.map { it.first }
        named?.let { n -> names.firstOrNull { it == n }?.let { return it } }
        for (n in listOfNotNull("base.apk", pkg?.let { "$it.apk" }))
            names.firstOrNull { it.substringAfterLast('/') == n }?.let { return it }
        return files.filter { (n, _) ->
            val s = n.substringAfterLast('/')
            !s.startsWith("split_") && part(n).let { it.kind == Kind.FEATURE && it.value.isEmpty() }
        }.maxByOrNull { it.second }?.first
    }

    fun describe(p: Part): String = when (p.kind) {
        Kind.ABI, Kind.DENSITY -> p.value
        Kind.LANGUAGE -> java.util.Locale.forLanguageTag(p.value).getDisplayLanguage(java.util.Locale.ENGLISH).ifEmpty { p.value }
        Kind.FEATURE -> listOf(p.module, p.value).filter { it.isNotEmpty() }.joinToString(" ")
    }
}
