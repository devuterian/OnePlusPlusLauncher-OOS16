package com.wizpizz.onepluspluslauncher.hook.features

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KoreanSearchUtilsTest {

    @Test
    fun consonantQueryMatchesKoreanInitials() {
        val kakaoTalk = KoreanSearchUtils.score("카카오톡", "ㅋㅌ")
        val calculator = KoreanSearchUtils.score("계산기", "ㅋㅌ")

        assertTrue(kakaoTalk.isMatch)
        assertTrue(kakaoTalk.score > calculator.score)
    }

    @Test
    fun partialSyllableMatchesSyllablesWithFinalConsonants() {
        val settings = KoreanSearchUtils.score("설정", "서")

        assertTrue(settings.isMatch)
    }

    @Test
    fun mixedSyllableQueryMatchesSequentially() {
        val kakaoTalk = KoreanSearchUtils.score("카카오톡", "카톡")

        assertTrue(kakaoTalk.isMatch)
    }

    @Test
    fun unrelatedKoreanInitialsDoNotMatch() {
        val kakaoTalk = KoreanSearchUtils.score("카카오톡", "ㅎㄱ")

        assertFalse(kakaoTalk.isMatch)
    }

    @Test
    fun initialSequenceRanksCompactMatchHighly() {
        val jeongseon = KoreanSearchUtils.score("정선군", "ㅈㅅㄱ")

        assertTrue(jeongseon.isMatch)
        assertTrue(jeongseon.priority >= 4)
    }

    @Test
    fun laterContiguousInitialsKeepTheirPriorityAndFirstMatchBonus() {
        assertEquals(KoreanSearchUtils.Match(true, 3, 262), KoreanSearchUtils.score("Z가X가나", "ㄱㄴ"))
        assertEquals(KoreanSearchUtils.Match(true, 5, 300), KoreanSearchUtils.score("가나", "ㄱㄴ"))
    }

    @Test
    fun mixedCaseAndLastSyllableKeepSequentialScores() {
        assertEquals(KoreanSearchUtils.Match(true, 4, 290), KoreanSearchUtils.score("TV힣", "tv히"))
        assertEquals(KoreanSearchUtils.Match(true, 6, 320), KoreanSearchUtils.score("TV힣", "tv힣"))
        assertFalse(KoreanSearchUtils.score("힣", "힢").isMatch)
    }
}
