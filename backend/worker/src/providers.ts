import { ProviderUnavailable } from "./http";

export interface Otp {
  start(number: string): Promise<string>;
  verify(sid: string, code: string): Promise<string | null>;
}

export interface Play {
  readonly product: string;
  verify(token: string): Promise<"active" | "pending" | "invalid">;
}

export interface Push {
  /** true: przyjęte, false: token wyrejestrowany; wyjątek ProviderUnavailable: ponów później. */
  send(token: string, data: Record<string, string>): Promise<boolean>;
}

const TIMEOUT_MS = 8_000;

async function request(url: string, init: RequestInit): Promise<Response> {
  try {
    return await fetch(url, { ...init, signal: AbortSignal.timeout(TIMEOUT_MS) });
  } catch {
    throw new ProviderUnavailable();
  }
}

async function jsonOf(response: Response): Promise<Record<string, any>> {
  try {
    return await response.json() as Record<string, any>;
  } catch {
    throw new ProviderUnavailable();
  }
}

/** Twilio Verify: zachowanie identyczne z providers.TwilioVerify pilota. */
export class TwilioVerify implements Otp {
  private readonly url: string;
  private readonly auth: string;

  constructor(service: string, key: string, secret: string) {
    if (!/^VA[0-9a-fA-F]{32}$/.test(service)) throw new Error("Invalid Verify service");
    this.url = `https://verify.twilio.com/v2/Services/${service}`;
    this.auth = "Basic " + btoa(`${key}:${secret}`);
  }

  private async post(path: string, data: Record<string, string>): Promise<Record<string, any>> {
    const response = await request(this.url + path, {
      method: "POST", body: new URLSearchParams(data),
      headers: { Authorization: this.auth, "Content-Type": "application/x-www-form-urlencoded" },
    });
    if (response.status === 404 && path === "/VerificationCheck") return {};
    if (response.status === 429 || response.status >= 500) throw new ProviderUnavailable();
    if (response.status === 400) return {};
    if (!response.ok) throw new ProviderUnavailable();
    return jsonOf(response);
  }

  async start(number: string): Promise<string> {
    const result = await this.post("/Verifications", { To: number, Channel: "sms" });
    if (result.status !== "pending" || !result.sid) throw new ProviderUnavailable();
    return result.sid;
  }

  async verify(sid: string, code: string): Promise<string | null> {
    const result = await this.post("/VerificationCheck", { VerificationSid: sid, Code: code });
    return result.status === "approved" ? result.to ?? null : null;
  }
}

export class DisabledOtp implements Otp {
  async start(): Promise<string> { throw new ProviderUnavailable(); }
  async verify(): Promise<string | null> { throw new ProviderUnavailable(); }
}

interface ServiceAccount { client_email: string; private_key: string; token_uri?: string }

/** OAuth 2.0 konta usługi (JWT RS256) dla Play Developer API i FCM; token w pamięci obiektu. */
export class GoogleAuth {
  private token: { value: string; expires: number } | null = null;
  private readonly account: ServiceAccount;

  constructor(json: string, private readonly scope: string) {
    const parsed = JSON.parse(json) as ServiceAccount;
    if (!parsed.client_email || !parsed.private_key) throw new Error("Invalid service account");
    this.account = parsed;
  }

  async header(): Promise<string> {
    const now = Math.floor(Date.now() / 1000);
    if (this.token && this.token.expires - 60 > now) return `Bearer ${this.token.value}`;
    const tokenUri = this.account.token_uri ?? "https://oauth2.googleapis.com/token";
    const encode = (value: unknown) => btoa(JSON.stringify(value)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
    const unsigned = `${encode({ alg: "RS256", typ: "JWT" })}.${encode({ iss: this.account.client_email, scope: this.scope, aud: tokenUri, iat: now, exp: now + 3600 })}`;
    const pem = this.account.private_key.replace(/-----[^-]+-----/g, "").replace(/\s+/g, "");
    const der = Uint8Array.from(atob(pem), (c) => c.charCodeAt(0));
    let signature: ArrayBuffer;
    try {
      const key = await crypto.subtle.importKey("pkcs8", der, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["sign"]);
      signature = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, new TextEncoder().encode(unsigned));
    } catch {
      throw new ProviderUnavailable();
    }
    const jwt = `${unsigned}.${btoa(String.fromCharCode(...new Uint8Array(signature))).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "")}`;
    const response = await request(tokenUri, {
      method: "POST", headers: { "Content-Type": "application/x-www-form-urlencoded" },
      body: new URLSearchParams({ grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer", assertion: jwt }),
    });
    if (!response.ok) throw new ProviderUnavailable();
    const result = await jsonOf(response);
    if (typeof result.access_token !== "string") throw new ProviderUnavailable();
    this.token = { value: result.access_token, expires: now + Number(result.expires_in ?? 3600) };
    return `Bearer ${this.token.value}`;
  }
}

/** Minimalny klient HTTP; w trybie testowym podmieniany na atrapę z /__test/play. */
export interface PlayHttp {
  get(url: string): Promise<{ status: number; body: Record<string, any> }>;
  post(url: string): Promise<{ status: number }>;
}

export class GoogleHttp implements PlayHttp {
  constructor(private readonly auth: GoogleAuth) {}
  async get(url: string) {
    const response = await request(url, { headers: { Authorization: await this.auth.header() } });
    return { status: response.status, body: response.ok ? await jsonOf(response) : {} };
  }
  async post(url: string) {
    const response = await request(url, { method: "POST", headers: { Authorization: await this.auth.header(), "Content-Type": "application/json" }, body: "{}" });
    return { status: response.status };
  }
}

/** Weryfikacja jednorazowego zakupu jak GooglePlay pilota: stan, ilość, konsumpcja, potwierdzenie. */
export class GooglePlay implements Play {
  private readonly url: string;
  private queue: Promise<unknown> = Promise.resolve();

  constructor(pkg: string, readonly product: string, private readonly http: PlayHttp) {
    this.url = `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/${pkg}`;
  }

  private async get(token: string): Promise<Record<string, any>> {
    const response = await this.http.get(`${this.url}/purchases/productsv2/tokens/${token}`);
    if ([400, 404, 410].includes(response.status)) return {};
    if (response.status < 200 || response.status >= 300) throw new ProviderUnavailable();
    return response.body;
  }

  private state(purchase: Record<string, any>): "active" | "pending" | "invalid" {
    const state = purchase.purchaseStateContext?.purchaseState;
    const items = purchase.productLineItem ?? [];
    if (items.length !== 1 || items[0]?.productId !== this.product) return "invalid";
    if (state === "PENDING") return "pending";
    const offer = items[0].productOfferDetails ?? {};
    if (state !== "PURCHASED" || offer.consumptionState !== "CONSUMPTION_STATE_YET_TO_BE_CONSUMED" || offer.quantity !== 1
      || offer.refundableQuantity !== 1 || "rentOfferDetails" in offer) return "invalid";
    return "active";
  }

  private async verified(token: string): Promise<"active" | "pending" | "invalid"> {
    const purchase = await this.get(token);
    const state = this.state(purchase);
    if (state !== "active") return state;
    if (purchase.acknowledgementState !== "ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED") {
      const response = await this.http.post(`${this.url}/purchases/products/${this.product}/tokens/${token}:acknowledge`);
      if ([400, 404, 409, 410].includes(response.status)) {
        const current = await this.get(token);
        if (this.state(current) !== "active") return "invalid";
        if (current.acknowledgementState !== "ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED") throw new ProviderUnavailable();
      } else if (response.status < 200 || response.status >= 300) {
        throw new ProviderUnavailable();
      }
    }
    return "active";
  }

  verify(token: string): Promise<"active" | "pending" | "invalid"> {
    // Jedna weryfikacja naraz, jak blokada w pilocie: potwierdzenie nie biegnie równolegle dla tego samego tokenu.
    const next = this.queue.then(() => this.verified(token), () => this.verified(token));
    this.queue = next.catch(() => undefined);
    return next.catch((error) => { throw error instanceof ProviderUnavailable ? error : new ProviderUnavailable(); });
  }
}

/** FCM HTTP v1: tylko niejawny identyfikator zdarzenia, priorytet normalny, kolaps i TTL 1 h. */
export class FirebasePush implements Push {
  private readonly url: string;

  constructor(project: string, private readonly auth: GoogleAuth) {
    if (!/^[a-z][a-z0-9-]{4,62}$/.test(project)) throw new Error("Invalid Firebase project");
    this.url = `https://fcm.googleapis.com/v1/projects/${project}/messages:send`;
  }

  async send(token: string, data: Record<string, string>): Promise<boolean> {
    const response = await request(this.url, {
      method: "POST",
      headers: { Authorization: await this.auth.header(), "Content-Type": "application/json" },
      body: JSON.stringify({ message: { token, data, android: { priority: "normal", collapse_key: "chatra-hd-sync", ttl: "3600s" } } }),
    });
    if (response.status === 404) {
      const details: any[] = (await jsonOf(response)).error?.details ?? [];
      if (details.some((item) => item?.errorCode === "UNREGISTERED")) return false;
    }
    if (response.status !== 200) throw new ProviderUnavailable();
    return true;
  }
}
