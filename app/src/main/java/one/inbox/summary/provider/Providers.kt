package one.inbox.summary.provider

import one.inbox.BuildConfig
import java.net.URI

/** The wire format an endpoint speaks. */
enum class ProviderFormat { Anthropic, OpenAi }

/** A built-in provider's defaults. [format] is null only for the custom slot, where the owner picks it. */
data class ProviderPreset(
    val id: String,
    val name: String,
    val format: ProviderFormat?,
    val baseUrl: String,
    val model: String,
)

/** What a summary call needs: the preset defaults with the owner's overrides applied. */
data class ProviderConfig(
    val id: String,
    val displayName: String,
    val format: ProviderFormat,
    val baseUrl: String,
    val model: String,
)

/** This preset's defaults as a config (custom falls back to OpenAI-compatible). */
fun ProviderPreset.toConfig(): ProviderConfig =
    ProviderConfig(id, name, format ?: ProviderFormat.OpenAi, baseUrl, model)

/**
 * The providers offered in Settings, in display order. Default models are only starting points
 * (they go stale); the model is always editable and "Load models" asks the endpoint for its list.
 */
object Providers {
    /** Stays Claude even though One Inbox AI is listed first: installs with no choice saved use Claude's key. */
    const val DEFAULT_ID = "anthropic"
    const val CUSTOM_ID = "custom"

    /** The owner's own paid service: no key, model or URL to set; the Play subscription is the key. */
    const val ONE_INBOX_ID = "oneinbox"

    private val OPENAI = ProviderFormat.OpenAi

    /** Every provider, with One Inbox AI first when this build knows its server. */
    internal fun presets(oneInboxAiUrl: String): List<ProviderPreset> =
        if (oneInboxAiUrl.isBlank()) KEYED else {
            listOf(ProviderPreset(ONE_INBOX_ID, "One Inbox AI", OPENAI, oneInboxAiUrl, "default")) + KEYED
        }

    /** A provider whose URL and model the owner can't change (the server picks the model). */
    fun isManaged(id: String): Boolean = id == ONE_INBOX_ID

    private val KEYED: List<ProviderPreset> = listOf(
        ProviderPreset(DEFAULT_ID, "Claude", ProviderFormat.Anthropic, "https://api.anthropic.com", "claude-opus-5-5"),
        ProviderPreset("openai", "ChatGPT (OpenAI)", OPENAI, "https://api.openai.com/v1", "gpt-6-luna"),
        ProviderPreset("deepseek", "DeepSeek", OPENAI, "https://api.deepseek.com", "deepseek-v4-flash"),
        ProviderPreset("qwen", "Qwen (Alibaba)", OPENAI, "https://dashscope-intl.aliyuncs.com/compatible-mode/v1", "qwen-plus"),
        ProviderPreset("gemini", "Gemini", OPENAI, "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-flash-latest"),
        ProviderPreset("moonshot", "Kimi (Moonshot)", OPENAI, "https://api.moonshot.ai/v1", "kimi-k3"),
        ProviderPreset("xai", "Grok (xAI)", OPENAI, "https://api.x.ai/v1", "grok-4-1-fast"),
        ProviderPreset("mistral", "Mistral", OPENAI, "https://api.mistral.ai/v1", "mistral-small-latest"),
        ProviderPreset("openrouter", "OpenRouter", OPENAI, "https://openrouter.ai/api/v1", "openrouter/auto"),
        ProviderPreset(CUSTOM_ID, "Custom", null, "", ""),
    )

    // After KEYED: object properties initialize in order.
    val ALL: List<ProviderPreset> = presets(BuildConfig.ONE_INBOX_AI_URL)

    private val byId = ALL.associateBy { it.id }

    /** The preset with [id], or Claude's for an id this version doesn't know. */
    fun preset(id: String): ProviderPreset = byId[id] ?: byId.getValue(DEFAULT_ID)
}

/**
 * Trims whitespace and trailing slashes. Anthropic-format URLs also drop a trailing `/v1`:
 * anthropic-java appends `/v1/...` itself.
 */
fun normalizeBaseUrl(raw: String, format: ProviderFormat): String {
    var url = raw.trim().trimEnd('/')
    if (format == ProviderFormat.Anthropic && url.endsWith("/v1")) url = url.removeSuffix("/v1").trimEnd('/')
    return url
}

private fun hostOf(url: String): String? =
    runCatching { URI(url).host }.getOrNull()?.takeIf { it.isNotBlank() }

/** Only `https://` URLs with a host: keys never travel in the clear. */
fun isValidBaseUrl(url: String): Boolean = url.startsWith("https://") && hostOf(url) != null

/** How a custom endpoint is named in messages: its host, or "Custom endpoint" until it has one. */
fun customDisplayName(baseUrl: String): String = hostOf(baseUrl) ?: "Custom endpoint"

/** Anthropic's own API, where schema output and the server-side fallback beta are available. */
fun isOfficialAnthropic(baseUrl: String): Boolean = hostOf(baseUrl) == "api.anthropic.com"
