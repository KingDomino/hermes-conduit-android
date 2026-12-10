package app.conduit.android.voice

/**
 * The voice behind the conversation sheet. iOS offers Classic plus the live
 * providers (Gemini Live, Qwen Live, GPT-Live, Grok Live, Local Live);
 * this port has Classic, Gemini Live, Qwen Live, Grok Live and Local Live
 * (Hermes-turns mode only: Local Live's agent mode, Live > Local, is not
 * ported). GPT-Live needs its own wire protocol and is listed in
 * `docs/superpowers/TODO.md` (Plan 4).
 */
enum class VoiceMode(val key: String, val title: String) {
    Classic("classic", "Classic"),
    GeminiLive("gemini", "Gemini Live"),
    QwenLive("qwen", "Qwen Live"),
    GrokLive("grok", "Grok Live"),

    /**
     * The user's own speech server (Hugging Face speech-to-speech), relayed by the Hermes host.
     * Not a [app.conduit.android.voice.live.DirectLiveProvider]: it runs its own session
     * ([app.conduit.android.voice.live.LocalLiveSession]) and gives every utterance to Hermes as a
     * chat turn, so it has no provider token or wire of its own.
     */
    LocalLive("local-live", "Local Live");

    /** The live provider behind this mode; null for Classic and Local Live. */
    val liveProvider: app.conduit.android.voice.live.DirectLiveProvider?
        get() = when (this) {
            Classic -> null
            GeminiLive -> app.conduit.android.voice.live.DirectLiveProvider.Gemini
            QwenLive -> app.conduit.android.voice.live.DirectLiveProvider.Qwen
            GrokLive -> app.conduit.android.voice.live.DirectLiveProvider.Grok
            // Local Live speaks the speech server's own wire through its own session: it is not a
            // DirectLiveProvider, so no provider token, apparatus or branch in GeminiLiveSession applies.
            LocalLive -> null
        }

    companion object {
        fun of(key: String?): VoiceMode = entries.firstOrNull { it.key == key } ?: Classic
    }
}
