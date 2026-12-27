package com.wizpizz.onepluspluslauncher.hook.features

import kotlin.math.max

internal object KoreanSearchUtils {

    private const val HANGUL_BASE = 0xAC00
    private const val HANGUL_END = 0xD7A3
    private const val JONGSUNG_COUNT = 28
    private const val INITIAL_BLOCK_SIZE = 588

    data class Match(
        val isMatch: Boolean,
        val priority: Int,
        val score: Int
    )

    fun score(target: String, query: String): Match {
        if (target.isEmpty() || query.isEmpty()) return Match(false, 0, 0)

        val hangulOnly = query.all(KeyboardLayoutUtils::isHangul)
        val targetLower = if (hangulOnly) target else target.lowercase()
        val queryLower = if (hangulOnly) query else query.lowercase()
        var priority = 0
        var score = 0

        when {
            targetLower == queryLower -> return Match(true, 6, 320)
            targetLower.startsWith(queryLower) -> {
                priority = 5
                score = 285
            }
            targetLower.contains(queryLower) -> {
                priority = 4
                score = 255
            }
        }

        if (query.length > target.length || !query.any(::isKoreanSearchChar)) {
            return Match(score > 0, priority, score)
        }

        var first = -1
        var next = 0
        for (ch in query) {
            while (next < target.length && !charMatches(target[next], ch)) next++
            if (next == target.length) return Match(score > 0, priority, score)
            if (first < 0) first = next
            next++
        }

        // A contiguous initials match also has to match the sequential scan.
        if (query.all { it in KeyboardLayoutUtils.CHO }) {
            val initials = extractInitials(target)
            when {
                initials == query -> return Match(true, 5, 300)
                initials.startsWith(query) -> {
                    priority = max(priority, 4)
                    score = max(score, 275)
                }
                initials.contains(query) -> {
                    priority = max(priority, 3)
                    score = max(score, 245)
                }
            }
        }

        val gaps = next - first - query.length
        val startBonus = max(0, 44 - first * 4)
        val compactBonus = max(0, 86 - gaps * 12)
        val sequentialPriority = when {
            first == 0 && gaps == 0 -> 4
            first == 0 -> 3
            else -> 2
        }
        return Match(true, max(priority, sequentialPriority), max(score, 160 + startBonus + compactBonus))
    }

    private fun charMatches(targetChar: Char, queryChar: Char): Boolean {
        if (targetChar.code !in HANGUL_BASE..HANGUL_END) {
            return targetChar.lowercaseChar() == queryChar.lowercaseChar()
        }
        val offset = targetChar.code - HANGUL_BASE
        return targetChar == queryChar ||
            queryChar == KeyboardLayoutUtils.CHO[offset / INITIAL_BLOCK_SIZE] ||
            queryChar.code == targetChar.code - offset % JONGSUNG_COUNT
    }

    private fun extractInitials(text: String): String {
        val builder = StringBuilder(text.length)
        text.forEach { ch ->
            val code = ch.code
            if (code in HANGUL_BASE..HANGUL_END) {
                val initialIndex = (code - HANGUL_BASE) / INITIAL_BLOCK_SIZE
                builder.append(KeyboardLayoutUtils.CHO[initialIndex])
            } else {
                builder.append(ch.lowercaseChar())
            }
        }
        return builder.toString()
    }

    private fun isKoreanSearchChar(ch: Char): Boolean {
        return ch.code in HANGUL_BASE..HANGUL_END || ch in KeyboardLayoutUtils.CHO
    }
}
