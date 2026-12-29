package com.example.laptrinhungdungdidong.utils

/**
 * Pure helper utilities for managing practice question queues safely when new
 * questions are appended mid-session.
 */
object PracticeQueueHelper {

    /**
     * Determines which question index should be displayed after appending [addedCount]
     * questions to a queue that previously had [previousSize] items.
     *
     * Never skips unanswered questions: only advances to [previousSize] (the first
     * newly added question) when the user was already on the previous last question
     * and had answered it.
     */
    fun resolveIndexAfterAppend(
        currentIndex: Int,
        previousSize: Int,
        currentQuestionAnswered: Boolean,
        addedCount: Int
    ): Int {
        if (addedCount <= 0 || previousSize <= 0) return currentIndex
        return if (currentQuestionAnswered && currentIndex >= previousSize - 1) {
            previousSize
        } else {
            currentIndex.coerceIn(0, previousSize - 1)
        }
    }

    /**
     * Builds a shuffled list of exactly [totalCount] distinct options containing
     * [correct], drawing distractors from [candidatePool] and padding with
     * [fallbackPool] if needed.
     */
    fun buildUniqueOptions(
        correct: String,
        candidatePool: List<String>,
        fallbackPool: List<String>,
        totalCount: Int
    ): List<String> {
        val target = totalCount.coerceAtLeast(1)
        val cleanCorrect = correct.trim()
        val chosen = mutableListOf<String>()
        val seen = mutableSetOf<String>()

        fun tryAdd(raw: String) {
            val cleaned = raw.trim()
            if (cleaned.isEmpty()) return
            val key = cleaned.lowercase()
            if (key in seen) return
            seen.add(key)
            chosen.add(cleaned)
        }

        tryAdd(cleanCorrect)

        val candidates = (candidatePool.shuffled() + fallbackPool.shuffled())
        for (item in candidates) {
            if (chosen.size >= target) break
            tryAdd(item)
        }

        var padIdx = 1
        while (chosen.size < target) {
            tryAdd("Lựa chọn $padIdx")
            padIdx++
        }

        return chosen.take(target).shuffled()
    }
}
