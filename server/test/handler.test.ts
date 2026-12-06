import { describe, expect, it } from "vitest";
import { z } from "zod";
import { handle, type TDeps, type TStore, type TVerification } from "../src/handler";

const NOW = Date.UTC(2026, 11, 6, 12, 0, 0);
const HOUR = 60 * 60 * 1000;

class MemoryStore implements TStore {
  readonly subs = new Map<string, { expiryMs: number; checkedMs: number }>();
  readonly counts = new Map<string, number>();

  async subscription(tokenHash: string) {
    return this.subs.get(tokenHash) ?? null;
  }

  async saveSubscription(tokenHash: string, expiryMs: number, checkedMs: number) {
    this.subs.set(tokenHash, { expiryMs, checkedMs });
  }

  async usage(tokenHash: string, month: string) {
    return this.counts.get(`${tokenHash}/${month}`) ?? 0;
  }

  async addUsage(tokenHash: string, month: string) {
    const key = `${tokenHash}/${month}`;
    this.counts.set(key, (this.counts.get(key) ?? 0) + 1);
  }
}

const QWEN_OK = JSON.stringify({
  choices: [{ message: { role: "assistant", content: '{"needs_reply":[]}' }, finish_reason: "stop" }],
});

type TSetupOptions = { verification?: TVerification | Error; model?: Response };

function setup({ verification, model }: TSetupOptions = {}) {
  const store = new MemoryStore();
  const verified: string[] = [];
  const sent: unknown[] = [];
  const deps: TDeps = {
    store,
    verify: async (token) => {
      verified.push(token);
      const result = verification ?? { active: true, expiryMs: NOW + 30 * 24 * HOUR };
      if (result instanceof Error) throw result;
      return result;
    },
    callModel: async (body) => {
      const parsed: unknown = JSON.parse(body);
      sent.push(parsed);
      return model?.clone() ?? new Response(QWEN_OK, { status: 200 });
    },
    now: () => NOW,
    config: { model: "qwen3.7-flash", monthlyLimit: 3, maxPromptChars: 1000, maxTokens: 4000 },
  };
  return { deps, store, verified, sent };
}

function request(body: unknown, token: string | null = "tok", path = "/v1/chat/completions") {
  const headers = new Headers({ "Content-Type": "application/json" });
  if (token !== null) headers.set("Authorization", `Bearer ${token}`);
  return new Request(`https://ai.example${path}`, { method: "POST", headers, body: JSON.stringify(body) });
}

const appMessages = [
  { role: "system", content: "Summarize." },
  { role: "user", content: "c1 Alice: hi" },
];
const appBody = { model: "default", messages: appMessages, response_format: { type: "json_object" } };

const errorSchema = z.object({ error: z.object({ message: z.string() }) });

async function errorOf(res: Response) {
  return errorSchema.parse(await res.json()).error.message;
}

describe("handle", () => {
  it("forwards to the server's model with thinking off and passes the reply back", async () => {
    const { deps, sent } = setup();
    const res = await handle(request({ ...appBody, model: "qwen-max", max_tokens: 99999 }), deps);
    expect(res.status).toBe(200);
    expect(await res.text()).toBe(QWEN_OK);
    expect(sent).toEqual([
      {
        model: "qwen3.7-flash",
        messages: appMessages,
        max_tokens: 4000,
        enable_thinking: false,
        response_format: { type: "json_object" },
      },
    ]);
  });

  it("drops response_format when the app retries without JSON mode", async () => {
    const { deps, sent } = setup();
    await handle(request({ messages: appMessages }), deps);
    expect(sent).toEqual([{ model: "qwen3.7-flash", messages: appMessages, max_tokens: 4000, enable_thinking: false }]);
  });

  it("refuses a missing token without asking Google", async () => {
    const { deps, verified } = setup();
    const res = await handle(request(appBody, null), deps);
    expect(res.status).toBe(402);
    expect(await errorOf(res)).toBe("Subscribe to One Inbox AI in Settings");
    expect(verified).toEqual([]);
  });

  it("refuses an inactive subscription", async () => {
    const { deps, sent } = setup({ verification: { active: false, expiryMs: 0 } });
    const res = await handle(request(appBody), deps);
    expect(res.status).toBe(402);
    expect(await errorOf(res)).toBe("Your One Inbox AI subscription isn't active");
    expect(sent).toEqual([]);
  });

  it("says so when Google can't be reached", async () => {
    const { deps } = setup({ verification: new Error("google down") });
    const res = await handle(request(appBody), deps);
    expect(res.status).toBe(503);
    expect(await errorOf(res)).toBe("Couldn't check your subscription, try again");
  });

  it("reuses a check for an hour, then asks Google again", async () => {
    const { deps, verified } = setup();
    await handle(request(appBody), deps);
    await handle(request(appBody), deps);
    expect(verified).toEqual(["tok"]);
    deps.now = () => NOW + HOUR + 1;
    await handle(request(appBody), deps);
    expect(verified).toEqual(["tok", "tok"]);
  });

  it("asks Google again once a cached subscription has expired", async () => {
    const { deps, verified } = setup({ verification: { active: true, expiryMs: NOW + 1000 } });
    await handle(request(appBody), deps);
    deps.now = () => NOW + 2000;
    await handle(request(appBody), deps);
    expect(verified).toHaveLength(2);
  });

  it("never stores the token itself", async () => {
    const { deps, store } = setup();
    await handle(request(appBody, "secret-token"), deps);
    const keys = [...store.subs.keys(), ...store.counts.keys()].join(" ");
    expect(keys).not.toContain("secret-token");
    expect([...store.subs.keys()]).toEqual([expect.stringMatching(/^[0-9a-f]{64}$/)]);
  });

  it("counts successful calls and stops at the monthly limit", async () => {
    const { deps, sent } = setup();
    for (let i = 0; i < 3; i++) {
      expect((await handle(request(appBody), deps)).status).toBe(200);
    }
    const res = await handle(request(appBody), deps);
    expect(res.status).toBe(402);
    expect(await errorOf(res)).toBe("You've used this month's 3 catch-ups; more on the 1st");
    expect(sent).toHaveLength(3);
  });

  it("starts a new count each month", async () => {
    const { deps } = setup({ verification: { active: true, expiryMs: Date.UTC(2027, 5, 1) } });
    for (let i = 0; i < 3; i++) {
      await handle(request(appBody), deps);
    }
    deps.now = () => Date.UTC(2027, 0, 1, 0, 0, 1);
    expect((await handle(request(appBody), deps)).status).toBe(200);
  });

  it("doesn't count failed model calls", async () => {
    const { deps, store } = setup({ model: new Response("{}", { status: 500 }) });
    const res = await handle(request(appBody), deps);
    expect(res.status).toBe(502);
    expect(await errorOf(res)).toBe("One Inbox AI couldn't make the summary, try again");
    expect([...store.counts.values()]).toEqual([]);
  });

  it("says busy without the provider's details", async () => {
    const { deps } = setup({ model: new Response('{"error":{"message":"qwen quota"}}', { status: 429 }) });
    const res = await handle(request(appBody), deps);
    expect(res.status).toBe(429);
    expect(await res.text()).not.toContain("qwen");
  });

  it("keeps a rejected request a 400, so the app retries without JSON mode", async () => {
    const { deps } = setup({ model: new Response('{"error":{"message":"bad response_format"}}', { status: 400 }) });
    const res = await handle(request(appBody), deps);
    expect(res.status).toBe(400);
    expect(await res.text()).not.toContain("response_format");
  });

  it("refuses prompts over the size limit before checking the subscription", async () => {
    const { deps, verified } = setup();
    const big = { messages: [{ role: "user", content: "x".repeat(1001) }] };
    const res = await handle(request(big), deps);
    expect(res.status).toBe(413);
    expect(await errorOf(res)).toBe("Too many messages for one catch-up");
    expect(verified).toEqual([]);
  });

  it("rejects malformed bodies", async () => {
    const { deps } = setup();
    for (const body of [{}, { messages: "hi" }, { messages: [{ role: "user", content: 5 }] }, { messages: [] }]) {
      expect((await handle(request(body), deps)).status).toBe(422);
    }
    const notJson = new Request("https://ai.example/v1/chat/completions", {
      method: "POST",
      headers: { Authorization: "Bearer tok" },
      body: "{",
    });
    expect((await handle(notJson, deps)).status).toBe(422);
  });

  it("only serves POST /v1/chat/completions", async () => {
    const { deps } = setup();
    expect((await handle(request(appBody, "tok", "/v1/models"), deps)).status).toBe(404);
    const get = new Request("https://ai.example/v1/chat/completions", { headers: { Authorization: "Bearer tok" } });
    expect((await handle(get, deps)).status).toBe(405);
  });
});
