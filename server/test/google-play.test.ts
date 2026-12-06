import { beforeAll, describe, expect, it } from "vitest";
import { z } from "zod";
import { createVerifier, parseServiceAccount } from "../src/google-play";

const NOW = Date.UTC(2026, 11, 6, 12, 0, 0);
const TOKEN_URL = "https://oauth2.googleapis.com/token";
const PLAY_URL =
  "https://androidpublisher.googleapis.com/androidpublisher/v3/applications/one.inbox/purchases/subscriptionsv2/tokens/";

let privateKeyPem = "";
let publicKey: CryptoKey;

beforeAll(async () => {
  const pair = await crypto.subtle.generateKey(
    { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" },
    true,
    ["sign", "verify"],
  );
  if (!("publicKey" in pair)) throw new Error("expected a key pair");
  publicKey = pair.publicKey;
  const exported = await crypto.subtle.exportKey("pkcs8", pair.privateKey);
  if (!(exported instanceof ArrayBuffer)) throw new Error("expected DER bytes");
  const der = new Uint8Array(exported);
  const base64 = btoa(String.fromCharCode(...der)).replace(/(.{64})/g, "$1\n");
  privateKeyPem = `-----BEGIN PRIVATE KEY-----\n${base64}\n-----END PRIVATE KEY-----\n`;
});

function base64UrlDecode(part: string): Uint8Array {
  const base64 = part.replace(/-/g, "+").replace(/_/g, "/");
  return Uint8Array.from(atob(base64), (char) => char.charCodeAt(0));
}

const claimsSchema = z.object({ iss: z.string(), scope: z.string(), aud: z.string(), iat: z.number(), exp: z.number() });

type TFakeGoogle = { playStatus?: number; playBody?: unknown };

function fakeGoogle({ playStatus = 200, playBody = {} }: TFakeGoogle = {}) {
  const calls: string[] = [];
  const claims: Array<z.infer<typeof claimsSchema>> = [];
  const fetchFn = async (input: string, init?: RequestInit): Promise<Response> => {
    calls.push(input);
    if (input === TOKEN_URL) {
      const form = new URLSearchParams(String(init?.body));
      expect(form.get("grant_type")).toBe("urn:ietf:params:oauth:grant-type:jwt-bearer");
      const [header, payload, signature] = (form.get("assertion") ?? "").split(".");
      const signed = new TextEncoder().encode(`${header}.${payload}`);
      const valid = await crypto.subtle.verify("RSASSA-PKCS1-v1_5", publicKey, base64UrlDecode(signature), signed);
      expect(valid).toBe(true);
      claims.push(claimsSchema.parse(JSON.parse(new TextDecoder().decode(base64UrlDecode(payload)))));
      return Response.json({ access_token: "google-access", expires_in: 3600 });
    }
    expect(new Headers(init?.headers).get("Authorization")).toBe("Bearer google-access");
    return Response.json(playBody, { status: playStatus });
  };
  return { fetchFn, calls, claims };
}

function verifier(google: ReturnType<typeof fakeGoogle>, now = () => NOW) {
  const account = { clientEmail: "play@example.iam.gserviceaccount.com", privateKey: privateKeyPem };
  return createVerifier({ account, packageName: "one.inbox", productId: "one_inbox_ai", fetchFn: google.fetchFn, now });
}

const expiry = "2027-01-06T12:00:00.000Z";

function subscription(state: string, productId = "one_inbox_ai") {
  return { subscriptionState: state, lineItems: [{ productId, expiryTime: expiry }] };
}

describe("parseServiceAccount", () => {
  it("reads the fields of a Google key file", () => {
    const json = JSON.stringify({ type: "service_account", client_email: "a@b.c", private_key: "PEM", project_id: "p" });
    expect(parseServiceAccount(json)).toEqual({ clientEmail: "a@b.c", privateKey: "PEM" });
  });

  it("refuses anything else", () => {
    expect(() => parseServiceAccount('{"client_email":"a@b.c"}')).toThrow();
    expect(() => parseServiceAccount("not json")).toThrow();
  });
});

describe("createVerifier", () => {
  it("signs in as the service account and asks Play about the token", async () => {
    const google = fakeGoogle({ playBody: subscription("SUBSCRIPTION_STATE_ACTIVE") });
    expect(await verifier(google)("a/b+c")).toEqual({ active: true, expiryMs: Date.parse(expiry) });
    expect(google.calls).toEqual([TOKEN_URL, `${PLAY_URL}a%2Fb%2Bc`]);
    expect(google.claims).toEqual([
      {
        iss: "play@example.iam.gserviceaccount.com",
        scope: "https://www.googleapis.com/auth/androidpublisher",
        aud: TOKEN_URL,
        iat: NOW / 1000,
        exp: NOW / 1000 + 3600,
      },
    ]);
  });

  it("reuses the access token until shortly before it expires", async () => {
    const google = fakeGoogle({ playBody: subscription("SUBSCRIPTION_STATE_ACTIVE") });
    let now = NOW;
    const verify = verifier(google, () => now);
    await verify("t");
    now += 50 * 60 * 1000;
    await verify("t");
    expect(google.calls.filter((url) => url === TOKEN_URL)).toHaveLength(1);
    now += 10 * 60 * 1000;
    await verify("t");
    expect(google.calls.filter((url) => url === TOKEN_URL)).toHaveLength(2);
  });

  it("counts grace period and cancelled-but-paid-up as active", async () => {
    for (const state of ["SUBSCRIPTION_STATE_IN_GRACE_PERIOD", "SUBSCRIPTION_STATE_CANCELED"]) {
      expect((await verifier(fakeGoogle({ playBody: subscription(state) }))("t")).active).toBe(true);
    }
  });

  it("treats every other state as inactive", async () => {
    for (const state of [
      "SUBSCRIPTION_STATE_EXPIRED",
      "SUBSCRIPTION_STATE_ON_HOLD",
      "SUBSCRIPTION_STATE_PAUSED",
      "SUBSCRIPTION_STATE_PENDING",
    ]) {
      expect((await verifier(fakeGoogle({ playBody: subscription(state) }))("t")).active).toBe(false);
    }
  });

  it("ignores other products", async () => {
    const google = fakeGoogle({ playBody: subscription("SUBSCRIPTION_STATE_ACTIVE", "something_else") });
    expect((await verifier(google)("t")).active).toBe(false);
  });

  it("treats an unknown token as inactive", async () => {
    for (const playStatus of [400, 404, 410]) {
      expect(await verifier(fakeGoogle({ playStatus }))("t")).toEqual({ active: false, expiryMs: 0 });
    }
  });

  it("throws when Play itself fails", async () => {
    await expect(verifier(fakeGoogle({ playStatus: 500 }))("t")).rejects.toThrow();
    await expect(verifier(fakeGoogle({ playStatus: 401 }))("t")).rejects.toThrow();
  });
});
