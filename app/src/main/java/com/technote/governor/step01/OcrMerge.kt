package com.technote.governor.step01

import java.util.Locale

/**
 * v1.0.0-integrated — two offline OCR passes, one text.
 *
 * The Korean ML Kit recogniser reads Korean and Latin letters in one engine, but
 * a page that is mostly English (a foreign manual, an English label) is read
 * better by the Latin recogniser. Both bundled models run on the same photo,
 * entirely on the phone, and the results are merged here:
 *
 *  · a line that both passes found is kept once (spacing/case ignored);
 *  · lines only one pass found are kept;
 *  · the pass that read clearly more characters leads, so the reading order of
 *    the page is the one that was actually recognised.
 *
 * Pure Kotlin, unit-tested (IntegratedV100Test).
 */
object OcrMerge {

    data class Merged(
        val text: String,
        val koreanLines: Int,
        val latinLines: Int,
        val usedLatinFirst: Boolean
    ) {
        val isEmpty: Boolean get() = text.isBlank()
        val lineCount: Int get() = text.split('\n').count { it.isNotBlank() }
    }

    fun merge(korean: String, latin: String): Merged {
        val kLines = lines(korean)
        val lLines = lines(latin)
        if (kLines.isEmpty() && lLines.isEmpty()) {
            return Merged("", 0, 0, false)
        }
        if (lLines.isEmpty()) return Merged(kLines.joinToString("\n"), kLines.size, 0, false)
        if (kLines.isEmpty()) return Merged(lLines.joinToString("\n"), 0, lLines.size, true)

        val kChars = readable(korean).length
        val lChars = readable(latin).length
        val latinFirst = kChars < (lChars * 0.4).toInt().coerceAtLeast(1) ||
            (DocumentReader.isMostlyLatin(latin) && DocumentReader.isMostlyLatin(korean).not())

        val first = if (latinFirst) lLines else kLines
        val second = if (latinFirst) kLines else lLines
        val kept = mutableListOf<String>()
        val keptKeys = mutableListOf<String>()

        for (line in first) {
            val key = keyOf(line)
            if (key.isEmpty()) continue
            kept.add(line)
            keptKeys.add(key)
        }
        for (line in second) {
            val key = keyOf(line)
            if (key.length < 2) continue
            val duplicate = keptKeys.any { existing ->
                existing == key || existing.contains(key) || key.contains(existing)
            }
            if (duplicate) continue
            kept.add(line)
            keptKeys.add(key)
        }

        return Merged(kept.joinToString("\n"), kLines.size, lLines.size, latinFirst)
    }

    private fun lines(raw: String): List<String> = raw.replace("\r\n", "\n")
        .replace('\r', '\n')
        .split('\n')
        .map { it.trim() }
        .filter { it.isNotBlank() }

    /** Letters/digits only, lower-case: the comparison key for "same line". */
    fun keyOf(line: String): String =
        line.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

    private fun readable(raw: String): String = raw.filter { it.isLetterOrDigit() }
}
