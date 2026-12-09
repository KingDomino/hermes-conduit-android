package app.conduit.android.voice

/**
 * The voice behind the conversation sheet. iOS offers Classic plus the live
 * providers (Gemini Live, Qwen Live, GPT-Live, Grok Live, Local Live);
 * this port has Classic, Gemini Live, Qwen Live and Grok Live. The others need their own wire
 * protocols and are listed in `docs/superpowers/TODO.md` (Plan 4).
 */
enum class VoiceMode(val key: String, val title: String) {
    Classic("classic", "Classic"),
    GeminiLive("gemini", "Gemini Live"),
    QwenLive("qwen", "Qwen Live"),
    GrokLive("grok", "Grok Live");

    /** The live provider behind this mode; null for Classic. */
    val liveProvider: app.conduit.android.voice.live.DirectLiveProvider?
        get() = when (this) {
            Classic -> null
            GeminiLive -> app.conduit.android.voice.live.DirectLiveProvider.Gemini
            QwenLive -> app.conduit.android.voice.live.DirectLiveProvider.Qwen
            GrokLive -> app.conduit.android.voice.live.DirectLiveProvider.Grok
        }

    companion object {
        fun of(key: String?): VoiceMode = entries.firstOrNull { it.key == key } ?: Classic
    }
}
