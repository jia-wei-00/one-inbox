import { z } from "zod";
import { d1Store } from "./d1-store";
import { createVerifier, parseServiceAccount } from "./google-play";
import { handle, type TVerification } from "./handler";

type TEnv = {
  DB: D1Database;
  QWEN_API_KEY: string;
  GOOGLE_SERVICE_ACCOUNT_JSON: string;
  PACKAGE_NAME: string;
  PRODUCT_ID: string;
  QWEN_BASE_URL: string;
  QWEN_MODEL: string;
  MONTHLY_LIMIT: string;
  MAX_PROMPT_CHARS: string;
  MAX_TOKENS: string;
};

const settingsSchema = z.object({
  QWEN_API_KEY: z.string().min(1),
  GOOGLE_SERVICE_ACCOUNT_JSON: z.string().min(1),
  PACKAGE_NAME: z.string().min(1),
  PRODUCT_ID: z.string().min(1),
  QWEN_BASE_URL: z.url(),
  QWEN_MODEL: z.string().min(1),
  MONTHLY_LIMIT: z.coerce.number().int().positive(),
  MAX_PROMPT_CHARS: z.coerce.number().int().positive(),
  MAX_TOKENS: z.coerce.number().int().positive(),
});

// One per isolate, so its Google access token is reused across requests.
let verify: ((token: string) => Promise<TVerification>) | null = null;

export default {
  async fetch(request, env) {
    const settings = settingsSchema.safeParse(env);
    if (!settings.success) {
      console.error("Missing or invalid settings", settings.error.issues.map((issue) => issue.path.join(".")));
      return Response.json({ error: { message: "One Inbox AI isn't set up yet" } }, { status: 503 });
    }
    const config = settings.data;
    verify ??= createVerifier({
      account: parseServiceAccount(config.GOOGLE_SERVICE_ACCOUNT_JSON),
      packageName: config.PACKAGE_NAME,
      productId: config.PRODUCT_ID,
      fetchFn: (input, init) => fetch(input, init),
      now: () => Date.now(),
    });
    return handle(request, {
      store: d1Store(env.DB),
      verify,
      callModel: (body) =>
        fetch(`${config.QWEN_BASE_URL}/chat/completions`, {
          method: "POST",
          headers: { Authorization: `Bearer ${config.QWEN_API_KEY}`, "Content-Type": "application/json" },
          body,
        }),
      now: () => Date.now(),
      config: {
        model: config.QWEN_MODEL,
        monthlyLimit: config.MONTHLY_LIMIT,
        maxPromptChars: config.MAX_PROMPT_CHARS,
        maxTokens: config.MAX_TOKENS,
      },
    });
  },
} satisfies ExportedHandler<TEnv>;
