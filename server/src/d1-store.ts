import { z } from "zod";
import type { TStore } from "./handler";

const subscriptionRowSchema = z.object({ expiry_ms: z.number(), checked_ms: z.number() });
const usageRowSchema = z.object({ count: z.number() });

/** The store on Cloudflare D1, with the tables in schema.sql. */
export function d1Store(db: D1Database): TStore {
  return {
    async subscription(tokenHash) {
      const row: unknown = await db
        .prepare("SELECT expiry_ms, checked_ms FROM subscriptions WHERE token_hash = ?")
        .bind(tokenHash)
        .first();
      if (row === null) return null;
      const parsed = subscriptionRowSchema.parse(row);
      return { expiryMs: parsed.expiry_ms, checkedMs: parsed.checked_ms };
    },

    async saveSubscription(tokenHash, expiryMs, checkedMs) {
      await db
        .prepare(
          "INSERT INTO subscriptions (token_hash, expiry_ms, checked_ms) VALUES (?, ?, ?) " +
            "ON CONFLICT (token_hash) DO UPDATE SET expiry_ms = excluded.expiry_ms, checked_ms = excluded.checked_ms",
        )
        .bind(tokenHash, expiryMs, checkedMs)
        .run();
    },

    async usage(tokenHash, month) {
      const row: unknown = await db
        .prepare("SELECT count FROM usage WHERE token_hash = ? AND month = ?")
        .bind(tokenHash, month)
        .first();
      return row === null ? 0 : usageRowSchema.parse(row).count;
    },

    async addUsage(tokenHash, month) {
      await db
        .prepare(
          "INSERT INTO usage (token_hash, month, count) VALUES (?, ?, 1) " +
            "ON CONFLICT (token_hash, month) DO UPDATE SET count = count + 1",
        )
        .bind(tokenHash, month)
        .run();
    },
  };
}
