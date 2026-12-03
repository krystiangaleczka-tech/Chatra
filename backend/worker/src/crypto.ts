import { createHash, createHmac, randomBytes, timingSafeEqual } from "node:crypto";
import { Problem } from "./http";

const encoder = new TextEncoder();

export function sha(data: Uint8Array | string): string {
  return createHash("sha256").update(typeof data === "string" ? encoder.encode(data) : data).digest("hex");
}

export function hmacHex(secret: Uint8Array, message: string): string {
  return createHmac("sha256", secret).update(message).digest("hex");
}

export function randomHex(bytes: number): string {
  return randomBytes(bytes).toString("hex");
}

/** Odpowiednik secrets.token_urlsafe(32): 43 znaki base64url bez paddingu. */
export function tokenUrlsafe(bytes: number): string {
  return randomBytes(bytes).toString("base64url");
}

export function equalText(a: string, b: string): boolean {
  const left = encoder.encode(a);
  const right = encoder.encode(b);
  return left.length === right.length && timingSafeEqual(left, right);
}

export function equalBytes(a: Uint8Array, b: Uint8Array): boolean {
  return a.length === b.length && timingSafeEqual(a, b);
}

export function hexToBytes(value: string): Uint8Array {
  if (!/^([0-9a-fA-F]{2})*$/.test(value)) throw new Error("hex");
  const out = new Uint8Array(value.length / 2);
  for (let i = 0; i < out.length; i++) out[i] = parseInt(value.slice(i * 2, i * 2 + 2), 16);
  return out;
}

/** base64url bez paddingu, maksymalnie 160 znaków (decode() z pilota). */
export function decodeB64Url(value: string): Uint8Array {
  if (!/^[A-Za-z0-9_-]{1,160}$/.test(value) || value.length % 4 === 1) throw new Error("base64");
  const normal = value.replace(/-/g, "+").replace(/_/g, "/") + "=".repeat((4 - (value.length % 4)) % 4);
  const raw = atob(normal);
  const out = new Uint8Array(raw.length);
  for (let i = 0; i < raw.length; i++) out[i] = raw.charCodeAt(i);
  return out;
}

const P256 = { name: "ECDSA", namedCurve: "P-256" } as const;

/** Klucz publiczny DER SPKI P-256 w kanonicznej postaci; inaczej 400 invalid_public_key. */
export async function canonicalPublicKey(value: string): Promise<Uint8Array> {
  try {
    const raw = decodeB64Url(value);
    const key = await crypto.subtle.importKey("spki", raw, P256, true, ["verify"]);
    const exported = new Uint8Array(await crypto.subtle.exportKey("spki", key) as ArrayBuffer);
    if (!equalBytes(exported, raw)) throw new Error("non-canonical");
    return raw;
  } catch {
    throw new Problem(400, "invalid_public_key");
  }
}

/** DER ECDSA (SEQUENCE r, s) → 64 bajty r||s dla WebCrypto. Ścisły parser: odrzuca nadmiarowe bajty. */
export function derToRaw(der: Uint8Array): Uint8Array {
  let index = 0;
  const take = () => { if (index >= der.length) throw new Error("der"); return der[index++]; };
  if (take() !== 0x30) throw new Error("der");
  const length = take();
  if (length & 0x80 || length !== der.length - 2) throw new Error("der");
  const out = new Uint8Array(64);
  for (let part = 0; part < 2; part++) {
    if (take() !== 0x02) throw new Error("der");
    const size = take();
    if (size < 1 || size > 33 || index + size > der.length) throw new Error("der");
    let value = der.slice(index, index + size);
    index += size;
    if (value[0] & 0x80) throw new Error("der");
    if (value.length > 1 && value[0] === 0 && !(value[1] & 0x80)) throw new Error("der");
    if (value.length === 33) { if (value[0] !== 0) throw new Error("der"); value = value.slice(1); }
    out.set(value, part * 32 + (32 - value.length));
  }
  if (index !== der.length) throw new Error("der");
  return out;
}

export async function verifyEcdsa(publicKey: Uint8Array, signatureB64: string, message: Uint8Array): Promise<boolean> {
  try {
    const key = await crypto.subtle.importKey("spki", publicKey, P256, false, ["verify"]);
    return await crypto.subtle.verify({ name: "ECDSA", hash: "SHA-256" }, key, derToRaw(decodeB64Url(signatureB64)), message);
  } catch {
    return false;
  }
}

/** AES-256-GCM jak AESGCM z pilota: nonce(12) || szyfrogram || tag(16), AAD = ID instalacji. */
export async function encryptNumber(keyHex: string, number: string, installation: string): Promise<Uint8Array> {
  const key = await crypto.subtle.importKey("raw", hexToBytes(keyHex), "AES-GCM", false, ["encrypt"]);
  const nonce = randomBytes(12);
  const sealed = new Uint8Array(await crypto.subtle.encrypt({ name: "AES-GCM", iv: nonce, additionalData: encoder.encode(installation) }, key, encoder.encode(number)));
  const out = new Uint8Array(12 + sealed.length);
  out.set(nonce);
  out.set(sealed, 12);
  return out;
}

export async function decryptNumber(keyHex: string, value: Uint8Array, installation: string): Promise<string | null> {
  try {
    const key = await crypto.subtle.importKey("raw", hexToBytes(keyHex), "AES-GCM", false, ["decrypt"]);
    const plain = await crypto.subtle.decrypt({ name: "AES-GCM", iv: value.slice(0, 12), additionalData: encoder.encode(installation) }, key, value.slice(12));
    return new TextDecoder().decode(plain);
  } catch {
    return null;
  }
}
