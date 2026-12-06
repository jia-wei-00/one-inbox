import { z } from "zod";

export type TVerification = { active: boolean; expiryMs: number };

export type TStore = {
  /** The last Google check of an active subscription, or null if there is none. */
  subscription(tokenHash: string): Promise<{ expiryMs: number; checkedMs: number } | null>;
  saveSubscription(tokenHash: string, expiryMs: number, checkedMs: number): Promise<void>;
  usage(tokenHash: string, month: string): Promise<number>;
  addUsage(tokenHash: string, month: string): Promise<void>;
};

export type TConfig = { model: string; monthlyLimit: number; maxPromptChars: number; maxTokens: number };

export type TDeps = {
  store: TStore;
  /** Asks Google Play about a purchase token. Throws when Google can't answer. */
  verify(token: string): Promise<TVerification>;
  /** Sends an OpenAI-style chat request body to the model provider. */
  callModel(body: string): Promise<Response>;
  now(): number;
  config: TConfig;
};

const CHECK_TTL_MS = 60 * 60 * 1000;

const requestSchema = z.object({
  messages: z.array(z.object({ role: z.enum(["system", "user", "assistant"]), content: z.string() })).min(1),
  response_format: z.object({ type: z.literal("json_object") }).optional(),
});

/**
 * One catch-up for a Play subscriber: an OpenAI-compatible chat call, sent on to the server's own
 * model whatever the app asked for. The purchase token is the bearer key; only its hash is stored.
 */
export async function handle(request: Request, deps: TDeps): Promise<Response> {
  if (new URL(request.url).pathname !== "/v1/chat/completions") return error(404, "Not found");
  if (request.method !== "POST") return error(405, "Use POST");

  const parsed = requestSchema.safeParse(await readJson(request));
  if (!parsed.success) return error(422, "Malformed request");
  const { messages, response_format: responseFormat } = parsed.data;
  const promptChars = messages.reduce((sum, message) => sum + message.content.length, 0);
  if (promptChars > deps.config.maxPromptChars) return error(413, "Too many messages for one catch-up");

  const token = bearerToken(request);
  if (token === null) return error(402, "Subscribe to One Inbox AI in Settings");
  const tokenHash = await sha256Hex(token);
  const now = deps.now();

  let active: boolean;
  try {
    active = await isActive(token, tokenHash, now, deps);
  } catch {
    // Google's own error text isn't the user's business; the message says what to do.
    return error(503, "Couldn't check your subscription, try again");
  }
  if (!active) return error(402, "Your One Inbox AI subscription isn't active");

  const month = new Date(now).toISOString().slice(0, 7);
  const { monthlyLimit } = deps.config;
  if ((await deps.store.usage(tokenHash, month)) >= monthlyLimit) {
    return error(402, `You've used this month's ${monthlyLimit} catch-ups; more on the 1st`);
  }

  const upstream = await deps.callModel(
    JSON.stringify({
      model: deps.config.model,
      messages,
      max_tokens: deps.config.maxTokens,
      // Summarizing chats doesn't need reasoning, and its tokens are billed as output.
      enable_thinking: false,
      ...(responseFormat ? { response_format: responseFormat } : {}),
    }),
  );
  if (upstream.ok) {
    await deps.store.addUsage(tokenHash, month);
    return new Response(upstream.body, { status: 200, headers: { "Content-Type": "application/json" } });
  }
  // The provider's wording can name it or quote the request; the app gets its own words instead.
  if (upstream.status === 429) return error(429, "One Inbox AI is busy, try again shortly");
  // A 400 makes the app retry once without JSON mode, so it must stay a 400.
  if (upstream.status === 400) return error(400, "One Inbox AI couldn't read the request");
  return error(502, "One Inbox AI couldn't make the summary, try again");
}

async function isActive(token: string, tokenHash: string, now: number, deps: TDeps): Promise<boolean> {
  const cached = await deps.store.subscription(tokenHash);
  if (cached !== null && now - cached.checkedMs < CHECK_TTL_MS && cached.expiryMs > now) return true;
  const verification = await deps.verify(token);
  if (!verification.active || verification.expiryMs <= now) return false;
  await deps.store.saveSubscription(tokenHash, verification.expiryMs, now);
  return true;
}

async function readJson(request: Request): Promise<unknown> {
  try {
    return await request.json();
  } catch {
    // Not JSON: the schema then rejects the null as malformed.
    return null;
  }
}

function bearerToken(request: Request): string | null {
  const match = /^Bearer (\S+)$/.exec(request.headers.get("Authorization") ?? "");
  return match?.[1] ?? null;
}

async function sha256Hex(text: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text));
  return [...new Uint8Array(digest)].map((byte) => byte.toString(16).padStart(2, "0")).join("");
}

function error(status: number, message: string): Response {
  return Response.json({ error: { message } }, { status });
}
