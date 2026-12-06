# One Inbox AI subscription and daily catch-up

## Why

The owner wants the app to earn money without ads. Most people won't create an AI account and
paste an API key, so the paid product is "Catch-up without a key": a cheap Google Play
subscription, with summaries made by Qwen 3.7 Flash through the owner's own server.

## Decided with the owner

- Price: about $0.99 a month or $4.99 a year (set in Play Console, not in code).
- Nothing else is locked. Bringing your own key stays free and works as before.
- The subscription covers Catch-up when the user taps it, plus a new Settings option to catch up
  automatically every day.
- Model: Qwen 3.7 Flash on Alibaba Model Studio, thinking off.
- No login system. The Google Play purchase token is the user's identity.
- The owner already has a Play Console account and a Qwen key. Keys never appear in chat, the
  repo, the app or CI; they go into Cloudflare secrets.

## Approaches considered

1. **Ads** — rejected: privacy, size and lag costs for very little money.
2. **One-time Pro unlock** — no server, but the AI cost stays with the user (they still need a key).
3. **Subscription with AI included, through a small server (chosen)** — the only option that
   removes the key setup, which is the real barrier for normal users.

## Design

### Server (`server/`, Cloudflare Worker, TypeScript)

- `POST /v1/chat/completions`, OpenAI-compatible, so the app reuses its OpenAI client.
  The bearer token is the Play purchase token.
- Checks the token with the Google Play Developer API (`purchases.subscriptionsv2`), using a
  service account. Active or in-grace-period subscriptions for the configured product pass.
  A check is cached for an hour in D1.
- Monthly cap per subscription (default 300 calls), counted in D1 after a successful call.
- Forwards to Qwen with the server's model, `enable_thinking: false` and a max_tokens cap,
  whatever the app asked for. Prompts over the character cap (default 120,000) are refused.
- Errors are OpenAI-style `{"error":{"message":...}}` with status 402 (no subscription or
  limit reached) or 413 (too long), so the app shows the server's own words.
- Secrets: `QWEN_API_KEY`, `GOOGLE_SERVICE_ACCOUNT_JSON`. Vars: package name, product id,
  model, limits.

### App

- A "One Inbox AI" provider, listed first. Its URL is the Worker's, built in at compile time; when
  no URL is configured the option is hidden. The default provider stays Claude, so existing
  installs keep using their saved key.
- When it is selected, Settings shows the subscription instead of key, model and URL fields:
  monthly and yearly buttons with Play's localized prices, the active state, and Restore.
- Google Play Billing (billing-ktx 9.1.0). Purchases are acknowledged by the app; the token is
  read from Play on each Catch-up, never stored by the app.
- Catch-up with One Inbox AI and no active subscription returns a "Subscribe in Settings" outcome.

### Daily catch-up

- Settings: "Daily catch-up" switch and a time (default 08:00). Works with any provider, the
  owner's call: it is a convenience, and with your own key you pay for it yourself.
- WorkManager one-time work, re-enqueued for the next day after each run, needing a network
  connection. Enabling it asks for notification permission on Android 13+.
- When the summary is ready, a notification ("3 need a reply") opens Catch-up. Nothing unread
  means no notification; a failure posts one quiet notification with the reason.

## Left to the builder

Exact copy, layout within the existing Quiet-utility style, table names, test structure.
