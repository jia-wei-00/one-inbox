# One Inbox: more AI providers, and a quieter UI

Date: 2026-12-06. Branch: `feature/providers-quiet-ui`.

## Intent

Two asks from the owner:

1. **Unslop the UI.** The app reads as AI-generated: ✨ on the Catch-up button and title, emoji
   section headers (⚠ 💬 🔕), stock Material lavender/violet everywhere, pastel rainbow avatars,
   24dp tinted "card soup" (the brown "Needs your reply" and navy "Worth knowing" blocks), a 32sp
   hero title over a summary line, and marketing copy ("4 quick steps so no message slips
   through"). The owner picked the **Quiet utility** direction: neutral greys, one accent used
   for unread, flat rows with hairline dividers, a standard top bar, small radii, no emoji in
   the chrome. Think of a well-made mail client.
2. **Not only Claude.** Catch-up should work with ChatGPT, Qwen, DeepSeek and other common
   providers, and with any custom endpoint where the owner enters URL + API key + model and
   chooses **Anthropic** or **OpenAI-compatible** format. The model must always be something the
   owner can type.

## Goals

- Every screen (Inbox, Conversation, Catch-up, Settings, Onboarding, empty and health states)
  restyled to Quiet utility, in dark and light.
- Provider presets plus one Custom slot, each with its own stored key, model and base URL.
- The existing saved Claude key keeps working after the update, with no re-entry.

## Non-goals

- No change to capture, the database, navigation or the summary buckets/logic.
- No dynamic color (both phones still look the same).
- No streaming, no multiple custom slots, no per-request provider choice.

## Anti-goals (failure even if it "works")

- It still looks like stock Material 3 with a new hue.
- Accessibility regresses: touch targets under 48dp, text contrast under 4.5:1, lost TalkBack
  labels/actions (the current code is careful here; keep every semantics block).
- The saved Claude key is lost, or any key is sent to a host other than the one it was saved for.

## Constraints

- Kotlin + Compose, material3 1.4.0, minSdk 30. Unit tests: `./gradlew :app:testDebugUnitTest`.
  Roborazzi screenshot tests exist for every screen and must be re-recorded and looked at.
- Pushing to `main` publishes a release. Work stays on the branch until the owner says ship.
- The repo is public: no keys in code, tests or CI.

## Approaches considered

**Visual direction** (owner chose A):
- A. Quiet utility: neutral, one accent, flat rows. *Chosen.*
- B. Messenger-native: horizontal app tabs instead of the rail. Rejected: drops the rail.
- C. Editorial/paper: serif, warm paper. Rejected: too opinionated, far from Android.

**Talking to OpenAI-compatible APIs** (my call):
- Plain `HttpURLConnection` + kotlinx.serialization. *Chosen*: no new dependency, three calls total.
- OpenAI Java SDK. Rejected: a heavy dependency, and many "compatible" servers diverge from it anyway.
- OkHttp directly. Rejected: it is only a transitive dependency of anthropic-java today.

**Structured output** (my call): Claude on `api.anthropic.com` keeps the strict JSON-schema output
it has now. Everything else gets the JSON shape spelled out in the system prompt. OpenAI-compatible
endpoints also get `response_format: {"type":"json_object"}`; if the server rejects that with a 400,
retry once without it. Replies are parsed tolerantly: strip ``` fences and take the outermost `{…}`.

## Design: providers

### Presets

| id | Name shown | Format | Default base URL |
|----|-----------|--------|------------------|
| `anthropic` | Claude | Anthropic | `https://api.anthropic.com` |
| `openai` | ChatGPT (OpenAI) | OpenAI | `https://api.openai.com/v1` |
| `deepseek` | DeepSeek | OpenAI | `https://api.deepseek.com` |
| `qwen` | Qwen (Alibaba) | OpenAI | `https://dashscope-intl.aliyuncs.com/compatible-mode/v1` |
| `gemini` | Gemini | OpenAI | `https://generativelanguage.googleapis.com/v1beta/openai` |
| `moonshot` | Kimi (Moonshot) | OpenAI | `https://api.moonshot.ai/v1` |
| `xai` | Grok (xAI) | OpenAI | `https://api.x.ai/v1` |
| `mistral` | Mistral | OpenAI | `https://api.mistral.ai/v1` |
| `openrouter` | OpenRouter | OpenAI | `https://openrouter.ai/api/v1` |
| `custom` | Custom | owner picks | empty |

Default models: Claude `claude-opus-5-5` (unchanged). For the others, model names have churned a
lot this year (DeepSeek retired `deepseek-chat`, for example), so defaults are a best guess and
the field is always editable. The builder looks up current ids when implementing and picks a
cheap, fast one per provider. The Qwen preset defaults to the international endpoint;
mainland-China users edit the URL to `https://dashscope.aliyuncs.com/compatible-mode/v1`.

### Config and storage

- `ProviderConfig(id, name, format: Anthropic|OpenAi, baseUrl, model)`. The preset table supplies
  the defaults; the owner's edits are stored per provider id in DataStore (`provider_<id>_base_url`,
  `provider_<id>_model`, `provider_custom_format`). `active_provider` holds the selected id;
  default `anthropic`.
- Keys: `ApiKeyStore` gains a provider id: `get(id)`, `set(id, key)`, `clear(id)`. Each provider's
  key sits under its own DataStore entry, encrypted with the same Keystore AES key. **`anthropic`
  keeps the existing entry name `api_key_enc`**, so the current key carries over untouched.
- A key belongs to its provider id. Changing a preset's base URL keeps its key (the Qwen region
  case); that is the owner's explicit edit.
- Base URL must be `https://` (cleartext is blocked by Android anyway). Trailing `/` is trimmed.

### Calls

- `Summarizer.summarize(prompt, config, apiKey)`. Two implementations, chosen by `config.format`
  in `CatchUpRepository` (or a small dispatcher):
  - **Anthropic** (anthropic-java with `.baseUrl(config.baseUrl)`). When the host is
    `api.anthropic.com`, keep today's params: schema output, effort low, fallback beta header.
    For other hosts (Anthropic-compatible gateways such as Kimi, DeepSeek or MiniMax), send a
    plain messages request with the JSON instructions in the system prompt and none of the
    beta/schema extras.
  - **OpenAI-compatible**: `POST {baseUrl}/chat/completions` with `Authorization: Bearer`,
    `{model, messages:[system,user], response_format:{type:"json_object"}}`. Take
    `choices[0].message.content`. `finish_reason == "content_filter"` → Refused.
- Errors become the existing short messages, made provider-neutral: 401/403 "Invalid API key",
  404 "Model or URL not found", 429 "{Name} is busy, try again shortly", IO "No connection",
  other errors return the server's message, trimmed.
- **Load models**: OpenAI format `GET {baseUrl}/models` with Bearer; Anthropic format
  `GET {baseUrl}/v1/models` with `x-api-key` + `anthropic-version` (the Anthropic base URL has no
  `/v1`, as anthropic-java expects; a custom Anthropic URL ending in `/v1` has it stripped on save). Show the returned ids in a dropdown under the model field; picking one
  fills the field. Failure shows a one-line error. It is a helper, never required.

### Copy

**Display name** (my call): presets use their Name column. Custom shows the host of its base URL
(e.g. `llm.example.com`), or "Custom endpoint" while the URL is empty. No separate name field.

Every "Claude" in the UI becomes the active provider's name: the Settings note "Only sent to
{Name} when you tap Summarize", the Catch-up intro, MSG_NO_API_KEY "Add an API key in Settings",
and MSG_REFUSED "{Name} declined to summarize this batch." The Catch-up meta line ends with
"· {Name}" so it's clear who wrote the summary. That is the provider that **wrote** it (my call):
`StoredCatchUp` gains `providerName: String = "Claude"`, so summaries saved before this update,
which were all Claude's, decode with the right name.

## Design: Quiet utility

### Tokens (replace "Violet night")

- **Dark**: background and surface `#121314`, surfaceContainer `#1A1B1D`, containerHigh `#222326`,
  containerHighest `#2B2C30`, onSurface `#E6E6E6`, onSurfaceVariant `#9A9CA1`, outlineVariant
  (hairlines) `#2A2B2E`.
- **Light**: background and surface `#FFFFFF`, containerHigh `#F2F2F3`, containerHighest
  `#E8E8EA`, onSurface `#17181A`, onSurfaceVariant `#5E6066`, outlineVariant `#E3E3E5`.
- **Accent**, one calm blue: dark `#7AA7FF`, light `#1F5FD1`. It is used only for unread state
  (count badge, unread time, the selected rail marker) and the "new since" line. It is a
  **separate token** (`ColorScheme.accent` extension, like `doneGreen` today), not `primary`
  (my call).
- **`primary` is neutral**: dark `#E6E6E6` / onPrimary `#121314`, light `#17181A` / onPrimary
  `#FFFFFF`. So the standard Material controls (switches, checkboxes, focused field outlines,
  cursors, spinners, text buttons, the selected Format option) come out in ink colors with no
  per-control overrides. Filled buttons are then the "inverse" primary action automatically.
- **Success green stays**, for meaning only: the onboarding done checks and "Key saved". It is
  muted to fit (exact value the builder's, still ≥4.5:1).
- **Primary actions** use inverse colors (light-on-dark button in dark mode, dark-on-light in
  light mode), not the accent.
- `error` stays red-ish; containers are not used as big fills anywhere.
- Avatars are neutral: containerHighest fill, onSurfaceVariant initial. The app badge supplies the
  color. Group sender names keep 6 distinguishable but muted hues, still ≥4.5:1 on incoming
  bubbles.
- Shapes (revised 2026-12-06, the owner asked for softer): fields, menus and chips 16dp, sheets
  24dp, dialogs 28dp, bubbles 18dp, app tiles 14dp. Buttons, the segmented choice and Catch up
  are pills.
- Type: default Roboto. Screen titles `titleLarge` (22sp), medium weight. No 32sp hero.

### Screens

- **Inbox**: one top bar row: rail toggle, "Inbox", the unread count as plain secondary text
  ("7 unread"), settings. The subtitle line goes. The rail stays; tiles get an 8dp radius, and
  the selected tile shows an accent bar plus a containerHigh backdrop instead of the outline ring.
  Rail badges are small and neutral. The rounded "sheet" goes; the list sits flat beside the rail
  with a hairline between them. Rows have inset hairline dividers. Unread rows: bold title,
  accent time, accent count badge. Catch up is a compact 8dp-radius button in inverse colors,
  "Catch up · 7", with no sparkle (a plain list/summary icon or none). It still collapses on scroll.
- **Catch-up**: top bar with back + "Catch-up". Meta line "62 unread · 6 apps · 5 min ago ·
  Claude", with "Oldest N left out" under it. "3 new since" is a single accent text line. The
  buckets are plain sections, each a small uppercase label with its count ("NEEDS REPLY  2",
  "WORTH KNOWING  2", "LOW PRIORITY  31"), then flat rows with dividers. Needs-reply rows carry
  a 2dp accent rule on the left. Low priority stays collapsed, the label row toggling it. The
  intro and message cards become plain inline text rows (icon + text); errors show in the error
  color, not on an errorContainer block. Bottom actions are 8dp buttons: "Mark all read" outlined,
  "Summarize" in inverse colors.
- **Conversation**: bubbles at 12dp with the existing tail corners. Incoming on containerHigh;
  outgoing on a muted blue-grey (dark `#26344A` / light `#DCE6F7`), not violet. The date
  separator is plain small centered text with no pill. "Open WhatsApp ↗" becomes an 8dp outlined
  button.
- **Settings**: grouped list instead of cards. Small uppercase section labels: SUMMARIES, APPS,
  CLEANUP, SETUP. SUMMARIES holds the Provider row (tap → list of presets + Custom), API key
  (masked; Save / Clear as today), Model field + Load models, Base URL field, and, for Custom
  only, a Format segmented choice (Anthropic / OpenAI-compatible). Then the note "Only sent to
  {Name} when you tap Summarize". Switching provider shows that provider's own saved state.
- **Onboarding**: title "Set up", subtitle "One Inbox needs these to read your chat
  notifications." Steps are list rows separated by hairlines, not cards. Each status is an
  outline circle with the step number, or a check when done. "Done ✓" text becomes "Done".
  Actions are the same; buttons go 8dp. The Done button is inverse colors.
- **Empty inbox**: one outline icon, "No messages yet" and the existing sentence. No blob
  illustration.
- **Health banner**: a flat full-width strip with a hairline under it: an error-colored icon,
  the text, and a text action.
- Emoji go from all UI chrome. Message content keeps its emoji.

## App icon

The app has no launcher icon today (the manifest sets none). The owner supplied one:
`C:\Users\wwwbi\Downloads\a06389ab-b64f-47b1-818b-09d0ed5e148e.png`, 1024×1024 RGB. It shows
a blue rounded tile with a shield, an envelope with an "i", mint/white chat confetti above, and
"INBOX" text. Two things in the file can't ship as-is:

- The "transparent" checkerboard around the tile is baked-in pixels, not alpha.
- The rounded tile and the "INBOX" text: Android masks adaptive icons itself, the text is
  unreadable at launcher size, and the launcher already shows the app name.

So we build an **adaptive icon** (`mipmap-anydpi-v26/ic_launcher.xml` + `ic_launcher_round.xml`;
minSdk 30, so no legacy PNG fallback is needed beyond what the adaptive icon requires):
- **Background**: a vector gradient matching the tile, `#227FC1` at the top through `#184B8A` to
  `#133171` at the bottom (sampled from the file).
- **Foreground**: the mark only (shield, envelope, confetti, roughly x 300–750, y 180–720 in the
  source), cropped from the source with its edges feathered to transparent so it blends into
  the gradient. It is scaled to sit inside the 66dp safe zone of the 108dp canvas, exported as
  density PNGs (`mipmap-*dpi/ic_launcher_foreground.png`) or one xxxhdpi WebP.
- **Monochrome** layer (Android 13 themed icons): the same mark as a white silhouette, if it can be
  derived cleanly by thresholding; otherwise skip it.
- `android:icon` / `android:roundIcon` set in the manifest. The source PNG is copied into the repo
  (`docs/brand/icon-source.png`) so the icon can be regenerated; a small script that does the
  crop lives in `scripts/`.

The icon's blue is close to the UI accent; keep the accent as specified (it's tuned for text
contrast), not the icon's darker blue.

## Testing

- Unit tests for: preset table and defaults; config persistence per id; key store per id,
  including that `anthropic` still reads `api_key_enc`; OpenAI request building and response
  parsing (content, `content_filter`, errors by status); tolerant JSON extraction (fences, prose
  around the JSON); the 400-retry-without-response_format; model-list parsing for both formats;
  provider name in messages.
- `DesignSystemTest` asserts the new tokens and contrast (accent and sender colors ≥4.5:1).
- Text tests (`lowPriorityTitle`, `catchUpLabel`, intro/subtitle) are updated.
- Re-record every Roborazzi screenshot, then look at each one, dark and light.
- The owner checks on the Poco (test phone) before any push to `main`.

## Left to the builder

Exact default model ids per provider (look them up at build time); icon choices; spacing values
within the 4/8/12 system; the exact uppercase label style; whether the provider picker is a
dropdown or a dialog list.
