package app.conduit.android.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

class AppLanguageTest {
    @After
    fun reset() {
        AppStrings.resolver = null
        AppStrings.pluralResolver = null
        AppStrings.pluralCategory = { if (it == 1L) "one" else "other" }
        AppLanguages.selection = AppLanguages.SYSTEM
    }

    @Test
    fun shipsTheFourteenIosLanguagesEachInItsOwnName() {
        assertEquals(14, AppLanguages.shipped.size)
        assertEquals("en", AppLanguages.shipped.first().tag)
        assertEquals("繁體中文", AppLanguages.shipped.first { it.tag == "zh-Hant" }.name)
        assertEquals("日本語", AppLanguages.shipped.first { it.tag == "ja" }.name)
    }

    @Test
    fun matchesPhoneLocalesToShippedLanguages() {
        assertEquals("zh-Hant", AppLanguages.match("zh-TW"))
        assertEquals("zh-Hant", AppLanguages.match("zh_HK"))
        assertEquals("zh-Hant", AppLanguages.match("zh-Hant-TW"))
        assertEquals("zh-Hans", AppLanguages.match("zh-CN"))
        assertEquals("zh-Hans", AppLanguages.match("zh"))
        assertEquals("en", AppLanguages.match("en-GB"))
        assertEquals("id", AppLanguages.match("in"))
        assertEquals("pt-BR", AppLanguages.match("pt-BR"))
        assertNull(AppLanguages.match("pt-PT"))
        assertNull(AppLanguages.match("nl"))
    }

    @Test
    fun aStoredChoiceThatIsNotShippedFallsBackToSystem() {
        assertEquals("system", AppLanguages.parse(null))
        assertEquals("system", AppLanguages.parse("klingon"))
        assertEquals("ja", AppLanguages.parse("ja"))
    }

    @Test
    fun datesFollowThePickedLanguageElseThePhoneElseEnglish() {
        assertEquals("zh-Hant", AppLanguages.formattingLocale("zh-Hant", Locale.US).toLanguageTag())
        assertEquals(Locale.GERMANY, AppLanguages.formattingLocale("system", Locale.GERMANY))
        assertEquals(Locale.ENGLISH, AppLanguages.formattingLocale("system", Locale("nl", "NL")))
    }

    @Test
    fun trReturnsEnglishUntilATranslationIsPlugged() {
        assertEquals("Pinned", tr("Pinned"))
        AppStrings.resolver = { if (it == "Pinned") "已釘選" else null }
        assertEquals("已釘選", tr("Pinned"))
        assertEquals("Archived", tr("Archived"))
    }

    @Test
    fun trfFillsTheBlanksInTheTranslatedSentence() {
        AppStrings.resolver = { if (it == "Next run %s") "下次執行 %s" else null }
        assertEquals("下次執行 9:00", trf("Next run %s", "9:00"))
        assertEquals("Could not save x.", trf("Could not save %s.", "x"))
    }

    @Test
    fun trfPicksThePluralFormOfTheLanguage() {
        AppStrings.pluralCategory = { n -> if (n % 10 == 1L && n % 100 != 11L) "one" else if (n % 10 in 2..4) "few" else "many" }
        val forms = mapOf("one" to "%s шаг", "few" to "%s шага", "many" to "%s шагов")
        AppStrings.pluralResolver = { pattern, category -> if (pattern == "%s steps") forms[category] else null }
        assertEquals("1 шаг", trf("%s steps", 1))
        assertEquals("3 шага", trf("%s steps", 3))
        assertEquals("7 шагов", trf("%s steps", 7))
        // no plural form for the sentence: the plain translation, then English
        assertEquals("2 files", trf("%s files", 2))
    }

    @Test
    fun resourceNamesMatchTheGeneratedResources() {
        // tools/l10n/l10n.py names a string's resource the same way.
        assertEquals("l_f9312169efb2", AppStrings.resourceName("Pinned"))
    }
}
