package com.d4vram.feedvault.translate

/**
 * Adivina el idioma de un texto sin librerías (D-051): primero por el alfabeto (coreano, japonés, árabe…)
 * y, si es latino o cirílico, por las palabras más frecuentes de cada idioma.
 * ponytail: falla más que CLD2 en textos muy cortos y entre idiomas hermanos (gallego/portugués, bosnio/croata);
 * por eso el lector deja corregirlo con un toque. Si se queda corto, CLD2 en el .so (+1,3 MB, D-051).
 */
object LanguageGuess {
    fun guess(text: String): String? {
        val letters = text.filter(Char::isLetter)
        if (letters.isEmpty()) return null
        val scripts = letters.groupingBy { Character.UnicodeScript.of(it.code) }.eachCount()
        val main = scripts.maxBy { it.value }.key
        return when (main) {
            Character.UnicodeScript.HANGUL -> "ko"
            // El japonés mezcla kanji (HAN) con kana: con cualquier kana, japonés.
            Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA -> "ja"
            Character.UnicodeScript.HAN -> when {
                Character.UnicodeScript.HIRAGANA in scripts || Character.UnicodeScript.KATAKANA in scripts -> "ja"
                letters.count { it in TRADITIONAL } > letters.count { it in SIMPLIFIED } -> "zh-Hant"
                else -> "zh-Hans"
            }
            Character.UnicodeScript.GREEK -> "el"
            Character.UnicodeScript.HEBREW -> "he"
            Character.UnicodeScript.THAI -> "th"
            Character.UnicodeScript.GEORGIAN -> null // Mozilla no tiene modelo
            Character.UnicodeScript.BENGALI -> "bn"
            Character.UnicodeScript.GUJARATI -> "gu"
            Character.UnicodeScript.KANNADA -> "kn"
            Character.UnicodeScript.MALAYALAM -> "ml"
            Character.UnicodeScript.TAMIL -> "ta"
            Character.UnicodeScript.TELUGU -> "te"
            Character.UnicodeScript.DEVANAGARI -> byWords(text, DEVANAGARI_WORDS) ?: "hi"
            Character.UnicodeScript.ARABIC -> byWords(text, ARABIC_WORDS) ?: "ar"
            Character.UnicodeScript.CYRILLIC -> byWords(text, CYRILLIC_WORDS) ?: "ru"
            Character.UnicodeScript.LATIN -> byWords(text, LATIN_WORDS) ?: "en"
            else -> null
        }
    }

    /** El idioma cuyas palabras frecuentes aparecen más veces; null si ninguna aparece. */
    private fun byWords(text: String, words: Map<String, Set<String>>): String? {
        val tokens = WORD.findAll(text.lowercase()).map { it.value }.toList()
        val scores = words.mapValues { (_, set) -> tokens.count { it in set } }
        val best = scores.maxBy { it.value }
        return best.key.takeIf { best.value > 0 }
    }

    private val WORD = Regex("""[\p{L}']+""")

    private fun w(s: String) = s.split(' ').toSet()

    // Palabras cortas y muy frecuentes de cada idioma, elegidas para que se pisen poco entre sí.
    private val LATIN_WORDS = mapOf(
        "en" to w("the and is are of to in that it you this was for with have not but what they be"),
        "es" to w("el la los las que es y en un una por para con del se no lo pero muy como está son"),
        "pt" to w("o os as que é e em um uma por para com do da não mas muito como está são você"),
        "fr" to w("le la les des est et un une que pour avec pas dans ce qui sur je vous mais très c'est"),
        "it" to w("il lo gli che è e un una per con del della non ma sono molto questo anche come"),
        "de" to w("der die das und ist nicht ein eine mit auf für ich sie es zu den dem auch sehr"),
        "nl" to w("de het een en is van niet dat op met voor zijn je ik maar ook heel wat"),
        "ca" to w("el la els les que és i en un una per amb del no però molt com està són"),
        "gl" to w("o os as que é e en un unha por para con do da non pero moi como está son"),
        "eu" to w("eta da ez du bat dira ere baina oso hau zer dut dute naiz zen"),
        "pl" to w("i w nie się na jest to że z do jak ale co tak już bardzo są"),
        "cs" to w("a je se na to že v ve s jak ale jsem byl jsou co tak velmi už"),
        "sk" to w("a je sa na to že v vo s ako ale som bol sú čo tak veľmi už"),
        "sl" to w("in je se na da v z za ki so ne pa tudi kot zelo sem"),
        "hr" to w("i je se na da u za su ne što kao ali sam bio vrlo koji"),
        "ro" to w("și este în nu un o că pe la cu de pentru care sunt foarte dar"),
        "hu" to w("a az és hogy nem egy is van meg de csak már nagyon volt ez"),
        "fi" to w("ja on ei se että oli ovat mutta kuin myös hän tämä kun niin"),
        "et" to w("ja on ei see et oli aga kui ka mis väga olen nad"),
        "lv" to w("un ir ka nav ar par uz bet kā to es tas ļoti"),
        "lt" to w("ir yra kad ne su į bet kaip tai aš labai jis buvo"),
        "da" to w("og er det at en ikke med på til jeg som har de men meget"),
        "sv" to w("och är det att en inte med på till jag som har de men mycket"),
        "nb" to w("og er det at en ikke med på til jeg som har de men veldig"),
        "is" to w("og er að það ekki með á til ég sem hann en mjög"),
        "tr" to w("ve bir bu da de için ile ne çok var değil ama gibi daha"),
        "az" to w("və bir bu da də üçün ilə nə çox var deyil amma kimi"),
        "id" to w("dan yang di ini itu tidak dengan untuk dari ada saya akan"),
        "ms" to w("dan yang di ini itu tidak dengan untuk dari ada saya akan boleh"),
        "tl" to w("ang ng sa na at mga ay hindi ko siya ito para"),
        "vi" to w("và là của có không một những được cho này người"),
        "sq" to w("dhe është në një që për me nuk të se shumë"),
        "af" to w("en die is van nie het 'n in dat ek wat met"),
    )
    private val CYRILLIC_WORDS = mapOf(
        "ru" to w("и в не на что это я с как но он она так все очень"),
        "uk" to w("і в не на що це я з як але він вона так дуже та"),
        "bg" to w("и в не на че това е с как но той тя са много"),
        "sr" to w("и у не на да је се са као али он она су веома"),
        "be" to w("і ў не на што гэта я з як але ён яна так вельмі"),
    )
    private val ARABIC_WORDS = mapOf(
        "ar" to w("في من على أن هذا التي الذي إلى كان مع"),
        "fa" to w("و در به از که این را با است برای"),
        "ur" to w("اور میں کے کی ہے کہ یہ سے کو نہیں"),
    )
    private val DEVANAGARI_WORDS = mapOf(
        "hi" to w("और है के में की को से यह नहीं हैं"),
        "mr" to w("आणि आहे च्या मध्ये हे नाही ते की"),
    )
    // Caracteres frecuentes que cambian entre chino tradicional y simplificado.
    private const val TRADITIONAL = "們這個來說時會為對國學們後過還開關門長東車見點體愛"
    private const val SIMPLIFIED = "们这个来说时会为对国学们后过还开关门长东车见点体爱"
}
