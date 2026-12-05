# Providers, Quiet UI and App Icon Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Catch-up works with Claude, OpenAI-compatible presets and a custom endpoint. Every screen is restyled to "Quiet utility". The app gets a launcher icon.

**Architecture:** A provider layer (`summary/provider`) defines presets and configs, which `ProviderSettings` persists per provider id in DataStore. `ApiKeyStore` becomes keyed by provider id. Two summarizers (Anthropic via anthropic-java, OpenAI-compatible via a tiny `HttpTransport`) sit behind a dispatcher that `CatchUpRepository` calls. The UI work is a token swap (new scheme with neutral `primary`, plus an `accent` extension) followed by per-screen restyles verified with Roborazzi.

**Tech Stack:** Kotlin, Jetpack Compose (material3 1.4.0), Hilt, DataStore, Room, kotlinx.serialization, anthropic-java, Robolectric + Roborazzi.

**Spec:** `docs/superpowers/specs/2026-12-06-providers-and-quiet-ui-design.md`

## Global Constraints

- minSdk 30; no new Gradle dependencies (HTTP via `HttpURLConnection`).
- Test command: `./gradlew :app:testDebugUnitTest`. Never push to `main` (a push publishes a release).
- No keys in code, tests or CI. Keys never appear in logs or error messages.
- Base URLs must be `https://`; trailing `/` trimmed; Anthropic-format URLs lose a trailing `/v1`.
- `anthropic` keys stay in the DataStore entry `api_key_enc`; other ids use `api_key_enc_<id>`.
- Claude on host `api.anthropic.com` keeps today's request: model default `claude-opus-5-5`, schema output, effort LOW, `anthropic-beta: server-side-fallback-2026-07-01`, `fallbacks: "default"`.
- No emoji in UI chrome (message content keeps its emoji). Screen titles are `titleLarge`; no 32sp hero.
- Shapes: small 4dp, medium 8dp, large 12dp; buttons and chips 8dp; pills only for count badges.
- Keep every existing semantics block (headings, custom actions, roles, content descriptions); touch targets ≥48dp; text contrast ≥4.5:1.
- Commits use the repo-local noreply email that is already configured.

## Review Focus

1. **Upgrading install**: a Claude key in `api_key_enc` and no provider settings → Catch-up still runs on Claude with that key (tests in Tasks 2 and 6).
2. **Fenced or chatty JSON** from non-Claude models (```` ```json ```` fences, prose before or after) → still parsed (Task 3).
3. **Endpoint rejects `response_format`** with a 400 → one retry without it (Task 4).
4. **Switching to a provider with no key** → "Add an API key in Settings", and no request carrying another provider's key (Task 6).
5. **A summary saved before this update** (JSON without `providerName`) → it still loads and shows "Claude" (Task 6).

---

### Task 1: Provider presets and configs

**Files:**
- Create: `app/src/main/java/one/inbox/summary/provider/Providers.kt`
- Test: `app/src/test/java/one/inbox/summary/provider/ProvidersTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  enum class ProviderFormat { Anthropic, OpenAi }
  data class ProviderPreset(val id: String, val name: String, val format: ProviderFormat?, val baseUrl: String, val model: String) // format null = custom
  data class ProviderConfig(val id: String, val displayName: String, val format: ProviderFormat, val baseUrl: String, val model: String)
  object Providers {
      const val DEFAULT_ID = "anthropic"; const val CUSTOM_ID = "custom"
      val ALL: List<ProviderPreset>          // spec table order, custom last
      fun preset(id: String): ProviderPreset  // unknown id -> anthropic preset
  }
  fun normalizeBaseUrl(raw: String, format: ProviderFormat): String
  fun isValidBaseUrl(url: String): Boolean           // "https://" + non-blank host
  fun customDisplayName(baseUrl: String): String     // host, or "Custom endpoint" when blank/invalid
  fun isOfficialAnthropic(baseUrl: String): Boolean  // host == "api.anthropic.com"
  ```

- [ ] **Step 1: Write the failing tests** in `ProvidersTest`:
  - `presetsMatchSpecTable`: ids in order `anthropic, openai, deepseek, qwen, gemini, moonshot, xai, mistral, openrouter, custom`. The base URLs are exactly the spec's. `anthropic` has model `claude-opus-5-5` and format Anthropic; `custom` has format null and blank URL/model. Every non-custom preset has a non-blank model.
  - `unknownIdFallsBackToClaude`: `Providers.preset("nope").id == "anthropic"`.
  - `normalizeTrimsSlashAndAnthropicV1`: `normalizeBaseUrl(" https://x.ai/v1/ ", OpenAi) == "https://x.ai/v1"`; `normalizeBaseUrl("https://gw.example.com/v1/", Anthropic) == "https://gw.example.com"`.
  - `onlyHttpsIsValid`: `https://a.b` true; `http://a.b`, `""`, `"https://"`, `"ftp://a"` false.
  - `customNameIsHost`: `customDisplayName("https://llm.example.com/v1") == "llm.example.com"`; `customDisplayName("") == "Custom endpoint"`.
  - `officialAnthropicByHost`: `https://api.anthropic.com` true; `https://api.moonshot.ai/anthropic` false.
- [ ] **Step 2: Run** `./gradlew :app:testDebugUnitTest --tests "one.inbox.summary.provider.ProvidersTest"`. Expected: FAIL (unresolved references).
- [ ] **Step 3: Implement `Providers.kt`.** Default models for non-Claude presets: check each provider's docs at build time and pick a cheap, fast current id. Parse hosts with `java.net.URI`.
- [ ] **Step 4: Run** the same command. Expected: PASS.
- [ ] **Step 5: Commit** `feat: provider presets and config types`.

### Task 2: Provider settings and per-provider keys

**Files:**
- Create: `app/src/main/java/one/inbox/data/settings/ProviderSettings.kt`
- Modify: `app/src/main/java/one/inbox/data/settings/ApiKeyStore.kt`
- Modify: fakes in `app/src/test/java/one/inbox/summary/CatchUpRepositoryTest.kt`, `feature/catchup/CatchUpViewModelTest.kt`, `feature/settings/SettingsViewModelTest.kt`
- Test: `app/src/test/java/one/inbox/data/settings/ProviderSettingsTest.kt`, `.../ApiKeyStorePrefNameTest.kt`

**Interfaces:**
- Consumes: Task 1 types.
- Produces:
  ```kotlin
  class ProviderSettings @Inject constructor(dataStore: DataStore<Preferences>) {
      val activeId: Flow<String>                 // default "anthropic"; unknown stored id -> "anthropic"
      suspend fun setActive(id: String)
      fun config(id: String): Flow<ProviderConfig>
      val activeConfig: Flow<ProviderConfig>
      suspend fun setBaseUrl(id: String, raw: String)   // stores normalizeBaseUrl(...); blank -> remove override
      suspend fun setModel(id: String, raw: String)     // trimmed; blank -> remove override
      suspend fun setCustomFormat(format: ProviderFormat)
  }
  interface ApiKeyStore { suspend fun get(providerId: String): String?; suspend fun set(providerId: String, key: String); suspend fun clear(providerId: String) }
  internal fun apiKeyPrefName(providerId: String): String // "api_key_enc" for anthropic, else "api_key_enc_<id>"
  ```
  DataStore keys: `active_provider`, `provider_<id>_base_url`, `provider_<id>_model`, `provider_custom_format` (enum name; default OpenAi). `config(id)` resolves the stored overrides over the preset defaults. Its `displayName` is the preset name, or `customDisplayName(baseUrl)` for custom.

- [ ] **Step 1: Write failing tests.** Use DataStore in a `TemporaryFolder`, as `CatchUpRepositoryTest` does.
  - `freshInstallIsClaude`: `activeConfig.first()` equals `ProviderConfig("anthropic","Claude",Anthropic,"https://api.anthropic.com","claude-opus-5-5")`.
  - `overridesArePerProvider`: `setModel("openai","m1")` leaves `config("deepseek")` at its preset model; a blank model resets openai to its preset model.
  - `baseUrlIsNormalized`: `setBaseUrl("custom","https://gw.example.com/v1/")` with custom format Anthropic gives `https://gw.example.com`.
  - `customUsesHostNameAndChosenFormat`.
  - `apiKeyPrefNames`: `apiKeyPrefName("anthropic") == "api_key_enc"`, `apiKeyPrefName("qwen") == "api_key_enc_qwen"`.
- [ ] **Step 2: Run** `--tests "one.inbox.data.settings.*"`. Expected: FAIL.
- [ ] **Step 3: Implement** `ProviderSettings`. Change `KeystoreApiKeyStore` to use `stringPreferencesKey(apiKeyPrefName(id))`, keeping the single Keystore AES alias. Update the three test fakes to the keyed interface (a `MutableMap<String,String>`).
- [ ] **Step 4: Run** `./gradlew :app:testDebugUnitTest`. Expected: data/settings tests PASS. Callers of `ApiKeyStore` (SettingsViewModel, CatchUpRepository) are passed `Providers.DEFAULT_ID` temporarily, so everything compiles and passes.
- [ ] **Step 5: Commit** `feat: per-provider settings and API keys (Claude key keeps its entry)`.

### Task 3: Prompt and tolerant JSON

**Files:**
- Create: `app/src/main/java/one/inbox/summary/SummaryPrompt.kt` (move `SYSTEM_PROMPT` here from `ClaudeSummarizer.kt`)
- Create: `app/src/main/java/one/inbox/summary/JsonText.kt`
- Test: `app/src/test/java/one/inbox/summary/JsonTextTest.kt`

**Interfaces:**
- Produces: `internal const val SYSTEM_PROMPT` (unchanged text); `internal const val JSON_SHAPE_INSTRUCTIONS`, appended to the system prompt for every call that has no schema output; `fun extractJsonObject(text: String): String`.
- `JSON_SHAPE_INSTRUCTIONS` copy: `Reply with only a JSON object, no prose and no code fences, shaped exactly like {"needs_reply":[{"conversation_id":"c1","summary":"..."}],"worth_knowing":[],"low_priority":[]}. Include all three keys, using empty arrays when a bucket is empty.`

- [ ] **Step 1: Write failing tests**:
  - `plainJsonUnchanged`.
  - `stripsJsonFence`: input wrapped in ```` ```json\n…\n``` ```` gives the inner object.
  - `takesOutermostObjectFromProse`: `"Here you go:\n{\"a\":{\"b\":1}}\nThanks"` gives `{"a":{"b":1}}`.
  - `noBraceReturnsInputTrimmed`, so `parseCatchUp` raises its usual SerializationException.
- [ ] **Step 2: Run** `--tests "one.inbox.summary.JsonTextTest"`. Expected: FAIL.
- [ ] **Step 3: Implement**: substring from the first `{` to the last `}`, else the trimmed input.
- [ ] **Step 4: Run.** Expected: PASS.
- [ ] **Step 5: Commit** `feat: JSON shape instructions and tolerant JSON extraction`.

### Task 4: HTTP transport and OpenAI-compatible summarizer

**Files:**
- Create: `app/src/main/java/one/inbox/summary/http/HttpTransport.kt`
- Create: `app/src/main/java/one/inbox/summary/ProviderErrors.kt`
- Create: `app/src/main/java/one/inbox/summary/OpenAiSummarizer.kt`
- Modify: `app/src/main/java/one/inbox/summary/Summarizer.kt`
- Test: `app/src/test/java/one/inbox/summary/OpenAiSummarizerTest.kt`, `ProviderErrorsTest.kt`

**Interfaces:**
- Consumes: Tasks 1 and 3.
- Produces:
  ```kotlin
  data class HttpResponse(val code: Int, val body: String)
  interface HttpTransport { suspend fun execute(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse } // IOException on network failure
  class UrlConnectionTransport @Inject constructor() : HttpTransport  // Dispatchers.IO, connect 20s, read 120s, reads errorStream for >=400
  interface Summarizer { suspend fun summarize(prompt: String, config: ProviderConfig, apiKey: String): SummarizeResult }
  sealed interface ModelListResult { data class Ok(val ids: List<String>) : ModelListResult; data class Failed(val message: String) : ModelListResult }
  interface ModelLister { suspend fun listModels(config: ProviderConfig, apiKey: String): ModelListResult }
  fun httpErrorMessage(code: Int, body: String, providerName: String): String
  class OpenAiSummarizer @Inject constructor(transport: HttpTransport) : Summarizer, ModelLister
  ```
- `httpErrorMessage`: 401/403 → `Invalid API key`; 404 → `Model or URL not found`; 429 → `$providerName is busy, try again shortly`. Anything else → `error.message` from a JSON body (OpenAI and Anthropic shapes), trimmed to 200 chars, else `$providerName request failed (HTTP $code)`.
- Request: `POST {baseUrl}/chat/completions`, headers `Authorization: Bearer <key>` and `Content-Type: application/json`, body `{"model":…,"messages":[{"role":"system","content":SYSTEM_PROMPT+"\n\n"+JSON_SHAPE_INSTRUCTIONS},{"role":"user","content":prompt}],"response_format":{"type":"json_object"}}`, built with kotlinx `buildJsonObject`.
- Response: `choices[0].message.content` → `SummarizeResult.Json(extractJsonObject(content))`. `finish_reason == "content_filter"` → `Refused`. A 400 whose body mentions `response_format` → resend once without that field. IOException → `Failed("No connection")`.
- Models: `GET {baseUrl}/models` with Bearer → `data[].id`, sorted.

- [ ] **Step 1: Write failing tests** against a `FakeTransport` that records requests and replays queued responses:
  - `sendsChatCompletionWithBearerAndJsonMode`: asserts the URL, auth header, `model` and `response_format.type == "json_object"`, and that the system content ends with `JSON_SHAPE_INSTRUCTIONS`.
  - `returnsExtractedContent`: content wrapped in fences gives `Json` with the bare object.
  - `contentFilterIsRefused`.
  - `retriesOnceWithoutResponseFormat`: first a 400 with body `{"error":{"message":"response_format is not supported"}}`, then a 200; two requests, and the second has no `response_format`.
  - `statusErrorsMapToMessages`: a 401 gives `Failed("Invalid API key")`; a 429 with provider "DeepSeek" gives `Failed("DeepSeek is busy, try again shortly")`.
  - `ioExceptionIsNoConnection`.
  - `listsModelIdsSorted`: `{"data":[{"id":"b"},{"id":"a"}]}` gives `Ok(["a","b"])`.
  - `ProviderErrorsTest`: the 404 text, the JSON message extraction, the HTTP-code fallback, and the 200-char cap.
- [ ] **Step 2: Run** `--tests "one.inbox.summary.OpenAiSummarizerTest" --tests "one.inbox.summary.ProviderErrorsTest"`. Expected: FAIL.
- [ ] **Step 3: Implement** the transport, the errors and the summarizer. Change `Summarizer.summarize` to the new signature. `ClaudeSummarizer` and the test fakes adapt in Tasks 5 and 6, so keep `CatchUpRepository` compiling by passing `Providers.preset(DEFAULT_ID)`'s config for now.
- [ ] **Step 4: Run** `./gradlew :app:testDebugUnitTest`. Expected: PASS.
- [ ] **Step 5: Commit** `feat: OpenAI-compatible summarizer over a small HTTP transport`.

### Task 5: Anthropic summarizer and the format dispatcher

**Files:**
- Rename/modify: `summary/ClaudeSummarizer.kt` → `summary/AnthropicSummarizer.kt`
- Create: `app/src/main/java/one/inbox/summary/ProviderSummarizer.kt`
- Modify: `app/src/main/java/one/inbox/core/di/AppModule.kt` (bind `Summarizer` and `ModelLister` to `ProviderSummarizer`, and `HttpTransport` to `UrlConnectionTransport`)
- Test: `app/src/test/java/one/inbox/summary/AnthropicSummarizerTest.kt`, `ProviderSummarizerTest.kt`

**Interfaces:**
- Consumes: Tasks 1, 3 and 4.
- Produces:
  ```kotlin
  class AnthropicSummarizer @Inject constructor(transport: HttpTransport) : Summarizer, ModelLister
  internal fun anthropicParams(prompt: String, config: ProviderConfig): MessageCreateParams
  class ProviderSummarizer @Inject constructor(anthropic: AnthropicSummarizer, openAi: OpenAiSummarizer) : Summarizer, ModelLister // dispatch on config.format
  ```
- `anthropicParams`: model = `config.model`. If `isOfficialAnthropic(config.baseUrl)`, the params match today's exactly (see Global Constraints). Otherwise: system = `SYSTEM_PROMPT + "\n\n" + JSON_SHAPE_INSTRUCTIONS`, `maxTokens(16000)`, no outputConfig, no beta header, no `fallbacks`. The client is built with `.baseUrl(config.baseUrl)`, and its text output goes through `extractJsonObject`. Error messages use `config.displayName` (429 → `"$name is busy, try again shortly"`).
- Models: `GET {baseUrl}/v1/models` with `x-api-key` and `anthropic-version: 2023-06-01` → `data[].id`.

- [ ] **Step 1: Write failing tests**:
  - `officialParamsKeepSchemaEffortAndFallbacks`: `anthropicParams(p, claudeConfig)` has an output-config format and the `anthropic-beta` header.
  - `compatibleParamsArePlain`: with base URL `https://api.moonshot.ai/anthropic`, there is no output config, no beta header, and the system text ends with `JSON_SHAPE_INSTRUCTIONS`.
  - `modelFromConfig`.
  - `listsAnthropicModelsAtV1`: the FakeTransport sees `https://api.anthropic.com/v1/models` and the `x-api-key` header.
  - `ProviderSummarizerTest`: OpenAi format reaches the OpenAI fake and Anthropic format reaches the Anthropic fake. Use small fakes for the two summarizers by making the dispatcher take `Summarizer`/`ModelLister` pairs, via an internal constructor.
- [ ] **Step 2: Run** `--tests "one.inbox.summary.*Summarizer*"`. Expected: FAIL.
- [ ] **Step 3: Implement.** Read the SDK's `MessageCreateParams` accessors (`outputConfig()`, `_additionalHeaders()`) to write the assertions.
- [ ] **Step 4: Run** `./gradlew :app:testDebugUnitTest`. Expected: PASS.
- [ ] **Step 5: Commit** `feat: Anthropic summarizer for Claude and compatible gateways, format dispatcher`.

### Task 6: Catch-up uses the active provider

**Files:**
- Modify: `summary/CatchUpRepository.kt`, `feature/catchup/CatchUpViewModel.kt`, `feature/catchup/CatchUpContent.kt` (copy constants only)
- Test: `summary/CatchUpRepositoryTest.kt`, `feature/catchup/CatchUpViewModelTest.kt`, `feature/catchup/CatchUpLabelsTest.kt`

**Interfaces:**
- Consumes: `ProviderSettings.activeConfig`, keyed `ApiKeyStore`, `Summarizer`.
- Produces:
  - `StoredCatchUp.providerName: String = "Claude"` (last field, with a default).
  - `CatchUpOutcome.Refused` becomes `data class Refused(val providerName: String)`.
  - `CatchUpRepository(inbox, settings, providers: ProviderSettings, apiKeyStore, summarizer, scope)`.
  - Copy: `MSG_NO_UNREAD = "Nothing unread"`, `MSG_NO_API_KEY = "Add an API key in Settings"`, `fun refusedMessage(providerName: String) = "$providerName declined to summarize this batch."`. `messageKind` treats any text ending `" declined to summarize this batch."` as Refused. `catchUpSubtitle` appends `" · ${latest.providerName}"`. `introBody(providerName)` replaces `INTRO_BODY`: `"$providerName reads your unread chats and sorts them into Needs your reply, Worth knowing and Low priority. Nothing is sent until you tap Summarize."`. `lowPriorityTitle` is removed; Task 11 owns section labels.
  - `CatchUpUiState.providerName: String` (the active provider, for the intro text).

- [ ] **Step 1: Update and add tests:**
  - Repository `usesActiveProviderAndItsKey`: set active `deepseek` with key `k-ds` stored under `deepseek` and `k-claude` under `anthropic`. The fake summarizer gets the config id `deepseek` and key `k-ds`; the stored summary has `providerName == "DeepSeek"`.
  - `switchingToProviderWithoutKeyIsNoApiKey`: active `openai` with only an anthropic key gives `NoApiKey`, and the summarizer is never called.
  - `upgradeKeepsClaude`: no provider settings and key under `anthropic` → a call with `anthropic` config.
  - `oldStoredSummaryDecodesAsClaude`: write `last_catch_up_json` without `providerName` and assert that `latest.first()!!.providerName == "Claude"`.
  - Labels: the subtitle expectation becomes `"62 unread · 6 apps · 5 min ago · Claude"`; `messageKinds` uses `refusedMessage("Qwen (Alibaba)")`.
- [ ] **Step 2: Run** `--tests "one.inbox.summary.*" --tests "one.inbox.feature.catchup.*"`. Expected: FAIL.
- [ ] **Step 3: Implement.** The repository reads `providers.activeConfig.first()`, then `apiKeyStore.get(config.id)`; it runs `extractJsonObject` before `parseCatchUp`. The ViewModel injects `ProviderSettings` for `providerName`.
- [ ] **Step 4: Run** `./gradlew :app:testDebugUnitTest`. Expected: PASS. Screenshot tests that use the changed text constants are updated in Task 11.
- [ ] **Step 5: Commit** `feat: catch-up summarizes with the active provider and remembers who wrote it`.

### Task 7: Settings ViewModel for providers

**Files:**
- Modify: `feature/settings/SettingsViewModel.kt`
- Test: `feature/settings/SettingsViewModelTest.kt`

**Interfaces:**
- Consumes: `ProviderSettings`, keyed `ApiKeyStore`, `ModelLister`.
- Produces: new `SettingsUiState` fields with defaults: `providers: List<ProviderPreset> = Providers.ALL`, `provider: ProviderConfig = <claude config>`, `models: List<String> = emptyList()`, `modelsLoading: Boolean = false`, `modelsMessage: String? = null`, `urlError: String? = null`. `hasKey` now means the active provider's key. New actions:
  `selectProvider(id: String)`, `saveModel(raw: String)`, `saveBaseUrl(raw: String)`, `setCustomFormat(format: ProviderFormat)`, `loadModels()`. `saveKey` and `clearKey` act on the active id.
- Copy: `URL_ERROR = "Use an https:// URL"`; `modelsMessage` on failure is the lister's message; on an empty list it is `"No models returned"`; with no key it is `MSG_NO_API_KEY`.

- [ ] **Step 1: Write failing tests:**
  - `selectingProviderShowsItsOwnKeyState`: an anthropic key exists and openai has none, so selecting openai gives `hasKey == false`, and selecting anthropic again gives true.
  - `saveKeyStoresUnderActiveProvider`.
  - `invalidUrlIsRejectedAndNotSaved`: `saveBaseUrl("http://x")` sets `urlError == "Use an https:// URL"`, and `provider.baseUrl` is unchanged.
  - `loadModelsFillsList`: the fake lister returns `Ok(["a","b"])`, giving `models == ["a","b"]` and `modelsLoading == false`.
  - `loadModelsWithoutKey` gives `modelsMessage == MSG_NO_API_KEY`, and the lister is not called.
  - `switchingProviderClearsModelList`.
- [ ] **Step 2: Run** `--tests "one.inbox.feature.settings.SettingsViewModelTest"`. Expected: FAIL.
- [ ] **Step 3: Implement.** Re-read `hasKey` whenever the active id changes (`flatMapLatest` on `activeId`). `combine` takes at most 5 flows, so group the provider flows into one intermediate data class.
- [ ] **Step 4: Run** `./gradlew :app:testDebugUnitTest`. Expected: PASS.
- [ ] **Step 5: Commit** `feat: settings view model picks provider, model, URL and lists models`.

### Task 8: Quiet tokens and shared components

**Files:**
- Modify: `ui/theme/Color.kt` (replace `VioletNightDark`/`VioletNightLight` with `QuietDark`/`QuietLight`), `ui/theme/Theme.kt`, `ui/components/CountPill.kt`, `ui/components/Avatar.kt`, `ui/components/AppTile.kt`, `ui/components/SectionCard.kt`, `ui/components/OneInboxTonalButton.kt`
- Create: `ui/components/SectionLabel.kt`
- Test: `ui/DesignSystemTest.kt`, `screenshots/ComponentsScreenshotTest.kt`

**Interfaces:**
- Produces:
  - `QuietDark` / `QuietLight: ColorScheme`, holding the spec's hex values. `primary` dark `#E6E6E6` / onPrimary `#121314`; light `#17181A` / `#FFFFFF`. `outlineVariant` is the hairline color.
  - `val ColorScheme.accent: Color` (dark `#7AA7FF`, light `#1F5FD1`) and `val ColorScheme.onAccent: Color`.
  - `doneGreen` is kept and muted (≥4.5:1 on `surfaceContainerHigh`).
  - `AvatarPairs` is replaced by a neutral avatar (`surfaceContainerHighest` / `onSurfaceVariant`). `SenderColors` keeps 6 muted hues per scheme via `senderColor(i)`, all ≥4.5:1 on the incoming-bubble color.
  - Shapes 4/8/12/12dp. The typography `headlineLarge` override is removed; titles use `titleLarge` with Medium weight.
  - `CountPill(count, modifier, emphasized: Boolean = true)`: accent/onAccent when emphasized, neutral `surfaceContainerHighest`/`onSurfaceVariant` otherwise.
  - `SectionLabel(text: String, modifier: Modifier = Modifier, trailing: String? = null)`: `labelMedium`, uppercase, letterSpacing 0.8sp, `onSurfaceVariant`, with a heading semantics.
  - `AppTile`: 8dp-relative corner; selected = an accent bar plus a `surfaceContainerHigh` backdrop (no outline ring); its rail badge uses `CountPill(emphasized = false)`.
  - `OneInboxTonalButton` → `OneInboxOutlinedButton` (8dp, `outlineVariant` border, onSurface text). Filled `Button` takes the 8dp shape from the theme.
  - `SectionCard` is deleted once no screen uses it (Tasks 11 and 13 remove the uses). Keep it until then.
- [ ] **Step 1: Rewrite `DesignSystemTest`**: assert the token hexes (background, surface, containerHigh/Highest, onSurface, onSurfaceVariant, outlineVariant, primary, accent) for both schemes. Assert contrast ≥4.5:1 for accent on surface, onSurfaceVariant on surface, doneGreen on containerHigh, and each `senderColor(i)` on the incoming bubble color. Keep the motion, initials and index tests, dropping avatar-pair ones.
- [ ] **Step 2: Run** `--tests "one.inbox.ui.DesignSystemTest"`. Expected: FAIL.
- [ ] **Step 3: Implement** the tokens and components.
- [ ] **Step 4: Run** `./gradlew :app:testDebugUnitTest`, then open `app/build/outputs/roborazzi/components_gallery.png`. Expected: tests PASS, and the gallery shows neutral avatars, an accent count pill, and a flat selected tile with a bar.
- [ ] **Step 5: Commit** `feat(ui): quiet tokens, neutral avatars, accent only for unread`.

### Task 9: Inbox, empty state, health strip

**Files:**
- Modify: `feature/inbox/InboxContent.kt`, `feature/inbox/EmptyInbox.kt`, `feature/inbox/HealthBanner.kt`, `feature/inbox/AppRail.kt`
- Test: `feature/inbox/InboxLabelsTest.kt`, `screenshots/InboxScreenshotTest.kt`

**Interfaces:**
- Produces: `inboxCountLabel(totalUnread: Int): String`, giving `"7 unread"` or `""` at 0 (it replaces `inboxSubtitle`); `catchUpLabel` stays `"Catch up · 7"` / `"Catch up"`.
- Layout per spec: one top-bar row (rail toggle, "Inbox" `titleLarge`, count text in `onSurfaceVariant`, settings). The rounded sheet goes: the list sits on `surface` with a 1dp `outlineVariant` divider between the rail and the list. Rows get inset hairline dividers (starting after the avatar). An unread row has a bold title, accent time and `CountPill`. The FAB is `ExtendedFloatingActionButton` with an 8dp shape and `primary`/`onPrimary` colors, and an `Icons.Rounded.Summarize` icon instead of the ✨ text; its collapse logic is unchanged. EmptyInbox is a single 40dp outline icon (`Icons.Outlined.Forum`) plus the existing two texts. HealthBanner is a flat row with a bottom hairline: an `error`-tinted icon, the text in `onSurface`, and a TextButton action.
- [ ] **Step 1: Update tests**: `InboxLabelsTest` for `inboxCountLabel`. The screenshot tests no longer look for the ✨ node or the subtitle text; keep the semantics assertions (FAB description, delete custom action, heading).
- [ ] **Step 2: Run** `--tests "one.inbox.feature.inbox.*" --tests "one.inbox.screenshots.InboxScreenshotTest"`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the same command and open every `inbox_*.png`. Expected: PASS. No lavender, no ✨, no rounded sheet; the 130% font-scale shot doesn't clip.
- [ ] **Step 5: Commit** `feat(ui): quiet inbox`.

### Task 10: Conversation

**Files:**
- Modify: `feature/conversation/ConversationContent.kt`
- Test: `screenshots/ConversationScreenshotTest.kt`

- Bubbles: 12dp corners, keeping the tail corners. Incoming bubbles use `surfaceContainerHigh`. Outgoing bubbles use a new `ColorScheme.ownBubble` token in `Color.kt` (dark `#26344A`, light `#DCE6F7`, text `onSurface`). The date separator is centered `labelMedium` text in `onSurfaceVariant` with no background. "Open <App> ↗" is an `OneInboxOutlinedButton`.
- [ ] **Step 1: Add** `ownBubble` to the DesignSystemTest contrast check (onSurface on ownBubble ≥4.5:1, both schemes).
- [ ] **Step 2: Run** the test. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `--tests "one.inbox.ui.*" --tests "one.inbox.screenshots.ConversationScreenshotTest"`, then open the `conversation_*.png` files. Expected: PASS, with no violet.
- [ ] **Step 5: Commit** `feat(ui): quiet conversation`.

### Task 11: Catch-up screen

**Files:**
- Modify: `feature/catchup/CatchUpContent.kt`, `feature/catchup/CatchUpScreen.kt`
- Test: `screenshots/CatchUpScreenshotTest.kt`, `feature/catchup/CatchUpLabelsTest.kt`

- A top bar with back and "Catch-up" (`titleLarge`, heading). Below it the meta line `catchUpSubtitle`, then "Oldest N messages left out". "N new since" is one `labelLarge` line in accent.
- Sections use `SectionLabel("Needs reply", trailing = "2")`, `SectionLabel("Worth knowing", …)` and `SectionLabel("Low priority", …)`. The last is the toggle row (clickable, `stateDescription`, chevron rotation unchanged). Rows are flat with inset hairlines. Needs-reply rows draw a 2dp accent rule at the start.
- The intro and message states are inline rows: a 20dp icon and text. Errors use the `error` color for the icon and text, never `errorContainer`. The intro uses `introBody(state.providerName)` and swaps `AutoAwesome` for `Icons.Outlined.Info`. NoKey keeps its "Open Settings" TextButton.
- Actions: "Mark all read" is `OneInboxOutlinedButton`; "Summarize" is a filled `Button` (primary, i.e. inverse). Both are 8dp with the same stacking logic.
- [ ] **Step 1: Update tests**: drop `lowPriorityTitle`. Screenshot tests look for the new labels ("NEEDS REPLY", case per what `SectionLabel` renders) and keep the expand/collapse state assertions.
- [ ] **Step 2: Run** `--tests "one.inbox.feature.catchup.*" --tests "one.inbox.screenshots.CatchUpScreenshotTest"`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the same command and open every `catchup_*.png`. Expected: PASS, with no tinted blocks and no emoji.
- [ ] **Step 5: Commit** `feat(ui): quiet catch-up`.

### Task 12: Settings screen with Summaries section

**Files:**
- Modify: `feature/settings/SettingsContent.kt`, `feature/settings/SettingsScreen.kt`
- Test: `screenshots/SetupScreensScreenshotTest.kt`

- A grouped list on `background`. `SectionLabel`s: Summaries, Apps, Cleanup, Setup, with hairlines between rows and no cards.
- SUMMARIES contains, in order:
  1. A provider row: label "Provider" and the current `provider.displayName`. Tapping it opens an `AlertDialog` with radio rows for `providers`.
  2. Custom only: a Format `SingleChoiceSegmentedButtonRow` (Anthropic / OpenAI-compatible).
  3. An API key field, masked, with Save/Clear (behavior unchanged).
  4. A Model `OutlinedTextField` with a trailing "Load models" TextButton (a spinner while loading). An `ExposedDropdownMenu` lists `models`, and picking one calls `onSaveModel`. The field saves on IME Done or when focus is lost.
  5. A Base URL `OutlinedTextField` showing `urlError` as supportingText, saved the same way.
  6. The note "Only sent to ${provider.displayName} when you tap Summarize".
- The fields are 8dp-shaped. The draft key is still never saved in a saveable.
- New `SettingsContent` params (all with `{}` defaults): `onSelectProvider: (String) -> Unit`, `onSaveModel: (String) -> Unit`, `onSaveBaseUrl: (String) -> Unit`, `onSetCustomFormat: (ProviderFormat) -> Unit`, `onLoadModels: () -> Unit`.
- [ ] **Step 1: Add screenshot/semantics tests**:
  - `settings_custom` (custom selected, URL error shown).
  - `providerDialogListsAllPresets`: tapping the row shows 10 options.
  - `formatShownOnlyForCustom`.
  - `noteNamesProvider`: with DeepSeek, the text "Only sent to DeepSeek when you tap Summarize" exists.
  - `loadModelsCallsBack`.
  - Keep the existing key tests.
- [ ] **Step 2: Run** `--tests "one.inbox.screenshots.SetupScreensScreenshotTest"`. Expected: FAIL.
- [ ] **Step 3: Implement.** Wire the ViewModel actions in `SettingsScreen.kt`.
- [ ] **Step 4: Run** the same command and open the `settings_*.png` files. Expected: PASS.
- [ ] **Step 5: Commit** `feat(ui): quiet settings with provider, model and URL`.

### Task 13: Onboarding

**Files:**
- Modify: `feature/onboarding/OnboardingContent.kt`
- Test: `screenshots/SetupScreensScreenshotTest.kt`

- The title is "Set up" (`titleLarge`, heading). The subtitle is "One Inbox needs these to read your chat notifications." Steps are rows separated by hairlines, not cards. The status is a 28dp outlined circle with the step number in `onSurfaceVariant`, or a filled `doneGreen` check once done. The done text is "Done" in doneGreen. "Open" is `OneInboxOutlinedButton`, and the Done bar is a filled `Button` (primary). Delete `SectionCard` once nothing uses it.
- [ ] **Step 1: Update** `heroCopy` to the new title and subtitle, and the status-line test to `"Done"`.
- [ ] **Step 2: Run** the onboarding tests. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** and open the `onboarding_*.png` files, dark and light. Expected: PASS.
- [ ] **Step 5: Commit** `feat(ui): quiet setup checklist`.

### Task 14: Launcher icon

**Files:**
- Create: `docs/brand/icon-source.png` (a copy of `C:\Users\wwwbi\Downloads\a06389ab-b64f-47b1-818b-09d0ed5e148e.png`)
- Create: `scripts/make_icon.py`
- Create: `app/src/main/res/drawable/ic_launcher_background.xml` (a vector with a linear gradient: `#227FC1` top, `#184B8A` middle, `#133171` bottom)
- Create: `app/src/main/res/mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher_foreground.png` (108dp canvas: 108/162/216/324/432 px)
- Create: `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml` and `ic_launcher_round.xml` (background, foreground, and monochrome if produced)
- Modify: `app/src/main/AndroidManifest.xml` (`android:icon="@mipmap/ic_launcher"`, `android:roundIcon="@mipmap/ic_launcher_round"`)

- `make_icon.py`, run with Pillow using `python -P scripts/make_icon.py docs/brand/icon-source.png app/src/main/res`:
  1. Crop the source to the box x 290–760, y 170–730, padded to a square around the mark.
  2. Apply an alpha mask: opaque inside, feathering to 0 at the edges over ~12% of the size, so the leftover tile blue fades into the gradient.
  3. Scale the mark so its bounding box fits a 66/108 safe zone, and center it on a transparent 108-unit canvas.
  4. Write each density.
  5. Monochrome: threshold the near-white and mint pixels to white-on-transparent. Write it only if the shape stays clean; check it by eye.
- [ ] **Step 1: Write and run the script**, then open `mipmap-xxxhdpi/ic_launcher_foreground.png` and a composite preview (the script also writes `build/icon-preview.png`: foreground over the gradient with a circle mask). Expected: the mark is centered, nothing is clipped by the circle, and no tile edge or checkerboard shows.
- [ ] **Step 2: Run** `./gradlew :app:assembleDebug`. Expected: BUILD SUCCESSFUL (the resources link).
- [ ] **Step 3: Commit** `feat: launcher icon from the owner's artwork`.

### Task 15: Final sweep

- [ ] **Step 1: Run** `grep -rn "✨\|🔕\|💬\|⚠\|🎉\|VioletNight\|Claude API key" app/src/main`. Expected: no hits. Claude now appears only as the preset name and in comments.
- [ ] **Step 2: Run** `./gradlew :app:testDebugUnitTest`. Expected: BUILD SUCCESSFUL, all tests pass.
- [ ] **Step 3: Open every PNG** in `app/build/outputs/roborazzi/` and check each against the spec's screen list, in dark and light.
- [ ] **Step 4: Run** `./gradlew :app:assembleDebug`. If the Poco (adb serial `bf5381fc`) is connected, install it with `adb -s bf5381fc install -r app/build/outputs/apk/debug/app-debug.apk`. Do not push to `main`.
- [ ] **Step 5: Commit** any leftovers: `chore: final sweep`.
