package app.conduit.android.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlin.math.abs
import kotlin.math.floor

/**
 * The profile settings pages' data, ported from iOS
 * `Conduit/Views/AuxiliaryViews.swift` (`ProfileSettingControl`,
 * `ProfileSettingField`, `ProfileSettingSection`, `SettingsView`'s
 * `workspaceSections` / `memorySections` / `advancedSections`,
 * `ChatSettingsDetail.fields`) and the value conversions in
 * `Conduit/Services/AppState+ProfileConfig.swift`
 * (`profileSettingValue` / `setProfileSettingValue`). No Android types.
 */
sealed class ProfileSettingControl {
    data class Toggle(val defaultValue: Boolean) : ProfileSettingControl()
    data class TextToggle(
        val onValue: String,
        val offValue: String,
        val defaultValue: Boolean,
    ) : ProfileSettingControl()

    data class Options(
        val options: List<String>,
        val defaultValue: String,
    ) : ProfileSettingControl()

    data class LabeledOptions(
        val options: List<LabeledOption>,
        val defaultValue: String,
    ) : ProfileSettingControl()

    data class Text(val defaultValue: String) : ProfileSettingControl()
    data class Number(val defaultValue: Double) : ProfileSettingControl()

    /** One string per line, saved as a list (`command_allowlist`). */
    data object StringList : ProfileSettingControl()

    /** An IANA time zone name, blank for the server's local time. */
    data object TimeZone : ProfileSettingControl()
}

data class LabeledOption(val value: String, val label: String)

data class ProfileSettingField(
    val key: String,
    val label: String,
    val help: String,
    val control: ProfileSettingControl,
    /** Shown only when the gateway's config schema has the key. */
    val requiresSchema: Boolean = false,
)

data class ProfileSettingSection(
    val title: String,
    /** The iOS section's SF Symbol, kept for callers that want a glyph. */
    val symbol: String,
    val fields: List<ProfileSettingField>,
)

/** One config value, as iOS `ProfileSettingValue`. */
sealed class ProfileSettingValue {
    data class Bool(val value: Boolean) : ProfileSettingValue()
    data class Text(val value: String) : ProfileSettingValue()
    data class Number(val value: Double) : ProfileSettingValue()
    data class StringList(val value: List<String>) : ProfileSettingValue()

    val boolValue: Boolean?
        get() = (this as? Bool)?.value

    val textValue: String?
        get() = when (this) {
            is Text -> value
            is Number -> numberText(value)
            is Bool -> if (value) "true" else "false"
            is StringList -> value.joinToString("\n")
        }

    val listValue: List<String>?
        get() = (this as? StringList)?.value

    /** The element a config write stores. */
    fun toJsonElement(): JsonElement = when (this) {
        is Bool -> JsonPrimitive(value)
        is Text -> JsonPrimitive(value)
        // A whole number stays an integer in the config: Hermes' limits and
        // counts are ints, and "300.0" would turn one into a float.
        is Number -> if (value == floor(value) && abs(value) < 1e15) JsonPrimitive(value.toLong()) else JsonPrimitive(value)
        is StringList -> JsonArray(value.map { JsonPrimitive(it) })
    }

    companion object {
        /** Whole numbers read "300", not "300.0" (iOS `numberText`). */
        fun numberText(value: Double): String =
            if (value == floor(value) && abs(value) < 1e15) value.toLong().toString() else value.toString()

        /**
         * What someone typed in a number field: a comma decimal separator is
         * accepted, spaces around it are ignored, and NaN/infinity are refused.
         */
        fun parseNumber(raw: String): Double? {
            val trimmed = raw.trim()
            val value = trimmed.toDoubleOrNull() ?: run {
                if (trimmed.contains('.')) return null
                if (trimmed.count { it == ',' } != 1) return null
                trimmed.replace(',', '.').toDoubleOrNull()
            } ?: return null
            return if (value.isFinite()) value else null
        }
    }
}

/** One key in `GET /api/config/schema` (iOS `ProfileConfigSchema.Field`). */
data class ProfileConfigField(
    val type: String,
    val options: List<String> = emptyList(),
)

/**
 * The gateway's `GET /api/config/schema`: every config key it knows, by dot
 * path, with its type and fixed choices. Empty when it can't be read, which
 * the pages take to mean "show every setting" (iOS `ProfileConfigSchema`).
 */
data class ProfileConfigSchema(
    val fields: Map<String, ProfileConfigField> = emptyMap(),
) {
    val isEmpty: Boolean get() = fields.isEmpty()

    operator fun get(key: String): ProfileConfigField? = fields[key]

    /**
     * The field as this gateway's schema describes it: null when the schema
     * lacks a key it requires, and an empty choice list filled from the
     * schema's own choices (iOS `ProfileSettingField.resolved(with:)`).
     */
    fun resolve(field: ProfileSettingField): ProfileSettingField? {
        if (isEmpty) return field
        val entry = fields[field.key] ?: return if (field.requiresSchema) null else field
        val control = field.control
        if (control is ProfileSettingControl.Options && control.options.isEmpty() && entry.options.isNotEmpty()) {
            return field.copy(control = control.copy(options = entry.options))
        }
        return field
    }

    companion object {
        fun fromJson(json: JsonObject): ProfileConfigSchema {
            val raw = json["fields"] as? JsonObject ?: JsonObject(emptyMap())
            val fields = raw.mapNotNull { (key, value) ->
                val entry = value as? JsonObject ?: return@mapNotNull null
                val options = (entry["options"] as? JsonArray)
                    ?.mapNotNull { (it as? JsonPrimitive)?.takeIf { primitive -> primitive.isString }?.content }
                    .orEmpty()
                key to ProfileConfigField(
                    type = (entry["type"] as? JsonPrimitive)?.contentOrNull ?: "string",
                    options = options,
                )
            }.toMap()
            return ProfileConfigSchema(fields)
        }
    }
}

/** The choices the dynamic settings gain from the dashboard (iOS `ProfileConfigOptions`). */
data class ProfileConfigOptions(
    val personalities: List<String> = emptyList(),
    val memoryProviders: List<String> = emptyList(),
    /** Hermes' built-in engine is "compressor" (iOS's initial value). */
    val contextEngines: List<String> = listOf("compressor"),
)

/**
 * The four Settings pages' fields and sections, and the config value
 * conversions, copied from iOS.
 */
object ProfileSettings {

    // The settings rows' own keys: no config value of that name is kept; each
    // is worked out from two `display` keys (iOS ReasoningDisplayMode and
    // ToolCardsOpenMode).
    const val REASONING_DISPLAY_KEY = "conduit.reasoning_display"
    const val TOOL_CARDS_OPEN_KEY = "conduit.tool_cards_open"

    private const val THINKING_ON_REQUEST_KEY = "conduit_thinking_on_request"
    private const val OPEN_RUNNING_STEPS_KEY = "conduit_open_running_steps"

    const val REASONING_SHOW = "show"
    const val REASONING_ON_REQUEST = "on_request"
    const val REASONING_OFF = "off"

    const val TOOL_CARDS_ALWAYS = "always"
    const val TOOL_CARDS_RUNNING = "running"
    const val TOOL_CARDS_NEVER = "never"

    /** Hermes' own personalities, offered before it says which it has. */
    val builtInPersonalities: List<String> = listOf(
        "helpful", "concise", "technical", "creative", "teacher", "kawaii", "catgirl",
        "pirate", "shakespeare", "surfer", "noir", "uwu", "philosopher", "hype",
    )

    /** Settings > Models & providers' "Speed & limits" fields (iOS `SettingsView.modelFields`). */
    val modelFields: List<ProfileSettingField> = listOf(
        ProfileSettingField(
            key = "agent.service_tier",
            label = "Fast mode",
            help = "When Hermes asks the provider for faster priority processing, on models that offer it.",
            control = ProfileSettingControl.Options(emptyList(), ""),
            requiresSchema = true,
        ),
        ProfileSettingField(
            key = "model_context_length",
            label = "Context window",
            help = "Overrides the main model's context window, in tokens. 0 uses the model's own size.",
            control = ProfileSettingControl.Number(0.0),
            requiresSchema = true,
        ),
    )

    /** Settings > Chat's Hermes fields (iOS `ChatSettingsDetail.fields`). */
    val chatFields: List<ProfileSettingField> = listOf(
        ProfileSettingField(
            key = "display.personality",
            label = "Personality",
            help = "Default response style for new conversations.",
            control = ProfileSettingControl.Options(emptyList(), ""),
        ),
        ProfileSettingField(
            key = "timezone",
            label = "Timezone",
            help = "Used for dates, reminders, and scheduled work.",
            control = ProfileSettingControl.TimeZone,
        ),
        ProfileSettingField(
            key = REASONING_DISPLAY_KEY,
            label = "Thinking",
            help = "Show puts Hermes' thinking in every chat. On request hides it, with Show thinking in a run's menu and a reply's ⋯. Off hides it everywhere.",
            control = ProfileSettingControl.LabeledOptions(
                listOf(
                    LabeledOption(REASONING_SHOW, "Show in every chat"),
                    LabeledOption(REASONING_ON_REQUEST, "On request"),
                    LabeledOption(REASONING_OFF, "Off"),
                ),
                REASONING_SHOW,
            ),
        ),
        ProfileSettingField(
            key = "display.tool_progress",
            label = "Tool cards",
            help = "Show tool calls and expandable details in conversations.",
            control = ProfileSettingControl.TextToggle("all", "off", true),
        ),
        ProfileSettingField(
            key = TOOL_CARDS_OPEN_KEY,
            label = "Open tool cards",
            help = "Always keeps steps and tool details open. While running opens the steps Hermes is working on, then folds them when the reply is done. When I open them keeps steps folded until you open them.",
            control = ProfileSettingControl.LabeledOptions(
                listOf(
                    LabeledOption(TOOL_CARDS_ALWAYS, "Always"),
                    LabeledOption(TOOL_CARDS_RUNNING, "While running"),
                    LabeledOption(TOOL_CARDS_NEVER, "When I open them"),
                ),
                TOOL_CARDS_RUNNING,
            ),
        ),
        ProfileSettingField(
            key = "display.memory_notifications",
            label = "Self-improvement updates",
            help = "Choose whether Conduit follows Hermes, always shows, or never shows maintenance updates.",
            control = ProfileSettingControl.LabeledOptions(
                listOf(
                    LabeledOption("default", "Use Hermes default"),
                    LabeledOption("on", "Always show"),
                    LabeledOption("off", "Never show"),
                ),
                "default",
            ),
        ),
        ProfileSettingField(
            key = "agent.image_input_mode",
            label = "Image attachments",
            help = "How Hermes supplies images to a model.",
            control = ProfileSettingControl.Options(listOf("auto", "native", "text"), "auto"),
        ),
        ProfileSettingField(
            key = "sessions.auto_archive",
            label = "Auto-archive stale chats",
            help = "Archive chats nobody has touched for a while. Pinned chats stay, and nothing is deleted.",
            control = ProfileSettingControl.Toggle(false),
            requiresSchema = true,
        ),
        ProfileSettingField(
            key = "sessions.auto_archive_days",
            label = "Archive after (days)",
            help = "Days without activity before a chat is archived.",
            control = ProfileSettingControl.Number(3.0),
            requiresSchema = true,
        ),
    )

    /** Settings > Approvals & safety (iOS `SettingsView.workspaceSections`). */
    val workspaceSections: List<ProfileSettingSection> = listOf(
        ProfileSettingSection(
            title = "Workspace",
            symbol = "folder",
            fields = listOf(
                ProfileSettingField(
                    "terminal.cwd",
                    "Default working directory",
                    "Server-side path for new workspaces.",
                    ProfileSettingControl.Text(""),
                ),
                ProfileSettingField(
                    "code_execution.mode",
                    "Code execution mode",
                    "Default execution boundary.",
                    ProfileSettingControl.Options(listOf("project", "strict"), "project"),
                ),
                ProfileSettingField(
                    "terminal.persistent_shell",
                    "Persistent shell",
                    "SSH backend: keep exported variables between commands. The working directory always carries over.",
                    ProfileSettingControl.Toggle(true),
                    requiresSchema = true,
                ),
                ProfileSettingField(
                    "terminal.env_passthrough",
                    "Environment passthrough",
                    "Environment variables passed into tool commands, one per line.",
                    ProfileSettingControl.StringList,
                    requiresSchema = true,
                ),
                ProfileSettingField(
                    "file_read_max_chars",
                    "File read limit",
                    "Most characters Hermes reads from a file in one request.",
                    ProfileSettingControl.Number(100_000.0),
                    requiresSchema = true,
                ),
            ),
        ),
        ProfileSettingSection(
            title = "Safety",
            symbol = "checkmark.shield",
            fields = listOf(
                ProfileSettingField(
                    "approvals.mode",
                    "Approval mode",
                    "Manual asks before every action that needs approval, Smart lets Hermes judge each action and ask when it's risky, and Off runs without asking. It applies to every chat in this profile, and the Model sheet changes it too.",
                    ProfileSettingControl.Options(listOf("manual", "smart", "off"), "smart"),
                ),
                ProfileSettingField(
                    "approvals.timeout",
                    "Approval timeout",
                    "Seconds an approval request waits before it times out.",
                    ProfileSettingControl.Number(300.0),
                    requiresSchema = true,
                ),
                ProfileSettingField(
                    "agent.clarify_timeout",
                    "Question timeout",
                    "Seconds a question from Hermes waits for your answer before Hermes goes on without one. 0 means no limit.",
                    ProfileSettingControl.Number(90.0),
                    requiresSchema = true,
                ),
                ProfileSettingField(
                    "approvals.mcp_reload_confirm",
                    "Confirm connector reloads",
                    "Ask before Hermes reloads its MCP connectors.",
                    ProfileSettingControl.Toggle(true),
                    requiresSchema = true,
                ),
                ProfileSettingField(
                    "command_allowlist",
                    "Command allowlist",
                    "Command patterns you approved permanently, one per line. Remove a line to be asked again.",
                    ProfileSettingControl.StringList,
                    requiresSchema = true,
                ),
                ProfileSettingField(
                    "security.redact_secrets",
                    "Redact secrets",
                    "Hide detected credentials from tool output where possible.",
                    ProfileSettingControl.Toggle(true),
                ),
                ProfileSettingField(
                    "security.allow_private_urls",
                    "Allow private URLs",
                    "Permit tool access to private-network URLs.",
                    ProfileSettingControl.Toggle(false),
                ),
                ProfileSettingField(
                    "checkpoints.enabled",
                    "File checkpoints",
                    "Snapshot files before Hermes edits them, so changes can be rolled back.",
                    ProfileSettingControl.Toggle(false),
                    requiresSchema = true,
                ),
            ),
        ),
        ProfileSettingSection(
            title = "Browser",
            symbol = "globe",
            fields = listOf(
                ProfileSettingField(
                    "browser.use_real_profile",
                    "Use my real browser profile",
                    "Browse with a copy of the host's default Chromium browser profile, including its logins.",
                    ProfileSettingControl.Toggle(false),
                    requiresSchema = true,
                ),
                ProfileSettingField(
                    "browser.allow_private_urls",
                    "Browser private URLs",
                    "Let the browser open private-network addresses.",
                    ProfileSettingControl.Toggle(false),
                    requiresSchema = true,
                ),
                ProfileSettingField(
                    "browser.auto_local_for_private_urls",
                    "Local browser for private URLs",
                    "Open private-network addresses in a local browser even when a cloud browser is set up.",
                    ProfileSettingControl.Toggle(true),
                    requiresSchema = true,
                ),
            ),
        ),
    )

    /** Settings > Memory & delegation (iOS `SettingsView.memorySections`). */
    val memorySections: List<ProfileSettingSection> = listOf(
        ProfileSettingSection(
            title = "Memory",
            symbol = "brain.head.profile",
            fields = listOf(
                ProfileSettingField(
                    "memory.provider",
                    "Memory provider",
                    "Provider used for long-term memory.",
                    ProfileSettingControl.Options(emptyList(), ""),
                ),
                ProfileSettingField(
                    "memory.memory_enabled",
                    "Long-term memory",
                    "Allow Hermes to retain relevant working memory.",
                    ProfileSettingControl.Toggle(true),
                ),
                ProfileSettingField(
                    "memory.user_profile_enabled",
                    "User profile memory",
                    "Allow Hermes to maintain user preferences.",
                    ProfileSettingControl.Toggle(true),
                ),
                ProfileSettingField(
                    "memory.memory_char_limit",
                    "Memory budget",
                    "Most characters of saved memory Hermes keeps.",
                    ProfileSettingControl.Number(2200.0),
                    requiresSchema = true,
                ),
                ProfileSettingField(
                    "memory.user_char_limit",
                    "Profile budget",
                    "Most characters of user profile Hermes keeps.",
                    ProfileSettingControl.Number(1375.0),
                    requiresSchema = true,
                ),
            ),
        ),
        ProfileSettingSection(
            title = "Context",
            symbol = "circle.dotted.circle",
            fields = listOf(
                ProfileSettingField(
                    "context.engine",
                    "Context engine",
                    "Installed context-management engine.",
                    ProfileSettingControl.Options(emptyList(), "compressor"),
                ),
                ProfileSettingField(
                    "compression.enabled",
                    "Context compression",
                    "Compress older context when the window becomes crowded.",
                    ProfileSettingControl.Toggle(true),
                ),
                ProfileSettingField(
                    "compression.threshold",
                    "Compression threshold",
                    "Fraction of the context window that starts compression.",
                    ProfileSettingControl.Number(0.8),
                ),
                ProfileSettingField(
                    "compression.target_ratio",
                    "Compression target",
                    "Fraction retained after compression.",
                    ProfileSettingControl.Number(0.5),
                ),
                ProfileSettingField(
                    "compression.protect_last_n",
                    "Protected recent messages",
                    "Recent messages left intact by compression.",
                    ProfileSettingControl.Number(8.0),
                ),
                ProfileSettingField(
                    "compression.codex_gpt55_autoraise",
                    "Codex compression auto-raise",
                    "Start compression at 85% for supported ChatGPT Codex sign-in models.",
                    ProfileSettingControl.Toggle(true),
                    requiresSchema = true,
                ),
                ProfileSettingField(
                    "auxiliary.compression.timeout",
                    "Compression timeout",
                    "Seconds to wait for the compression model on each call. Raise it for slow local models.",
                    ProfileSettingControl.Number(120.0),
                    requiresSchema = true,
                ),
            ),
        ),
        ProfileSettingSection(
            title = "Delegation",
            symbol = "point.3.connected.trianglepath.dotted",
            fields = listOf(
                ProfileSettingField(
                    "delegation.max_concurrent_children",
                    "Concurrent delegate agents",
                    "Maximum child agents that can work at once.",
                    ProfileSettingControl.Number(10.0),
                ),
                ProfileSettingField(
                    "delegation.max_iterations",
                    "Delegate turn limit",
                    "Most turns one delegate agent can take.",
                    ProfileSettingControl.Number(250.0),
                    requiresSchema = true,
                ),
                ProfileSettingField(
                    "delegation.child_timeout_seconds",
                    "Delegate timeout",
                    "Seconds before a delegate agent is stopped. 0 means no limit.",
                    ProfileSettingControl.Number(0.0),
                    requiresSchema = true,
                ),
                ProfileSettingField(
                    "delegation.max_spawn_depth",
                    "Delegation depth",
                    "Levels of delegate agents that can start their own. 1 means delegates can't.",
                    ProfileSettingControl.Number(1.0),
                    requiresSchema = true,
                ),
                ProfileSettingField(
                    "delegation.orchestrator_enabled",
                    "Coordinating delegates",
                    "Let a delegate agent start and coordinate its own delegates, up to the depth above.",
                    ProfileSettingControl.Toggle(true),
                    requiresSchema = true,
                ),
                ProfileSettingField(
                    "delegation.subagent_auto_approve",
                    "Delegates approve commands",
                    "Delegate agents can't ask you. On, they approve a command once; off, they decline it.",
                    ProfileSettingControl.Toggle(false),
                    requiresSchema = true,
                ),
                ProfileSettingField(
                    "delegation.independent_completions",
                    "Results as each finishes",
                    "Background delegate agents report one by one, not all together at the end.",
                    ProfileSettingControl.Toggle(false),
                    requiresSchema = true,
                ),
                ProfileSettingField(
                    "delegation.gateway_mode",
                    "Delegation in chats",
                    "Inline waits for delegates inside the reply; Background lets the reply finish first. Auto is inline when progress messages are off.",
                    ProfileSettingControl.LabeledOptions(
                        listOf(
                            LabeledOption("auto", "Auto"),
                            LabeledOption("inline", "Inline"),
                            LabeledOption("background", "Background"),
                        ),
                        "auto",
                    ),
                    requiresSchema = true,
                ),
                ProfileSettingField(
                    "delegation.inherit_mcp_toolsets",
                    "Delegates keep connectors",
                    "A delegate given fewer tools still keeps your connectors' tools.",
                    ProfileSettingControl.Toggle(true),
                    requiresSchema = true,
                ),
                ProfileSettingField(
                    "delegation.max_summary_chars",
                    "Delegate result limit",
                    "Most characters of one delegate's result; the rest is saved to a file. 0 means no limit.",
                    ProfileSettingControl.Number(24_000.0),
                    requiresSchema = true,
                ),
                ProfileSettingField(
                    "delegation.compression_threshold_tokens",
                    "Delegate compression cap",
                    "Tokens at which a delegate compresses its context, 16000 or more. 0 follows the main setting.",
                    ProfileSettingControl.Number(0.0),
                    requiresSchema = true,
                ),
                ProfileSettingField(
                    "delegation.surface_child_process_notifications",
                    "Delegate command alerts",
                    "Tell the chat when a delegate's background command finishes or matches what it watches for.",
                    ProfileSettingControl.Toggle(false),
                    requiresSchema = true,
                ),
                ProfileSettingField(
                    "delegation.prefix_stagger_seconds",
                    "Delegate start wait",
                    "Seconds delegates started together wait for the first to begin answering, so they share its cached prompt. 0 means off.",
                    ProfileSettingControl.Number(0.0),
                    requiresSchema = true,
                ),
            ),
        ),
    )

    /** Settings > Advanced (iOS `SettingsView.advancedSections`). */
    val advancedSections: List<ProfileSettingSection> = listOf(
        ProfileSettingSection(
            title = "Runtime",
            symbol = "cpu",
            fields = listOf(
                ProfileSettingField(
                    "agent.max_turns",
                    "Turn limit",
                    "Most tool-calling turns before Hermes stops a run. 0 means no limit.",
                    ProfileSettingControl.Number(0.0),
                    requiresSchema = true,
                ),
                ProfileSettingField(
                    "agent.api_max_retries",
                    "API retries",
                    "How many times Hermes retries a failed model request.",
                    ProfileSettingControl.Number(3.0),
                    requiresSchema = true,
                ),
            ),
        ),
        ProfileSettingSection(
            title = "Terminal",
            symbol = "terminal",
            fields = listOf(
                ProfileSettingField(
                    "terminal.timeout",
                    "Command timeout",
                    "Seconds a terminal command can run.",
                    ProfileSettingControl.Number(180.0),
                    requiresSchema = true,
                ),
                ProfileSettingField(
                    "terminal.docker_image",
                    "Docker image",
                    "Image used when the terminal backend is Docker.",
                    ProfileSettingControl.Text(""),
                    requiresSchema = true,
                ),
                ProfileSettingField(
                    "terminal.singularity_image",
                    "Singularity image",
                    "Image used when the terminal backend is Singularity.",
                    ProfileSettingControl.Text(""),
                    requiresSchema = true,
                ),
                ProfileSettingField(
                    "terminal.modal_image",
                    "Modal image",
                    "Image used when the terminal backend is Modal.",
                    ProfileSettingControl.Text(""),
                    requiresSchema = true,
                ),
                ProfileSettingField(
                    "terminal.daytona_image",
                    "Daytona image",
                    "Image used when the terminal backend is Daytona.",
                    ProfileSettingControl.Text(""),
                    requiresSchema = true,
                ),
            ),
        ),
        ProfileSettingSection(
            title = "Files & output",
            symbol = "doc.text",
            fields = listOf(
                ProfileSettingField(
                    "tool_output.max_bytes",
                    "Terminal output limit",
                    "Most bytes of command output Hermes reads.",
                    ProfileSettingControl.Number(50_000.0),
                    requiresSchema = true,
                ),
                ProfileSettingField(
                    "tool_output.max_lines",
                    "File page limit",
                    "Most lines Hermes reads from a file at once.",
                    ProfileSettingControl.Number(2000.0),
                    requiresSchema = true,
                ),
                ProfileSettingField(
                    "tool_output.max_line_length",
                    "Line length limit",
                    "Longer lines are cut to this many characters.",
                    ProfileSettingControl.Number(2000.0),
                    requiresSchema = true,
                ),
                ProfileSettingField(
                    "checkpoints.max_snapshots",
                    "Checkpoint limit",
                    "Most file snapshots kept for rolling back.",
                    ProfileSettingControl.Number(20.0),
                    requiresSchema = true,
                ),
            ),
        ),
        ProfileSettingSection(
            title = "Updates",
            symbol = "arrow.down.circle",
            fields = listOf(
                ProfileSettingField(
                    "updates.non_interactive_local_changes",
                    "Local changes on update",
                    "When Hermes updates itself from an app, keep local source edits or throw them away. Terminal updates always ask.",
                    ProfileSettingControl.Options(listOf("stash", "discard"), "stash"),
                    requiresSchema = true,
                ),
            ),
        ),
    )

    /** Every key on a page, in screen order. */
    fun keys(fields: List<ProfileSettingField>, sections: List<ProfileSettingSection>): List<String> =
        (fields + sections.flatMap { it.fields }).map { it.key }

    /** The field's current choice list: the page's dynamic override, else its schema-filled options. */
    fun choices(field: ProfileSettingField, options: ProfileConfigOptions): List<String> {
        val override = when (field.key) {
            "memory.provider" -> options.memoryProviders
            "context.engine" -> options.contextEngines
            "display.personality" -> listOf("") + builtInPersonalities + options.personalities
            else -> null
        }
        if (!override.isNullOrEmpty()) return override
        return (field.control as? ProfileSettingControl.Options)?.options.orEmpty()
    }

    /**
     * `context.engine` as Hermes runs it: "default" or "custom" from an older
     * Conduit has no such engine, so the built-in compressor is shown.
     */
    fun shownValue(key: String, value: String): String =
        if (key == "context.engine" && (value == "default" || value == "custom")) "compressor" else value

    /** The English display name of a config value; the value itself is never translated. */
    fun labelFor(fieldKey: String, value: String): String {
        if (value.isEmpty()) return "Default"
        return optionValueDisplay[fieldKey]?.get(value) ?: value
    }

    private val optionValueDisplay: Map<String, Map<String, String>> = mapOf(
        "approvals.mode" to mapOf("manual" to "Manual", "smart" to "Smart", "off" to "Off"),
        "code_execution.mode" to mapOf("project" to "Project", "strict" to "Strict"),
        "agent.image_input_mode" to mapOf(
            "auto" to "Automatic",
            "native" to "Native images",
            "text" to "Text only",
        ),
        "agent.service_tier" to mapOf(
            "normal" to "Off",
            "fast" to "Always",
            "auto" to "Start of each turn",
            "cold" to "First turn only",
            "ultrafast" to "Ultrafast",
        ),
        "updates.non_interactive_local_changes" to mapOf(
            "stash" to "Keep them",
            "discard" to "Throw them away",
        ),
        "display.personality" to mapOf(
            "" to "Default",
            "helpful" to "Helpful",
            "concise" to "Concise",
            "technical" to "Technical",
            "creative" to "Creative",
            "teacher" to "Teacher",
            "kawaii" to "Kawaii",
            "catgirl" to "Catgirl",
            "pirate" to "Pirate",
            "shakespeare" to "Shakespeare",
            "surfer" to "Surfer",
            "noir" to "Noir",
            "uwu" to "uwu",
            "philosopher" to "Philosopher",
            "hype" to "Hype",
        ),
    )

    /**
     * The value at [key], with the two settings rows worked out from the
     * `display` block (iOS `profileSettings(in:keys:)`). Null when unset.
     */
    fun readValue(config: JsonObject, key: String): ProfileSettingValue? {
        when (key) {
            REASONING_DISPLAY_KEY -> {
                val display = config["display"] as? JsonObject
                val show = display.bool("show_reasoning") ?: true
                val onRequest = display.bool(THINKING_ON_REQUEST_KEY) ?: true
                val mode = when {
                    show -> REASONING_SHOW
                    onRequest -> REASONING_ON_REQUEST
                    else -> REASONING_OFF
                }
                return ProfileSettingValue.Text(mode)
            }
            TOOL_CARDS_OPEN_KEY -> {
                val display = config["display"] as? JsonObject
                val expandTools = display.bool("expand_tools") ?: false
                val openRunning = display.bool(OPEN_RUNNING_STEPS_KEY) ?: true
                val mode = when {
                    expandTools -> TOOL_CARDS_ALWAYS
                    openRunning -> TOOL_CARDS_RUNNING
                    else -> TOOL_CARDS_NEVER
                }
                return ProfileSettingValue.Text(mode)
            }
        }
        var current: JsonElement = config
        for (component in key.split('.')) {
            val objectValue = current as? JsonObject ?: return null
            current = objectValue[component] ?: return null
        }
        return valueOf(current)
    }

    /**
     * Whether [value] can be written for [key]: the Thinking and Open tool
     * cards rows only accept one of their own choices (iOS returns false
     * before it reads or writes anything).
     */
    fun canWrite(key: String, value: ProfileSettingValue): Boolean {
        val text = (value as? ProfileSettingValue.Text)?.value ?: return true
        return when (key) {
            REASONING_DISPLAY_KEY -> text in setOf(REASONING_SHOW, REASONING_ON_REQUEST, REASONING_OFF)
            TOOL_CARDS_OPEN_KEY -> text in setOf(TOOL_CARDS_ALWAYS, TOOL_CARDS_RUNNING, TOOL_CARDS_NEVER)
            else -> true
        }
    }

    /**
     * [config] with [key] set to [value], keeping every other key. Null when
     * the value can't be written (iOS `setProfileSetting`'s invalid Thinking
     * or Open tool cards choice).
     */
    fun writeValue(config: JsonObject, key: String, value: ProfileSettingValue): JsonObject? {
        if (!canWrite(key, value)) return null
        when (key) {
            REASONING_DISPLAY_KEY -> {
                val mode = (value as? ProfileSettingValue.Text)?.value ?: return null
                if (mode !in setOf(REASONING_SHOW, REASONING_ON_REQUEST, REASONING_OFF)) return null
                val display = (config["display"] as? JsonObject)?.toMutableMap() ?: mutableMapOf()
                display["show_reasoning"] = JsonPrimitive(mode == REASONING_SHOW)
                if (mode != REASONING_SHOW) display[THINKING_ON_REQUEST_KEY] = JsonPrimitive(mode == REASONING_ON_REQUEST)
                return JsonObject(config + ("display" to JsonObject(display)))
            }
            TOOL_CARDS_OPEN_KEY -> {
                val mode = (value as? ProfileSettingValue.Text)?.value ?: return null
                if (mode !in setOf(TOOL_CARDS_ALWAYS, TOOL_CARDS_RUNNING, TOOL_CARDS_NEVER)) return null
                val display = (config["display"] as? JsonObject)?.toMutableMap() ?: mutableMapOf()
                display["expand_tools"] = JsonPrimitive(mode == TOOL_CARDS_ALWAYS)
                if (mode != TOOL_CARDS_ALWAYS) display[OPEN_RUNNING_STEPS_KEY] = JsonPrimitive(mode == TOOL_CARDS_RUNNING)
                return JsonObject(config + ("display" to JsonObject(display)))
            }
        }
        return setNested(config, key, value.toJsonElement())
    }

    /** Reads a raw JSON value the way iOS `profileSettingValue` does. */
    fun valueOf(element: JsonElement): ProfileSettingValue? {
        if (element is JsonNull) return null
        if (element is JsonPrimitive) {
            // A JSON string that says "true" stays text: only a real boolean
            // literal counts, and a count of 1 reads as a number.
            if (element.isString) return ProfileSettingValue.Text(element.content)
            element.booleanOrNull?.let { return ProfileSettingValue.Bool(it) }
            element.doubleOrNull?.let { return ProfileSettingValue.Number(it) }
            return ProfileSettingValue.Text(element.content)
        }
        if (element is JsonArray) {
            return ProfileSettingValue.StringList(
                element.map { item ->
                    when {
                        item is JsonPrimitive && item.isString -> item.content
                        item is JsonPrimitive -> item.content
                        else -> item.toString()
                    }
                },
            )
        }
        return null
    }

    private fun setNested(config: JsonObject, key: String, value: JsonElement): JsonObject {
        val components = key.split('.')
        val leaf = components.last()
        fun put(into: JsonObject, path: List<String>): JsonObject {
            if (path.isEmpty()) return JsonObject(into + (leaf to value))
            val next = path.first()
            val child = into[next] as? JsonObject ?: JsonObject(emptyMap())
            return JsonObject(into + (next to put(child, path.drop(1))))
        }
        return put(config, components.dropLast(1))
    }

    private fun JsonObject?.bool(key: String): Boolean? =
        ((this?.get(key) as? JsonPrimitive)?.takeUnless { it.isString })?.booleanOrNull

    /**
     * The choices in `GET /api/dashboard/plugins/hub` and the config's
     * personality names (iOS `profileConfigOptions(config:plugins:)`).
     */
    fun options(config: JsonObject, plugins: JsonObject): ProfileConfigOptions {
        val personalities = ((config["agent"] as? JsonObject)?.get("personalities") as? JsonObject)
            ?.keys
            ?.sorted()
            ?: emptyList()
        val providers = plugins["providers"] as? JsonObject ?: JsonObject(emptyMap())
        val memoryProviders = (providers["memory_options"] as? JsonArray)
            ?.mapNotNull { option ->
                val objectValue = option as? JsonObject ?: return@mapNotNull null
                if ((objectValue["status"] as? JsonPrimitive)?.content != "ready") return@mapNotNull null
                (objectValue["name"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            }
            ?.sorted()
            .orEmpty()
        val contextOptions = (providers["context_options"] as? JsonArray).orEmpty()
        val pluginEngines = contextOptions.mapNotNull { option ->
            (option as? JsonObject)?.let { (it["name"] as? JsonPrimitive)?.takeIf { name -> name.isString }?.content }
        }.filter { it != "compressor" }.distinct().sorted()
        return ProfileConfigOptions(
            personalities = personalities,
            memoryProviders = memoryProviders,
            contextEngines = listOf("compressor") + pluginEngines,
        )
    }
}

/** The Settings rows that open a config-driven page. */
enum class ProfileSettingsPage {
    CHAT,
    MODEL,
    MEMORY,
    WORKSPACE,
    ADVANCED;

    val title: String
        get() = when (this) {
            CHAT -> "Chat"
            MODEL -> "Models & providers"
            MEMORY -> "Memory & delegation"
            WORKSPACE -> "Approvals & safety"
            ADVANCED -> "Advanced"
        }

    val subtitle: String
        get() = when (this) {
            CHAT, MODEL -> ""
            MEMORY -> "Long-term context and delegate-agent defaults."
            WORKSPACE -> "Working defaults and safeguards for this profile."
            ADVANCED -> "Limits and runtime defaults for this profile. Most profiles never need to change these."
        }

    /** The card's own title above its rows, as iOS names it when other sections share the page. */
    val fieldsHeader: String?
        get() = when (this) {
            CHAT -> "Hermes"
            MODEL -> "Speed & limits"
            else -> null
        }

    val fields: List<ProfileSettingField>
        get() = when (this) {
            CHAT -> ProfileSettings.chatFields
            MODEL -> ProfileSettings.modelFields
            else -> emptyList()
        }

    val sections: List<ProfileSettingSection>
        get() = when (this) {
            MEMORY -> ProfileSettings.memorySections
            WORKSPACE -> ProfileSettings.workspaceSections
            ADVANCED -> ProfileSettings.advancedSections
            CHAT, MODEL -> emptyList()
        }

    /** Every key on the page, in screen order. */
    val keys: List<String>
        get() = ProfileSettings.keys(fields, sections)
}
