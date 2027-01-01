package com.music.etherealv2.data.listentogether

object JamInvite {

    const val ORIGIN = "https://ethereal-zeta-two.vercel.app"
    private const val LEGACY_ORIGIN = "https://bitchord.kushagrasingh.in"

    const val CODE_LENGTH = 6

    fun parse(value: String?): String? {
        val text = value?.trim() ?: return null
        val prefix = listOf("$ORIGIN/invite/", "$LEGACY_ORIGIN/invite/")
            .firstOrNull { text.startsWith(it, ignoreCase = true) }
            ?: return null

        val code = text.substring(prefix.length).substringBefore('?').substringBefore('#')
        if (code.length != CODE_LENGTH || !code.all(Char::isLetterOrDigit)) return null
        return code.uppercase()
    }

    fun url(code: String): String = "$ORIGIN/invite/${code.uppercase()}"
}
