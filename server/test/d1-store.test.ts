import { readFileSync } from "node:fs";
import { afterAll, beforeAll, describe, expect, it } from "vitest";
import { getPlatformProxy } from "wrangler";
import { d1Store } from "../src/d1-store";

type TProxy = Awaited<ReturnType<typeof getPlatformProxy<{ DB: D1Database }>>>;

let proxy: TProxy;

beforeAll(async () => {
  // A throwaway local D1, never the deployed one.
  proxy = await getPlatformProxy<{ DB: D1Database }>({ persist: false });
  // Comments go first: one of them contains a semicolon.
  const schema = readFileSync(`${process.cwd()}/schema.sql`, "utf8").replace(/--.*$/gm, "");
  const statements = schema
    .split(";")
    .map((statement) => statement.trim())
    .filter((statement) => statement.length > 0);
  for (const statement of statements) {
    await proxy.env.DB.prepare(statement).run();
  }
}, 60_000);

afterAll(async () => {
  await proxy.dispose();
});

describe("d1Store", () => {
  it("saves and replaces a subscription check", async () => {
    const store = d1Store(proxy.env.DB);
    expect(await store.subscription("h1")).toBeNull();
    await store.saveSubscription("h1", 2000, 1000);
    await store.saveSubscription("h1", 5000, 3000);
    expect(await store.subscription("h1")).toEqual({ expiryMs: 5000, checkedMs: 3000 });
  });

  it("counts usage per subscription and month", async () => {
    const store = d1Store(proxy.env.DB);
    expect(await store.usage("h2", "2026-12")).toBe(0);
    await store.addUsage("h2", "2026-12");
    await store.addUsage("h2", "2026-12");
    await store.addUsage("h2", "2027-01");
    await store.addUsage("h3", "2026-12");
    expect(await store.usage("h2", "2026-12")).toBe(2);
    expect(await store.usage("h2", "2027-01")).toBe(1);
    expect(await store.usage("h3", "2026-12")).toBe(1);
  });
});
