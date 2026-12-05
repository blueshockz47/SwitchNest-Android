package com.switchnest.android

import java.util.Locale

data class HomebrewEntry(val name: String, val repository: String, val category: String, val source: String = "Curated")

internal object HomebrewPresentation {
    // Meant for the catalog, not an install allowlist. Only public Switch 2
    // projects with a published build are featured.
    val publishedSwitchNest = listOf(
        HomebrewEntry("NS2xSNES9x", "blueshockz47/NS2xSNES9x", "Emulation", "SwitchNest"),
        HomebrewEntry("NS2xUSBDirect", "blueshockz47/NS2xUSBDirect", "Tools", "SwitchNest"),
        HomebrewEntry("NS2xZilla", "blueshockz47/NS2xZilla", "Tools", "SwitchNest"),
    )
    private val featured = publishedSwitchNest.map { key(it) }.toSet()

    fun key(entry: HomebrewEntry) = entry.repository.ifBlank { entry.name }.lowercase(Locale.ROOT)

    fun merge(starter: List<HomebrewEntry>, custom: List<HomebrewEntry>, discovered: List<HomebrewEntry>) =
        (starter + custom + discovered).distinctBy(::key)

    data class Section(val title: String?, val entries: List<HomebrewEntry>)

    fun sections(entries: List<HomebrewEntry>, category: String): List<Section> {
        if (entries.isEmpty()) return emptyList()
        if (category != "All") return listOf(Section(null, entries))
        val (ours, rest) = entries.partition { key(it) in featured }
        return buildList {
            if (ours.isNotEmpty()) add(Section("SwitchNest", ours))
            if (rest.isNotEmpty()) add(Section(if (ours.isEmpty()) null else "More homebrew", rest))
        }
    }

    enum class Mark { GAMEPAD, CHIP, TOOL, STREAM, MEDIA, SPARK, APP }

    fun mark(category: String): Mark = when (category.trim().lowercase(Locale.ROOT)) {
        "games", "game" -> Mark.GAMEPAD
        "emulation", "emulator", "emulators" -> Mark.CHIP
        "tools", "utilities", "utility", "tool" -> Mark.TOOL
        "streaming" -> Mark.STREAM
        "media", "music", "video" -> Mark.MEDIA
        "fun" -> Mark.SPARK
        else -> Mark.APP
    }
}
