package com.edib.openwhispr

import android.content.SharedPreferences
import java.io.File

/** Persistent custom vocabulary and sherpa-onnx hotword file generation. */
object Dictionary {
    const val PREF_KEY = "dictionary_words"

    /** [replace] (written "|!") means the variants are always rewritten to [canonical]. */
    data class Entry(val canonical: String, val aliases: List<String>, val replace: Boolean = false) {
        fun asLine(): String = if (aliases.isEmpty()) canonical
        else "$canonical ${if (replace) "|!" else "|"} ${aliases.joinToString(", ")}"
    }

    fun parse(raw: String?): List<String> = parseEntries(raw).map(Entry::asLine)

    fun parseEntries(raw: String?): List<Entry> {
        val entries = linkedMapOf<String, Entry>()
        raw.orEmpty().lineSequence().forEach { line ->
            val parts = line.split('|', limit = 2)
            val canonical = parts.first().trim()
            if (canonical.isEmpty()) return@forEach

            val variants = parts.getOrNull(1).orEmpty().trimStart()
            val replace = variants.startsWith('!')
            val aliases = variants.removePrefix("!")
                .split(',')
                .map(String::trim)
                .filter { it.isNotEmpty() && !it.equals(canonical, ignoreCase = true) }
                .distinctBy(String::lowercase)
            val key = canonical.lowercase()
            val previous = entries[key]
            entries[key] = if (previous == null) {
                Entry(canonical, aliases, replace)
            } else {
                Entry(previous.canonical, (previous.aliases + aliases).distinctBy(String::lowercase), previous.replace || replace)
            }
        }
        return entries.values.toList()
    }

    fun recognitionTerms(words: List<String>): List<String> = parseEntries(words.joinToString("\n"))
        .flatMap { listOf(it.canonical) + it.aliases }
        .distinctBy(String::lowercase)

    /** Rewrites whole-word, case-insensitive matches of "|!" variants to their canonical form. */
    fun applyReplacements(text: String, words: List<String>): String =
        parseEntries(words.joinToString("\n"))
            .filter { it.replace && it.aliases.isNotEmpty() }
            .flatMap { entry -> entry.aliases.map { it to entry.canonical } }
            .sortedByDescending { it.first.length }
            .fold(text) { result, (alias, canonical) ->
                val pattern = alias.split(Regex("\\s+")).joinToString("\\s+", transform = Regex::escape)
                Regex("(?iu)(?<![\\p{L}\\p{N}])$pattern(?![\\p{L}\\p{N}])")
                    .replace(result, Regex.escapeReplacement(canonical))
            }

    /** Adds the selected text as a single canonical phrase, preserving punctuation. */
    fun withSelectedText(words: List<String>, selectedText: String?): List<String> {
        val selected = selectedText.orEmpty().trim()
        return if (selected.isBlank()) parse(words.joinToString("\n"))
        else parse((words + selected).joinToString("\n"))
    }

    fun save(preferences: SharedPreferences, words: List<String>) {
        preferences.edit().putString(PREF_KEY, parse(words.joinToString("\n")).joinToString("\n")).apply()
    }

    fun load(preferences: SharedPreferences): List<String> = parse(preferences.getString(PREF_KEY, null))

    /** sherpa-onnx hotword format is one canonical phrase or pronunciation per line. */
    fun writeHotwords(file: File, words: List<String>): String {
        file.parentFile?.mkdirs()
        file.writeText(recognitionTerms(words).joinToString("\n"))
        return file.absolutePath
    }
}
