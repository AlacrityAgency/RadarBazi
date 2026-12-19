package com.matchmonitor.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PersianTextNormalizerTest {

    @Test
    fun `normalizeDigits converts Persian and Eastern Arabic digits to ASCII`() {
        assertEquals("0123456789", PersianTextNormalizer.normalizeDigits("۰۱۲۳۴۵۶۷۸۹"))
        assertEquals("0123456789", PersianTextNormalizer.normalizeDigits("٠١٢٣٤٥٦٧٨٩"))
        assertEquals("امتیاز 74 - 68", PersianTextNormalizer.normalizeDigits("امتیاز ۷۴ - ۶۸"))
    }

    @Test
    fun `normalizePersianChars normalizes Arabic yeh and kaf while preserving ZWNJ`() {
        val arabicInput = "تيم ملي بسكتبال\u200Cايران ١٤٠٥"
        val normalized = PersianTextNormalizer.normalizePersianChars(arabicInput)
        assertEquals("تیم ملی بسکتبال\u200Cایران 1405", normalized)
    }

    @Test
    fun `canonicalTeamKey matches across Arabic forms, ZWNJ, case, and whitespace`() {
        val persian = PersianTextNormalizer.canonicalTeamKey("شهرداری گرگان")
        val arabicZwnj = PersianTextNormalizer.canonicalTeamKey("  شهرداري   گرگان\u200C ")
        assertEquals(persian, arabicZwnj)

        val en1 = PersianTextNormalizer.canonicalTeamKey("Team Alpha")
        val en2 = PersianTextNormalizer.canonicalTeamKey("  team   alpha ")
        assertEquals(en1, en2)
    }

    @Test
    fun `extractPercentages handles ASCII and Persian percent signs`() {
        val values = PersianTextNormalizer.extractPercentages("مالکیت ۶۴٪ و دقت 52.5%")
        assertEquals(listOf(64.0, 52.5), values)
    }

    @Test
    fun `extractRatios handles Persian and ASCII digits`() {
        val ratios = PersianTextNormalizer.extractRatios("پرتاب ۱۲/۲۰ و 8 / 10")
        assertEquals(listOf(12 to 20, 8 to 10), ratios)
    }

    @Test
    fun `extractOdds and extractDecimals handle Persian digits and decimal separators`() {
        val text = "ضریب میزبان ۱.۸۵ و میهمان ۲٫۱۰ و هندیکپ 1.925"
        assertEquals(listOf(1.85, 2.10, 1.925), PersianTextNormalizer.extractOdds(text))
        assertEquals(listOf(1.85, 2.10, 1.925), PersianTextNormalizer.extractDecimals(text))
    }

    @Test
    fun `extractIntegers does not split decimal odds into separate integers`() {
        val text = "امتیاز ۷۴ در برابر ۶۸ با ضریب ۱.۸۵"
        assertEquals(listOf(74, 68), PersianTextNormalizer.extractIntegers(text))
    }

    @Test
    fun `extractClockStrings and parseClockMinuteSecond handle Persian and ASCII clocks`() {
        assertEquals(listOf("07:42", "02:05"), PersianTextNormalizer.extractClockStrings("زمان ۰۷:۴۲ تا 2:05"))
        assertEquals(7 to 42, PersianTextNormalizer.parseClockMinuteSecond("۰۷:۴۲"))
        assertNull(PersianTextNormalizer.parseClockMinuteSecond("07:65"))
        assertNull(PersianTextNormalizer.parseClockMinuteSecond("بدون زمان"))
    }
}
