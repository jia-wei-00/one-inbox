import { z } from "zod";
import type { TVerification } from "./handler";

export type TServiceAccount = { clientEmail: string; privateKey: string };

export type TFetch = (input: string, init?: RequestInit) => Promise<Response>;

type TVerifierOptions = {
  account: TServiceAccount;
  packageName: string;
  productId: string;
  fetchFn: TFetch;
  now: () => number;
};

const TOKEN_URL = "https://oauth2.googleapis.com/token";
const SCOPE = "https://www.googleapis.com/auth/androidpublisher";
const TOKEN_LIFETIME_S = 3600;
/** Renew this long before the access token expires, so a request never carries a stale one. */
const RENEW_MARGIN_MS = 5 * 60 * 1000;

/** Cancelled still means paid up until the expiry time; it only stops the next renewal. */
const PAID_STATES = new Set([
  "SUBSCRIPTION_STATE_ACTIVE",
  "SUBSCRIPTION_STATE_IN_GRACE_PERIOD",
  "SUBSCRIPTION_STATE_CANCELED",
]);

const serviceAccountSchema = z.object({ client_email: z.string(), private_key: z.string() });
const tokenResponseSchema = z.object({ access_token: z.string(), expires_in: z.number() });
const subscriptionSchema = z.object({
  subscriptionState: z.string(),
  lineItems: z.array(z.object({ productId: z.string(), expiryTime: z.string() })).default([]),
});

/** The two fields needed from a Google service account key file. */
export function parseServiceAccount(json: string): TServiceAccount {
  const parsed = serviceAccountSchema.parse(JSON.parse(json));
  return { clientEmail: parsed.client_email, privateKey: parsed.private_key };
}

/** Checks Play purchase tokens with the Play Developer API (purchases.subscriptionsv2). */
export function createVerifier({ account, packageName, productId, fetchFn, now }: TVerifierOptions) {
  let cached: { token: string; expiresMs: number } | null = null;

  async function accessToken(): Promise<string> {
    if (cached !== null && now() < cached.expiresMs - RENEW_MARGIN_MS) return cached.token;
    const issuedMs = now();
    const response = await fetchFn(TOKEN_URL, {
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded" },
      body: new URLSearchParams({
        grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
        assertion: await signedJwt(account, issuedMs),
      }).toString(),
    });
    if (!response.ok) throw new Error(`Google sign-in failed (HTTP ${response.status})`);
    const parsed = tokenResponseSchema.parse(await response.json());
    cached = { token: parsed.access_token, expiresMs: issuedMs + parsed.expires_in * 1000 };
    return parsed.access_token;
  }

  return async function verify(purchaseToken: string): Promise<TVerification> {
    const url =
      `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/${packageName}` +
      `/purchases/subscriptionsv2/tokens/${encodeURIComponent(purchaseToken)}`;
    const response = await fetchFn(url, { headers: { Authorization: `Bearer ${await accessToken()}` } });
    // Play answers these for a token it doesn't know (made up, or from another app).
    if ([400, 404, 410].includes(response.status)) return { active: false, expiryMs: 0 };
    if (!response.ok) throw new Error(`Play check failed (HTTP ${response.status})`);
    const subscription = subscriptionSchema.parse(await response.json());
    const expiries = subscription.lineItems
      .filter((item) => item.productId === productId)
      .map((item) => Date.parse(item.expiryTime))
      .filter((ms) => Number.isFinite(ms));
    if (!PAID_STATES.has(subscription.subscriptionState) || expiries.length === 0) {
      return { active: false, expiryMs: 0 };
    }
    return { active: true, expiryMs: Math.max(...expiries) };
  };
}

async function signedJwt(account: TServiceAccount, issuedMs: number): Promise<string> {
  const iat = Math.floor(issuedMs / 1000);
  const header = base64Url(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const claims = base64Url(
    JSON.stringify({ iss: account.clientEmail, scope: SCOPE, aud: TOKEN_URL, iat, exp: iat + TOKEN_LIFETIME_S }),
  );
  const key = await crypto.subtle.importKey(
    "pkcs8",
    pemToDer(account.privateKey),
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["sign"],
  );
  const signature = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, new TextEncoder().encode(`${header}.${claims}`));
  return `${header}.${claims}.${base64Url(new Uint8Array(signature))}`;
}

function pemToDer(pem: string): Uint8Array {
  const base64 = pem.replace(/-----(BEGIN|END) PRIVATE KEY-----/g, "").replace(/\s/g, "");
  return Uint8Array.from(atob(base64), (char) => char.charCodeAt(0));
}

function base64Url(data: string | Uint8Array): string {
  const bytes = typeof data === "string" ? new TextEncoder().encode(data) : data;
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}
