package com.vega.assistant.companion

/** Instant opening lines per character. Other languages return null and are written by the model as before. */
object CompanionGreeting {
    fun line(type: CompanionType, language: String, user: String, sheCalled: Boolean): String? {
        val (hello, care) = when (language) {
            "English" -> when (type) {
                CompanionType.AMMA -> "Hello kanna!" to "Did you eat something?"
                CompanionType.NANNA -> "Hello $user!" to "How was your day, my child?"
                CompanionType.SISTER -> "Heyy $user!" to "Come on, tell me everything."
                CompanionType.BROTHER -> "Yo $user!" to "What's up with you?"
                CompanionType.BEST_FRIEND -> "Heyyy $user!" to "Finally! What's the news?"
                CompanionType.GIRLFRIEND, CompanionType.BOYFRIEND -> "Hi $user..." to "I'm happy to hear you. How are you?"
            }
            "Telugu" -> when (type) {
                CompanionType.AMMA -> "హలో కన్నా!" to "ఏమైనా తిన్నావా?"
                CompanionType.NANNA -> "హలో $user!" to "ఈ రోజు ఎలా గడిచింది?"
                CompanionType.SISTER, CompanionType.BROTHER, CompanionType.BEST_FRIEND -> "హేయ్ $user!" to "ఏంటి విశేషాలు?"
                CompanionType.GIRLFRIEND, CompanionType.BOYFRIEND -> "హాయ్ $user..." to "ఎలా ఉన్నావు?"
            }
            "Hindi" -> when (type) {
                CompanionType.AMMA -> "हेलो बेटा!" to "खाना खाया?"
                CompanionType.NANNA -> "हेलो $user!" to "आज का दिन कैसा था?"
                CompanionType.SISTER, CompanionType.BROTHER, CompanionType.BEST_FRIEND -> "अरे $user!" to "क्या चल रहा है?"
                CompanionType.GIRLFRIEND, CompanionType.BOYFRIEND -> "हाय $user..." to "कैसे हो?"
            }
            else -> return null
        }
        // when the character made the call, say why
        val why = if (!sheCalled) "" else when (language) {
            "Telugu" -> " నీ గొంతు వినాలనిపించింది."
            "Hindi" -> " बस आपकी आवाज़ सुननी थी।"
            else -> " I just wanted to hear your voice."
        }
        return "$hello$why $care"
    }
}
