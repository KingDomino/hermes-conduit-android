package app.conduit.android.voice

/**
 * The voice behind the conversation sheet. iOS offers Classic plus the live
 * providers (Gemini Live, Qwen Live, GPT-Live, Grok Live, Local Live);
 * this port has Classic and Gemini Live. The others need their own wire
 * protocols and are listed in `docs/superpowers/TODO.md` (Plan 4).
 */
enum class VoiceMode(val key: String, val title: String) {
    Classic("classic", "Classic"),
    GeminiLive("gemini", "Gemini Live");

    companion object {
        fun of(key: String?): VoiceMode = entries.firstOrNull { it.key == key } ?: Classic
    }
}
