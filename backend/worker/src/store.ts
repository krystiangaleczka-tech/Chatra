import { DurableObject } from "cloudflare:workers";
import { createHash as nodeHash } from "node:crypto";
import {
  canonicalPublicKey, decryptNumber, encryptNumber, equalBytes, equalText, hexToBytes, hmacHex, randomHex, sha, tokenUrlsafe, verifyEcdsa,
} from "./crypto";
import { binary, empty, errorResponse, json, Problem, ProviderUnavailable } from "./http";
import { DisabledOtp, FirebasePush, GoogleAuth, GoogleHttp, GooglePlay, Otp, Play, PlayHttp, Push, TwilioVerify } from "./providers";
import { Check, DIGEST, intParam, manifest, Manifest, parseJson, PHONE } from "./validate";

export interface Env {
  HD: DurableObjectNamespace<HdStore>;
  CHATRA_SECRET_HEX: string;
  CHATRA_JURISDICTION?: string;
  CHATRA_TWILIO_SERVICE?: string;
  CHATRA_TWILIO_KEY?: string;
  CHATRA_TWILIO_SECRET?: string;
  CHATRA_PLAY_PRODUCT?: string;
  CHATRA_PLAY_SERVICE_ACCOUNT?: string;
  CHATRA_FIREBASE_PROJECT?: string;
  CHATRA_FCM_SERVICE_ACCOUNT?: string;
  CHATRA_ADMIN_TOKEN?: string;
  CHATRA_TEST_MODE?: string;
}

const CHUNK = 256 * 1024;
const MIB = 1024 * 1024;
const DAY = 86_400;
const SIGNED_WINDOW = 120;
const encoder = new TextEncoder();

/** Ten sam schemat co storage.py pilota (z kolumnami dodanymi migracjami CH050–CH054). */
const SCHEMA = [
  `CREATE TABLE IF NOT EXISTS installations (id TEXT PRIMARY KEY, public_key BLOB UNIQUE NOT NULL, phone TEXT UNIQUE NOT NULL,
    discoverable INTEGER NOT NULL DEFAULT 0, verified_until INTEGER NOT NULL, phone_cipher BLOB)`,
  `CREATE TABLE IF NOT EXISTS sessions (token TEXT PRIMARY KEY, installation TEXT NOT NULL REFERENCES installations(id) ON DELETE CASCADE, expires INTEGER NOT NULL)`,
  `CREATE INDEX IF NOT EXISTS session_installation ON sessions(installation)`,
  `CREATE TABLE IF NOT EXISTS nonces (scope TEXT NOT NULL, nonce TEXT NOT NULL, expires INTEGER NOT NULL, PRIMARY KEY (scope, nonce))`,
  `CREATE TABLE IF NOT EXISTS limits (bucket TEXT NOT NULL, window INTEGER NOT NULL, count INTEGER NOT NULL, expires INTEGER NOT NULL, PRIMARY KEY (bucket, window))`,
  `CREATE TABLE IF NOT EXISTS challenges (id TEXT PRIMARY KEY, public_key BLOB NOT NULL, phone TEXT NOT NULL, provider TEXT UNIQUE,
    expires INTEGER NOT NULL, attempts INTEGER NOT NULL DEFAULT 0, checking INTEGER NOT NULL DEFAULT 0)`,
  `CREATE INDEX IF NOT EXISTS challenge_phone ON challenges(phone, expires)`,
  `CREATE TABLE IF NOT EXISTS discovery (installation TEXT NOT NULL REFERENCES installations(id) ON DELETE CASCADE,
    target TEXT NOT NULL, expires INTEGER NOT NULL, PRIMARY KEY (installation, target))`,
  `CREATE TABLE IF NOT EXISTS transfers (id TEXT PRIMARY KEY, owner TEXT NOT NULL REFERENCES installations(id) ON DELETE CASCADE,
    request_key TEXT NOT NULL, fingerprint TEXT NOT NULL, target TEXT NOT NULL REFERENCES installations(id) ON DELETE CASCADE,
    state TEXT NOT NULL, expires INTEGER NOT NULL, size INTEGER NOT NULL, delivery TEXT NOT NULL DEFAULT 'hd',
    created INTEGER NOT NULL DEFAULT 0, UNIQUE (owner, request_key))`,
  `CREATE INDEX IF NOT EXISTS transfer_expiry ON transfers(expires)`,
  `CREATE TABLE IF NOT EXISTS files (transfer TEXT NOT NULL REFERENCES transfers(id) ON DELETE CASCADE, position INTEGER NOT NULL,
    mime TEXT NOT NULL, variant TEXT NOT NULL, size INTEGER NOT NULL, digest TEXT NOT NULL, offset INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (transfer, position))`,
  `CREATE TABLE IF NOT EXISTS chunks (transfer TEXT NOT NULL, position INTEGER NOT NULL, offset INTEGER NOT NULL, digest TEXT NOT NULL,
    data BLOB NOT NULL, PRIMARY KEY (transfer, position, offset),
    FOREIGN KEY (transfer, position) REFERENCES files(transfer, position) ON DELETE CASCADE)`,
  `CREATE TABLE IF NOT EXISTS draft_envelopes (id TEXT PRIMARY KEY, transfer TEXT UNIQUE NOT NULL REFERENCES transfers(id) ON DELETE CASCADE)`,
  `CREATE TABLE IF NOT EXISTS transfer_keys (owner TEXT NOT NULL REFERENCES installations(id) ON DELETE CASCADE, request_key TEXT NOT NULL,
    expires INTEGER NOT NULL, PRIMARY KEY (owner, request_key))`,
  `CREATE TABLE IF NOT EXISTS mailbox_events (sequence INTEGER PRIMARY KEY AUTOINCREMENT,
    recipient TEXT NOT NULL REFERENCES installations(id) ON DELETE CASCADE, envelope TEXT NOT NULL, kind TEXT NOT NULL,
    created INTEGER NOT NULL, expires INTEGER NOT NULL, push_after INTEGER NOT NULL, push_attempts INTEGER NOT NULL DEFAULT 0,
    pushed INTEGER NOT NULL DEFAULT 0, UNIQUE(recipient, envelope, kind))`,
  `CREATE INDEX IF NOT EXISTS mailbox_page ON mailbox_events(recipient, sequence)`,
  `CREATE TABLE IF NOT EXISTS download_receipts (envelope TEXT PRIMARY KEY REFERENCES draft_envelopes(id) ON DELETE CASCADE,
    installation TEXT NOT NULL REFERENCES installations(id) ON DELETE CASCADE, downloaded INTEGER NOT NULL)`,
  `CREATE TABLE IF NOT EXISTS push_tokens (installation TEXT PRIMARY KEY REFERENCES installations(id) ON DELETE CASCADE,
    token TEXT NOT NULL, updated INTEGER NOT NULL)`,
  `CREATE TABLE IF NOT EXISTS shares (id TEXT PRIMARY KEY, transfer TEXT NOT NULL REFERENCES transfers(id) ON DELETE CASCADE,
    owner TEXT NOT NULL REFERENCES installations(id) ON DELETE CASCADE, request_key TEXT NOT NULL, secret_hash TEXT NOT NULL,
    expires INTEGER NOT NULL, revoked INTEGER NOT NULL DEFAULT 0, UNIQUE(owner, request_key))`,
  `CREATE TABLE IF NOT EXISTS audit_totals (day INTEGER NOT NULL, kind TEXT NOT NULL, count INTEGER NOT NULL, PRIMARY KEY(day, kind))`,
  `CREATE TABLE IF NOT EXISTS mailbox_floor (id INTEGER PRIMARY KEY CHECK(id=1), sequence INTEGER NOT NULL)`,
  `INSERT OR IGNORE INTO mailbox_floor VALUES (1, 0)`,
  // Tylko tryb testowy: atrapa OTP (kod 123456) przetrwa restart obiektu.
  `CREATE TABLE IF NOT EXISTS test_otp (sid TEXT PRIMARY KEY, number TEXT NOT NULL)`,
];

const TABLES = ["installations", "sessions", "nonces", "limits", "challenges", "discovery", "transfers", "files", "chunks", "draft_envelopes",
  "transfer_keys", "mailbox_events", "download_receipts", "push_tokens", "shares", "audit_totals", "test_otp"];

type Row = Record<string, SqlStorageValue>;
const bytes = (value: SqlStorageValue): Uint8Array => new Uint8Array(value as ArrayBuffer);
const blob = (value: Uint8Array): ArrayBuffer => value.slice().buffer as ArrayBuffer;
const num = (value: SqlStorageValue): number => Number(value);
const str = (value: SqlStorageValue): string => String(value);

/** Kontekst żądania: surowe bajty, czas i adres źródła (CF-Connecting-IP przekazany przez Worker). */
interface Call { request: Request; url: URL; body: Uint8Array; now: number; source: string }

export class HdStore extends DurableObject<Env> {
  private readonly sql: SqlStorage;
  private readonly secret: Uint8Array;
  private otp: Otp;
  private play: Play | null;
  private push: Push | null;
  private testPlay: { status: number; ackStatus: number; item: Record<string, any>; gets: string[]; acks: string[] } | null = null;

  constructor(ctx: DurableObjectState, env: Env) {
    super(ctx, env);
    this.sql = ctx.storage.sql;
    this.secret = hexToBytes(env.CHATRA_SECRET_HEX ?? "");
    if (this.secret.length < 32) throw new Error("Service secret must be at least 32 bytes");
    for (const statement of SCHEMA) this.sql.exec(statement);
    const test = env.CHATRA_TEST_MODE === "1";
    this.otp = test ? this.testOtp() : env.CHATRA_TWILIO_SERVICE
      ? new TwilioVerify(env.CHATRA_TWILIO_SERVICE, env.CHATRA_TWILIO_KEY ?? "", env.CHATRA_TWILIO_SECRET ?? "") : new DisabledOtp();
    const product = env.CHATRA_PLAY_PRODUCT;
    if (test && product) {
      const http: PlayHttp = {
        get: async (url) => { const s = this.testPlay!; s.gets.push(url); return { status: s.status, body: s.item }; },
        post: async (url) => { const s = this.testPlay!; s.acks.push(url); return { status: s.ackStatus }; },
      };
      this.play = new GooglePlay("app.chatra", product, http);
    } else if (product && env.CHATRA_PLAY_SERVICE_ACCOUNT) {
      this.play = new GooglePlay("app.chatra", product, new GoogleHttp(new GoogleAuth(env.CHATRA_PLAY_SERVICE_ACCOUNT, "https://www.googleapis.com/auth/androidpublisher")));
    } else this.play = null;
    this.push = env.CHATRA_FIREBASE_PROJECT && env.CHATRA_FCM_SERVICE_ACCOUNT
      ? new FirebasePush(env.CHATRA_FIREBASE_PROJECT, new GoogleAuth(env.CHATRA_FCM_SERVICE_ACCOUNT, "https://www.googleapis.com/auth/firebase.messaging")) : null;
  }

  // --- SQL ---------------------------------------------------------------------------------------

  private one(query: string, ...args: SqlStorageValue[]): Row | null {
    return (this.sql.exec(query, ...args).toArray()[0] as Row | undefined) ?? null;
  }
  private all(query: string, ...args: SqlStorageValue[]): Row[] {
    return this.sql.exec(query, ...args).toArray() as Row[];
  }
  private value(query: string, ...args: SqlStorageValue[]): SqlStorageValue {
    const row = Array.from(this.sql.exec(query, ...args).raw())[0];
    return row ? row[0] : null;
  }
  private run(query: string, ...args: SqlStorageValue[]): void {
    this.sql.exec(query, ...args).toArray();
  }
  private tx<T>(fn: () => T): T {
    return this.ctx.storage.transactionSync(fn);
  }

  private tag(namespace: string, value: string): string {
    return hmacHex(this.secret, `${namespace}\n${value}`);
  }

  private event(recipient: string, envelope: string, kind: string, now: number): void {
    this.run(`INSERT OR IGNORE INTO mailbox_events(recipient,envelope,kind,created,expires,push_after) VALUES (?,?,?,?,?,?)`,
      recipient, envelope, kind, now, now + 30 * DAY, now);
  }

  private audit(now: number, kind: string, count = 1): void {
    this.run(`INSERT INTO audit_totals VALUES (?,?,?) ON CONFLICT(day,kind) DO UPDATE SET count=count+excluded.count`, Math.floor(now / DAY), kind, count);
  }

  private revokeEvents(transfer: Row, now: number): void {
    const envelope = this.one("SELECT id FROM draft_envelopes WHERE transfer=?", transfer.id);
    if (envelope && transfer.delivery === "hd") {
      for (const recipient of new Set([str(transfer.owner), str(transfer.target)])) this.event(recipient, str(envelope.id), "revoked", now);
    }
  }

  private revokeInstallationTransfers(installation: string, now: number): void {
    for (const transfer of this.all("SELECT * FROM transfers WHERE owner=? OR target=?", installation, installation)) this.revokeEvents(transfer, now);
  }

  // --- Sprzątanie, zdrowie i bariera odtworzenia -------------------------------------------------

  cleanup(now: number): void {
    const columns: Record<string, string> = {
      sessions: "expires", nonces: "expires", limits: "expires", challenges: "expires", discovery: "expires",
      transfers: "expires", installations: "verified_until", transfer_keys: "expires",
    };
    this.tx(() => {
      const expired = this.all("SELECT * FROM transfers WHERE expires<=?", now);
      for (const row of expired) this.revokeEvents(row, now);
      for (const installation of this.all("SELECT id FROM installations WHERE verified_until<=?", now)) this.revokeInstallationTransfers(str(installation.id), now);
      if (expired.length) this.audit(now, "expired_transfers", expired.length);
      const floor = this.value("SELECT max(sequence) FROM mailbox_events WHERE expires<=?", now);
      if (floor !== null) this.run("UPDATE mailbox_floor SET sequence=max(sequence,?) WHERE id=1", floor);
      this.run("DELETE FROM mailbox_events WHERE expires<=?", now);
      this.run("DELETE FROM audit_totals WHERE day<?", Math.floor(now / DAY) - 30);
      for (const [table, column] of Object.entries(columns)) this.run(`DELETE FROM ${table} WHERE ${column} <= ?`, now);
    });
  }

  /** Te same liczniki co health.py; bez numerów, ID i tokenów. */
  health(now: number) {
    const delayedPushes = num(this.value("SELECT count(*) FROM mailbox_events WHERE pushed=0 AND push_attempts>=6 AND expires>?", now));
    const rateLimitsToday = num(this.value("SELECT coalesce(sum(count),0) FROM audit_totals WHERE kind='rate_limited' AND day=?", Math.floor(now / DAY)));
    const overdueCleanup = num(this.value("SELECT count(*) FROM transfers WHERE expires<?", now - 600));
    const storedBytes = num(this.value("SELECT coalesce(sum(length(data)),0) FROM chunks"));
    return { delayedPushes, rateLimitsToday, overdueCleanup, storedBytes,
      alert: Boolean(delayedPushes || overdueCleanup || rateLimitsToday >= 100 || storedBytes >= 1800 * MIB) };
  }

  /** restore.py: po odtworzeniu kopii (PITR) usuwa wiązania, sesje i dane HD; wymagana nowa aktywacja. */
  restoreBarrier(now: number): void {
    this.tx(() => {
      this.run("DELETE FROM installations");
      for (const table of ["sessions", "challenges", "nonces", "discovery", "push_tokens"]) this.run(`DELETE FROM ${table}`);
      this.audit(now, "restore_invalidated");
    });
  }

  async scheduled(now: number): Promise<void> {
    this.cleanup(now);
    const report = this.health(now);
    if (report.alert) console.error(JSON.stringify({ chatra: "health_alert", ...report }));
    else console.log(JSON.stringify({ chatra: "health", ...report }));
    await this.schedulePush();
  }

  // --- Push przez alarm Durable Object (zamiast pętli co 5 s) ----------------------------------

  private async schedulePush(delayMs = 1_000): Promise<void> {
    if (!this.push) return;
    const pending = this.value("SELECT count(*) FROM mailbox_events e JOIN push_tokens p ON p.installation=e.recipient WHERE e.pushed=0");
    if (!num(pending)) return;
    const current = await this.ctx.storage.getAlarm();
    if (current === null || current > Date.now() + delayMs) await this.ctx.storage.setAlarm(Date.now() + delayMs);
  }

  async alarm(): Promise<void> {
    if (!this.push) return;
    const now = Math.floor(Date.now() / 1000);
    await this.dispatchPush(this.push, now);
    const next = this.value("SELECT min(push_after) FROM mailbox_events e JOIN push_tokens p ON p.installation=e.recipient WHERE e.pushed=0 AND e.expires>?", now);
    if (next !== null) await this.ctx.storage.setAlarm(Math.max(Date.now() + 1_000, num(next) * 1000));
  }

  async dispatchPush(provider: Push, now: number): Promise<void> {
    const rows = this.all(`SELECT e.sequence,e.recipient,e.push_attempts,p.token FROM mailbox_events e
      JOIN push_tokens p ON p.installation=e.recipient JOIN installations i ON i.id=e.recipient
      WHERE e.pushed=0 AND e.push_after<=? AND e.expires>? AND i.verified_until>? ORDER BY e.sequence LIMIT 20`, now, now, now);
    for (const row of rows) {
      // Ponowienie może powtórzyć sygnał. Klient zawsze synchronizuje uwierzytelnioną skrzynkę.
      let accepted: boolean;
      try {
        accepted = await provider.send(str(row.token), { event: this.tag("push-event", String(row.sequence)).slice(0, 32) });
      } catch (error) {
        if (!(error instanceof ProviderUnavailable)) throw error;
        this.tx(() => {
          this.run("UPDATE mailbox_events SET push_attempts=push_attempts+1,push_after=? WHERE sequence=?",
            now + Math.min(300, 5 * 2 ** Math.min(6, num(row.push_attempts))), row.sequence);
          this.audit(now, "push_failures");
        });
        continue;
      }
      this.tx(() => {
        if (accepted === false) {
          this.run("DELETE FROM push_tokens WHERE installation=? AND token=?", row.recipient, row.token);
          this.audit(now, "push_tokens_expired");
        } else this.run("UPDATE mailbox_events SET pushed=1 WHERE sequence=?", row.sequence);
      });
    }
  }

  // --- Podpis, limity i sesje --------------------------------------------------------------------

  private async verifyProof(call: Call, rawKey: Uint8Array, credential: string): Promise<void> {
    const headers = call.request.headers;
    const timestamp = headers.get("X-Chatra-Time") ?? "";
    const nonce = headers.get("X-Chatra-Nonce") ?? "";
    const signature = headers.get("X-Chatra-Signature") ?? "";
    if (!/^[0-9]{1,12}$/.test(timestamp) || Math.abs(call.now - Number(timestamp)) > SIGNED_WINDOW || !/^[0-9a-f]{32}$/.test(nonce)) {
      throw new Problem(401, "invalid_proof");
    }
    const target = call.url.pathname + call.url.search;
    if (!/^[\x20-\x7e]*$/.test(target)) throw new Problem(401, "invalid_proof");
    const message = ["CHATRA-HD-1", call.request.method, target, sha(call.body), timestamp, nonce, sha(credential),
      headers.get("Idempotency-Key") ?? "", headers.get("Upload-Offset") ?? "", headers.get("X-Chunk-SHA256") ?? ""].join("\n");
    if (!/^[\x00-\x7f]*$/.test(message) || !await verifyEcdsa(rawKey, signature, encoder.encode(message))) throw new Problem(401, "invalid_proof");
    const inserted = this.tx(() => this.all("INSERT OR IGNORE INTO nonces VALUES (?,?,?) RETURNING nonce", sha(rawKey), nonce, Number(timestamp) + SIGNED_WINDOW + 1).length);
    if (!inserted) throw new Problem(401, "replayed_request");
  }

  private limit(now: number, ...buckets: [string, number, number][]): void {
    let retry = 0;
    this.tx(() => {
      for (const [name, period, maximum] of buckets) {
        const window = Math.floor(now / period);
        const expiry = (window + 1) * period;
        const count = num(this.value(`INSERT INTO limits VALUES (?,?,1,?) ON CONFLICT(bucket, window) DO UPDATE SET count=min(count+1, ?) RETURNING count`,
          this.tag("limit", name), window, expiry, maximum + 1));
        if (count > maximum) retry = Math.max(retry, expiry - now);
      }
      if (retry) this.audit(now, "rate_limited");
    });
    if (retry) throw new Problem(429, "rate_limited", retry);
  }

  private installation(id: string, now: number): Row {
    const row = this.one("SELECT * FROM installations WHERE id=? AND verified_until>?", id, now);
    if (!row) throw new Problem(401, "binding_required");
    return row;
  }

  private async auth(call: Call): Promise<string> {
    const header = call.request.headers.get("Authorization") ?? "";
    if (!/^Bearer [A-Za-z0-9_-]{43}$/.test(header)) throw new Problem(401, "session_required");
    const token = header.slice("Bearer ".length);
    const row = this.one(`SELECT i.id, i.public_key FROM installations i JOIN sessions s ON s.installation=i.id
      WHERE s.token=? AND s.expires>? AND i.verified_until>?`, this.tag("session", token), call.now, call.now);
    if (!row) throw new Problem(401, "session_expired");
    await this.verifyProof(call, bytes(row.public_key), token);
    this.limit(call.now, [`api:${row.id}`, 60, 1000]);
    return str(row.id);
  }

  private opaque(value: string): string {
    if (!/^[0-9a-f]{32}$/.test(value)) throw new Problem(404, "not_found");
    return value;
  }

  private number(installation: Row): Promise<string> {
    const value = installation.phone_cipher;
    if (value === null || value === undefined) return Promise.reject(new Problem(409, "sender_reverification_required"));
    return decryptNumber(this.tag("key", "routing-address"), bytes(value), str(installation.id)).then((number) => {
      if (number === null) throw new Problem(409, "sender_reverification_required");
      return number;
    });
  }

  // --- Weryfikacja numeru ------------------------------------------------------------------------

  private async challenge(call: Call, payload: { number: string; publicKey: string }) {
    this.limit(call.now, [`otp-pre:${call.source}`, 3600, 20], ["otp-pre-global", 3600, 500]);
    const key = await canonicalPublicKey(payload.publicKey);
    await this.verifyProof(call, key, "");
    const phone = this.tag("phone", payload.number);
    this.limit(call.now, [`otp:${phone}`, DAY, 5], ["otp-global", 3600, 100]);
    const challenge = randomHex(16);
    const expiry = call.now + 600;
    this.tx(() => {
      const active = this.value("SELECT max(expires) FROM challenges WHERE phone=? AND expires>?", phone, call.now);
      if (active !== null) throw new Problem(429, "challenge_already_started", num(active) - call.now);
      this.run("INSERT INTO challenges(id, public_key, phone, expires) VALUES (?,?,?,?)", challenge, blob(key), phone, expiry);
    });
    const sid = await this.otp.start(payload.number);
    this.tx(() => this.run("UPDATE challenges SET provider=? WHERE id=?", sid, challenge));
    return { challengeId: challenge, expiresAt: expiry };
  }

  private async verifyNumber(call: Call, challenge: string, code: string) {
    this.opaque(challenge);
    this.limit(call.now, [`otp-check:${call.source}`, 600, 40]);
    const row = this.one("SELECT * FROM challenges WHERE id=? AND expires>?", challenge, call.now);
    if (!row || row.provider === null) throw new Problem(401, "invalid_code");
    await this.verifyProof(call, bytes(row.public_key), challenge);
    const changed = this.tx(() => this.all(`UPDATE challenges SET attempts=attempts+1, checking=1
      WHERE id=? AND checking=0 AND attempts<5 AND expires>? RETURNING id`, challenge, call.now).length);
    if (!changed) throw new Problem(401, "invalid_code");
    try {
      const number = await this.otp.verify(str(row.provider), code);
      const now = call.now;
      if (!number || !equalText(this.tag("phone", number), str(row.phone)) || now >= num(row.expires)) throw new Problem(401, "invalid_code");
      const key = bytes(row.public_key);
      const old = this.one("SELECT id, public_key, verified_until FROM installations WHERE phone=?", row.phone);
      const keepsOld = old !== null && equalBytes(bytes(old.public_key), key) && num(old.verified_until) > now;
      const installation = keepsOld ? str(old!.id) : challenge;
      // AES-GCM jest asynchroniczny, więc szyfrogram powstaje przed transakcją dla wybranego ID.
      const cipher = await encryptNumber(this.tag("key", "routing-address"), number, installation);
      this.tx(() => {
        const current = this.one("SELECT id, public_key, verified_until FROM installations WHERE phone=?", row.phone);
        const still = current !== null && equalBytes(bytes(current.public_key), key) && num(current.verified_until) > now;
        if (still !== keepsOld || (keepsOld && str(current!.id) !== installation)) throw new Problem(409, "binding_changed");
        if (keepsOld) {
          this.run("UPDATE installations SET verified_until=? WHERE id=?", now + 90 * DAY, installation);
        } else {
          for (const previous of this.all("SELECT id FROM installations WHERE phone=? OR public_key=?", row.phone, blob(key))) {
            this.revokeInstallationTransfers(str(previous.id), now);
          }
          this.run("DELETE FROM discovery WHERE target IN (SELECT phone FROM installations WHERE phone=? OR public_key=?)", row.phone, blob(key));
          this.run("DELETE FROM installations WHERE phone=? OR public_key=?", row.phone, blob(key));
          this.run("INSERT INTO installations(id,public_key,phone,discoverable,verified_until) VALUES (?,?,?,0,?)", installation, blob(key), row.phone, now + 90 * DAY);
        }
        this.run("UPDATE installations SET phone_cipher=? WHERE id=?", blob(cipher), installation);
        this.run("UPDATE challenges SET attempts=5, checking=0 WHERE id=?", challenge);
      });
      return { installationId: installation, verifiedUntil: now + 90 * DAY };
    } finally {
      this.tx(() => this.run("UPDATE challenges SET checking=0 WHERE id=?", challenge));
    }
  }

  private async session(call: Call, installation: string) {
    this.opaque(installation);
    this.limit(call.now, [`sessions:${call.source}`, 60, 100]);
    const key = bytes(this.installation(installation, call.now).public_key);
    await this.verifyProof(call, key, installation);
    const token = tokenUrlsafe(32);
    const expires = this.tx(() => {
      const current = this.installation(installation, call.now);
      const until = Math.min(call.now + 900, num(current.verified_until));
      this.run("DELETE FROM sessions WHERE installation=?", installation);
      this.run("INSERT INTO sessions VALUES (?,?,?)", this.tag("session", token), installation, until);
      return until;
    });
    return { token, expiresAt: expires };
  }

  // --- Odkrywanie --------------------------------------------------------------------------------

  private setDiscovery(owner: string, now: number, enabled: boolean): void {
    this.tx(() => {
      this.installation(owner, now);
      this.run("UPDATE installations SET discoverable=? WHERE id=?", enabled ? 1 : 0, owner);
      if (!enabled) this.run("DELETE FROM discovery WHERE installation=?", owner);
    });
  }

  private target(sender: Row, phone: string, now: number): Row | null {
    if (!num(sender.discoverable) || sender.phone === phone) return null;
    return this.one(`SELECT i.id FROM installations i JOIN discovery d ON d.installation=i.id AND d.target=?
      JOIN discovery s ON s.installation=? AND s.target=i.phone
      WHERE i.phone=? AND i.discoverable=1 AND i.verified_until>? AND d.expires>? AND s.expires>?`,
      sender.phone, sender.id, phone, now, now, now);
  }

  private lookup(owner: string, now: number, number: string): boolean {
    this.limit(now, [`lookup:${owner}`, 3600, 12], [`lookup-day:${owner}`, DAY, 30]);
    const phone = this.tag("phone", number);
    return this.tx(() => {
      const sender = this.installation(owner, now);
      if (!num(sender.discoverable) || sender.phone === phone) return false;
      this.run(`INSERT INTO discovery VALUES (?,?,?) ON CONFLICT(installation,target) DO UPDATE SET expires=excluded.expires`, owner, phone, now + 7 * DAY);
      return this.target(sender, phone, now) !== null;
    });
  }

  private detach(owner: string, now: number): void {
    this.tx(() => {
      const row = this.installation(owner, now);
      this.revokeInstallationTransfers(owner, now);
      this.run("DELETE FROM discovery WHERE target=?", row.phone);
      this.run("DELETE FROM installations WHERE id=?", owner);
    });
  }

  // --- Transfery ---------------------------------------------------------------------------------

  private owned(owner: string, transfer: string, now: number): Row {
    this.opaque(transfer);
    this.installation(owner, now);
    const row = this.one("SELECT * FROM transfers WHERE id=? AND owner=?", transfer, owner);
    if (!row) throw new Problem(404, "not_found");
    if (num(row.expires) <= now) throw new Problem(410, "transfer_expired");
    return row;
  }

  private transferResult(row: Row) {
    const files = this.all("SELECT position, size, offset FROM files WHERE transfer=? ORDER BY position", row.id);
    const envelope = this.one("SELECT id FROM draft_envelopes WHERE transfer=?", row.id);
    return { transferId: row.id, state: row.state, expiresAt: row.expires, files, envelopeId: envelope ? envelope.id : null };
  }

  private checkRequestKey(owner: string, key: string, now: number, allowUsed = false): void {
    const used = this.one("SELECT expires FROM transfer_keys WHERE owner=? AND request_key=?", owner, key);
    if (used && num(used.expires) > now) {
      if (allowUsed) return;
      throw new Problem(410, "transfer_expired");
    }
    this.run("DELETE FROM transfer_keys WHERE owner=? AND expires<=?", owner, now);
    if (num(this.value("SELECT count(*) FROM transfer_keys WHERE owner=?", owner)) >= 256) throw new Problem(429, "transfer_request_limit", 3600);
  }

  private createTransfer(owner: string, now: number, key: string, value: Manifest) {
    this.opaque(key);
    const size = value.files.reduce((sum, file) => sum + file.size, 0);
    if (size > 50 * MIB) throw new Problem(413, "transfer_too_large");
    const canonical = value.delivery === "hd" ? { recipient: value.recipient, files: value.files } : value;
    const digest = sha(JSON.stringify(canonical, Object.keys({ delivery: 0, files: 0, mime: 0, recipient: 0, sha256: 0, size: 0, variant: 0 })));
    return this.tx(() => {
      const sender = this.installation(owner, now);
      const existing = this.one("SELECT * FROM transfers WHERE owner=? AND request_key=?", owner, key);
      if (existing) {
        if (existing.fingerprint !== digest) throw new Problem(409, "idempotency_conflict");
        return this.transferResult(this.owned(owner, str(existing.id), now));
      }
      this.checkRequestKey(owner, key, now);
      const target = value.delivery === "hd" ? this.target(sender, this.tag("phone", value.recipient!), now) : sender;
      if (!target) throw new Problem(409, "recipient_unavailable");
      const used = this.one("SELECT coalesce(sum(size), 0) AS size, count(*) AS count FROM transfers WHERE owner=? AND expires>?", owner, now)!;
      const global = this.one("SELECT coalesce(sum(size), 0) AS size, count(*) AS count FROM transfers WHERE expires>?", now)!;
      if (num(used.size) + size > 100 * MIB || num(used.count) >= 16 || num(global.size) + size > 2048 * MIB || num(global.count) >= 4096) {
        throw new Problem(429, "storage_quota", 3600);
      }
      const transfer = randomHex(16);
      this.run(`INSERT INTO transfers(id,owner,request_key,fingerprint,target,state,expires,size,delivery,created)
        VALUES (?,?,?,?,?,'uploading',?,?,?,?)`, transfer, owner, key, digest, target.id, now + DAY, size, value.delivery, now);
      this.run("INSERT INTO transfer_keys VALUES (?,?,?)", owner, key, now + 30 * DAY);
      value.files.forEach((file, index) => this.run("INSERT INTO files VALUES (?,?,?,?,?,?,0)", transfer, index, file.mime, file.variant, file.size, file.sha256));
      return this.transferResult(this.owned(owner, transfer, now));
    });
  }

  private ticket(owner: string, transfer: string, position: number, now: number) {
    const row = this.owned(owner, transfer, now);
    const file = this.one("SELECT offset FROM files WHERE transfer=? AND position=?", transfer, position);
    if (!file || row.state !== "uploading") throw new Problem(409, "transfer_not_uploading");
    const expiry = Math.min(num(row.expires), now + 300);
    const ticket = this.tag("upload", `${owner}/${transfer}/${position}/${expiry}`);
    return { path: `/v1/transfers/${transfer}/files/${position}/chunks?expires=${expiry}&ticket=${ticket}`,
      offset: file.offset, chunkSize: CHUNK, expiresAt: expiry };
  }

  private upload(owner: string, transfer: string, position: number, now: number, expiry: number, ticket: string, offset: number, digest: string, body: Uint8Array) {
    const expected = this.tag("upload", `${owner}/${transfer}/${position}/${expiry}`);
    if (!/^[a-f0-9]{64}$/.test(ticket) || !(now < expiry && expiry <= now + 300) || !equalText(expected, ticket)) throw new Problem(403, "invalid_upload_ticket");
    if (!body.length || body.length > CHUNK) throw new Problem(413, "invalid_chunk_size");
    if (!equalText(sha(body), digest)) throw new Problem(422, "chunk_checksum");
    return this.tx(() => {
      const row = this.owned(owner, transfer, now);
      const file = this.one("SELECT * FROM files WHERE transfer=? AND position=?", transfer, position);
      if (!file || row.state !== "uploading") throw new Problem(409, "transfer_not_uploading");
      if (offset < num(file.offset)) {
        const chunk = this.one("SELECT digest FROM chunks WHERE transfer=? AND position=? AND offset=?", transfer, position, offset);
        if (chunk && equalText(str(chunk.digest), digest)) return { offset: file.offset };
      }
      if (offset !== num(file.offset)) throw new Problem(409, "wrong_offset");
      if (body.length !== Math.min(CHUNK, num(file.size) - offset)) throw new Problem(413, "invalid_chunk_size");
      this.run("INSERT INTO chunks VALUES (?,?,?,?,?)", transfer, position, offset, digest, blob(body));
      const end = offset + body.length;
      this.run("UPDATE files SET offset=? WHERE transfer=? AND position=?", end, transfer, position);
      return { offset: end };
    });
  }

  private async finalize(owner: string, transfer: string, now: number) {
    // Numer nadawcy musi dać się odszyfrować przed publikacją koperty (sender_reverification_required).
    const preview = this.owned(owner, transfer, now);
    if (preview.state === "uploading" && preview.delivery === "hd") await this.number(this.installation(owner, now));
    let invalid = false;
    const result = this.tx(() => {
      const row = this.owned(owner, transfer, now);
      if (row.state === "finalized") return this.transferResult(row);
      if (row.state !== "uploading") throw new Problem(422, "file_checksum");
      const sender = this.installation(owner, now);
      const recipient = this.one("SELECT phone FROM installations WHERE id=? AND verified_until>?", row.target, now);
      if (row.delivery === "hd" && (!recipient || !this.target(sender, str(recipient.phone), now))) throw new Problem(409, "recipient_unavailable");
      const files = this.all("SELECT * FROM files WHERE transfer=? ORDER BY position", transfer);
      if (files.some((file) => file.size !== file.offset)) throw new Problem(409, "incomplete_transfer");
      for (const file of files) {
        const hash = createSha();
        for (const chunk of this.sql.exec("SELECT data FROM chunks WHERE transfer=? AND position=? ORDER BY offset", transfer, file.position)) {
          hash.update(bytes(chunk.data as SqlStorageValue));
        }
        if (!equalText(str(file.digest), hash.digest("hex"))) { invalid = true; break; }
      }
      if (invalid) {
        this.run("UPDATE transfers SET state='invalid', size=0 WHERE id=?", transfer);
        this.run("DELETE FROM chunks WHERE transfer=?", transfer);
        return null;
      }
      this.run("UPDATE transfers SET state='finalized', expires=? WHERE id=?", now + 7 * DAY, transfer);
      const envelope = randomHex(16);
      this.run("INSERT INTO draft_envelopes VALUES (?,?)", envelope, transfer);
      if (row.delivery === "hd") {
        this.event(str(row.target), envelope, "envelope", now);
        this.event(owner, envelope, "sent", now);
      }
      this.audit(now, "finalized");
      return this.transferResult(this.owned(owner, transfer, now));
    });
    if (result === null) throw new Problem(422, "file_checksum");
    await this.schedulePush();
    return result;
  }

  private async cancel(owner: string, transfer: string, now: number) {
    this.tx(() => {
      const row = this.owned(owner, transfer, now);
      this.revokeEvents(row, now);
      this.run("DELETE FROM transfers WHERE id=?", transfer);
      this.audit(now, "revoked");
    });
    await this.schedulePush();
  }

  private async cancelRequest(owner: string, key: string, now: number) {
    this.opaque(key);
    this.tx(() => {
      this.installation(owner, now);
      this.checkRequestKey(owner, key, now, true);
      for (const row of this.all("SELECT * FROM transfers WHERE owner=? AND request_key=?", owner, key)) this.revokeEvents(row, now);
      this.run("DELETE FROM transfers WHERE owner=? AND request_key=?", owner, key);
      this.run("INSERT OR IGNORE INTO transfer_keys VALUES (?,?,?)", owner, key, now + 30 * DAY);
    });
    await this.schedulePush();
  }

  private listTransfers(owner: string, now: number, after: string | null, limit: number) {
    if (after) this.opaque(after);
    this.installation(owner, now);
    const rows = this.all("SELECT * FROM transfers WHERE owner=? AND expires>? AND id>? ORDER BY id LIMIT ?", owner, now, after ?? "", limit + 1);
    return { items: rows.slice(0, limit).map((row) => this.transferResult(row)), nextCursor: rows.length > limit ? rows[limit - 1].id : null };
  }

  // --- Skrzynka, pobieranie i receipt ------------------------------------------------------------

  private async envelope(owner: string, envelope: string, now: number) {
    this.opaque(envelope);
    this.installation(owner, now);
    const row = this.one(`SELECT t.*, e.id AS envelope FROM transfers t JOIN draft_envelopes e ON e.transfer=t.id
      WHERE e.id=? AND (t.owner=? OR t.target=?) AND t.delivery='hd' AND t.state='finalized' AND t.expires>?`, envelope, owner, owner, now);
    if (!row) throw new Problem(404, "not_found");
    const sender = this.installation(str(row.owner), now);
    const target = this.installation(str(row.target), now);
    const files = this.all("SELECT position,mime,variant,size,digest AS sha256 FROM files WHERE transfer=? ORDER BY position", row.id);
    const receipt = this.one("SELECT downloaded FROM download_receipts WHERE envelope=?", envelope);
    return {
      id: envelope, transferId: row.id, sender: await this.number(sender), recipient: await this.number(target),
      incoming: row.target === owner, createdAt: num(row.created) || num(row.expires) - 7 * DAY, expiresAt: row.expires,
      files, downloadedAt: receipt ? receipt.downloaded : null,
    };
  }

  private inbox(owner: string, now: number, cursor: string | null, limit: number) {
    let sequence = 0;
    if (cursor) {
      const parts = cursor.split(".");
      if (parts.length !== 2 || !/^[0-9]{1,18}$/.test(parts[0])) throw new Problem(400, "invalid_cursor");
      sequence = Number(parts[0]);
      if (!equalText(this.tag("cursor", `${owner}/${sequence}`), parts[1])) throw new Problem(400, "invalid_cursor");
    }
    this.installation(owner, now);
    const floor = num(this.value("SELECT sequence FROM mailbox_floor WHERE id=1"));
    if (cursor && sequence < floor) throw new Problem(409, "cursor_expired");
    const rows = this.all(`SELECT sequence,envelope,kind FROM mailbox_events WHERE recipient=? AND sequence>? AND expires>? ORDER BY sequence LIMIT ?`,
      owner, sequence, now, limit + 1);
    const page = rows.slice(0, limit);
    const next = page.length ? num(page[page.length - 1].sequence) : Math.max(sequence, floor);
    return { items: page, cursor: `${next}.${this.tag("cursor", `${owner}/${next}`)}`, hasMore: rows.length > limit };
  }

  private fileChunk(transfer: string, position: number, offset: number): Uint8Array {
    if (!(position >= 0 && position < 5) || !(offset >= 0 && offset < 25 * MIB) || offset % CHUNK) throw new Problem(400, "invalid_offset");
    const row = this.one("SELECT data FROM chunks WHERE transfer=? AND position=? AND offset=?", transfer, position, offset);
    if (!row) throw new Problem(404, "not_found");
    return bytes(row.data);
  }

  private downloadChunk(owner: string, envelope: string, position: number, offset: number, now: number): Uint8Array {
    this.opaque(envelope);
    this.limit(now, [`download:${owner}`, 3600, 4096]);
    this.installation(owner, now);
    const row = this.one(`SELECT t.id FROM transfers t JOIN draft_envelopes e ON e.transfer=t.id
      WHERE e.id=? AND t.target=? AND t.state='finalized' AND t.delivery='hd' AND t.expires>?`, envelope, owner, now);
    if (!row) throw new Problem(404, "not_found");
    return this.fileChunk(str(row.id), position, offset);
  }

  private async receipt(owner: string, envelope: string, now: number, hashes: string[]) {
    this.opaque(envelope);
    const result = this.tx(() => {
      this.installation(owner, now);
      const row = this.one(`SELECT t.* FROM transfers t JOIN draft_envelopes e ON e.transfer=t.id
        WHERE e.id=? AND t.target=? AND t.delivery='hd' AND t.state='finalized' AND t.expires>?`, envelope, owner, now);
      if (!row) throw new Problem(404, "not_found");
      const expected = this.all("SELECT digest FROM files WHERE transfer=? ORDER BY position", row.id).map((r) => str(r.digest));
      if (expected.length !== hashes.length || expected.some((digest, i) => digest !== hashes[i])) throw new Problem(422, "file_checksum");
      this.run("INSERT OR IGNORE INTO download_receipts VALUES (?,?,?)", envelope, owner, now);
      this.event(str(row.owner), envelope, "downloaded", now);
      return { downloadedAt: this.value("SELECT downloaded FROM download_receipts WHERE envelope=?", envelope) };
    });
    await this.schedulePush();
    return result;
  }

  private async registerPush(owner: string, now: number, token: string) {
    this.tx(() => {
      this.installation(owner, now);
      this.run("INSERT INTO push_tokens VALUES (?,?,?) ON CONFLICT(installation) DO UPDATE SET token=excluded.token,updated=excluded.updated", owner, token, now);
    });
    await this.schedulePush();
  }

  // --- Linki -------------------------------------------------------------------------------------

  private shareResult(row: Row) {
    const secret = this.tag("share-secret", str(row.id));
    return { id: row.id, path: `/r/#${row.id}.${secret}`, expiresAt: row.expires };
  }

  private createShare(owner: string, transfer: string, now: number, key: string, consent: boolean, ttl: number) {
    this.opaque(key);
    if (consent !== true) throw new Problem(400, "link_consent_required");
    return this.tx(() => {
      const row = this.owned(owner, transfer, now);
      if (row.state !== "finalized" || row.delivery !== "link") throw new Problem(409, "link_transfer_required");
      const previous = this.one("SELECT * FROM shares WHERE owner=? AND request_key=?", owner, key);
      if (previous) {
        if (previous.transfer !== transfer) throw new Problem(409, "idempotency_conflict");
        if (num(previous.revoked) || num(previous.expires) <= now) throw new Problem(410, "share_unavailable");
        return this.shareResult(previous);
      }
      if (num(this.value("SELECT count(*) FROM shares WHERE transfer=?", transfer)) >= 3) throw new Problem(429, "share_limit", 3600);
      const ident = randomHex(16);
      const token = `${ident}.${this.tag("share-secret", ident)}`;
      const expiry = Math.min(num(row.expires), now + ttl);
      this.run("INSERT INTO shares VALUES (?,?,?,?,?,?,0)", ident, transfer, owner, key, this.tag("share", token), expiry);
      this.audit(now, "links_created");
      return this.shareResult(this.one("SELECT * FROM shares WHERE id=?", ident)!);
    });
  }

  private revokeShare(owner: string, share: string, now: number): void {
    this.opaque(share);
    this.tx(() => {
      this.installation(owner, now);
      if (!this.all("UPDATE shares SET revoked=1 WHERE id=? AND owner=? RETURNING id", share, owner).length) throw new Problem(404, "not_found");
      this.audit(now, "links_revoked");
    });
  }

  private publicShare(token: string, now: number): Row {
    if (!/^[0-9a-f]{32}\.[0-9a-f]{64}$/.test(token)) throw new Problem(410, "share_unavailable");
    const ident = token.split(".")[0];
    const row = this.one(`SELECT s.* FROM shares s JOIN transfers t ON t.id=s.transfer JOIN installations i ON i.id=t.owner
      WHERE s.id=? AND s.revoked=0 AND s.expires>? AND t.expires>? AND t.state='finalized' AND i.verified_until>?`, ident, now, now, now);
    if (!row || !equalText(str(row.secret_hash), this.tag("share", token))) throw new Problem(410, "share_unavailable");
    return row;
  }

  // --- Router ------------------------------------------------------------------------------------

  async fetch(request: Request): Promise<Response> {
    try {
      return await this.route(request);
    } catch (error) {
      if (error instanceof Problem) return errorResponse(error.status, error.code, error.retry);
      if (error instanceof ProviderUnavailable) return errorResponse(503, "provider_unavailable", 30);
      console.error(JSON.stringify({ chatra: "unhandled", name: error instanceof Error ? error.name : "unknown" }));
      return errorResponse(503, "storage_unavailable", 10);
    }
  }

  private async route(request: Request): Promise<Response> {
    const url = new URL(request.url);
    const test = this.env.CHATRA_TEST_MODE === "1";
    const clock = test ? request.headers.get("X-Test-Clock") : null;
    const now = clock && /^[0-9]{1,12}$/.test(clock) ? Number(clock) : Math.floor(Date.now() / 1000);
    const body = new Uint8Array(await request.arrayBuffer());
    const call: Call = { request, url, body, now, source: request.headers.get("X-Chatra-Client") || "unknown" };
    const method = request.method;
    const path = url.pathname;
    const query = url.searchParams;
    const match = (pattern: RegExp) => pattern.exec(path);
    let m: RegExpExecArray | null;

    if (test && path.startsWith("/__test/")) return this.testRoute(path, body, now);

    if (path === "/v1/number-challenges" && method === "POST") {
      const check = new Check();
      const payload = check.object(parseJson(body), ["number", "publicKey"]);
      const number = check.string(payload.number, { pattern: PHONE });
      const publicKey = check.string(payload.publicKey, { min: 100, max: 160 });
      check.done();
      return json(await this.challenge(call, { number, publicKey }), 201);
    }
    if ((m = match(/^\/v1\/number-challenges\/([^/]+)\/verification$/)) && method === "POST") {
      const check = new Check();
      const code = check.string(check.object(parseJson(body), ["code"]).code, { pattern: /^[0-9]{4,10}$/ });
      check.done();
      return json(await this.verifyNumber(call, m[1], code));
    }
    if ((m = match(/^\/v1\/installations\/([^/]+)\/sessions$/)) && method === "POST") return json(await this.session(call, m[1]));
    if (path === "/v1/billing/google-play/verify" && method === "POST") {
      const check = new Check();
      const payload = check.object(parseJson(body), ["productId", "token"]);
      const productId = check.string(payload.productId, { pattern: /^[a-z0-9_.]{1,100}$/ });
      const token = check.string(payload.token, { pattern: /^[A-Za-z0-9._~=-]{1,2048}$/ });
      check.done();
      this.limit(now, [`play:${call.source}`, 60, 30], ["play-global", 60, 120]);
      if (!this.play) throw new Problem(503, "billing_unavailable");
      if (productId !== this.play.product) return json({ state: "invalid" });
      return json({ state: await this.play.verify(token) });
    }
    if (path === "/v1/public-shares/resolve" && method === "POST") {
      const check = new Check();
      const token = check.string(check.object(parseJson(body), ["token"]).token, { min: 1, max: 128 });
      check.done();
      this.limit(now, [`public-resolve:${call.source}`, 60, 60]);
      const row = this.publicShare(token, now);
      return json({ expiresAt: row.expires, files: this.all("SELECT position,size,mime,digest AS sha256 FROM files WHERE transfer=? ORDER BY position", row.transfer) });
    }
    if (path === "/v1/public-shares/chunk" && method === "POST") {
      const check = new Check();
      const payload = check.object(parseJson(body), ["token", "position", "offset"]);
      const token = check.string(payload.token, { min: 1, max: 128 });
      const position = check.integer(payload.position, { ge: 0, le: 4 });
      const offset = check.integer(payload.offset, { ge: 0 });
      check.done();
      this.limit(now, [`public-download:${call.source}`, 3600, 4096]);
      const row = this.publicShare(token, now);
      return binary(this.fileChunk(str(row.transfer), position, offset));
    }

    // Wszystkie pozostałe trasy wymagają sesji i podpisu (zależność Owner w FastAPI).
    const routes: [string, RegExp][] = [
      ["DELETE", /^\/v1\/binding$/], ["PUT", /^\/v1\/discovery$/], ["POST", /^\/v1\/capabilities\/lookup$/],
      ["POST", /^\/v1\/transfers$/], ["GET", /^\/v1\/transfers$/], ["DELETE", /^\/v1\/transfer-requests\/([^/]+)$/],
      ["GET", /^\/v1\/transfers\/([^/]+)$/], ["POST", /^\/v1\/transfers\/([^/]+)\/files\/([^/]+)\/ticket$/],
      ["PUT", /^\/v1\/transfers\/([^/]+)\/files\/([^/]+)\/chunks$/], ["POST", /^\/v1\/transfers\/([^/]+)\/finalize$/],
      ["DELETE", /^\/v1\/transfers\/([^/]+)$/], ["GET", /^\/v1\/inbox$/], ["GET", /^\/v1\/envelopes\/([^/]+)$/],
      ["GET", /^\/v1\/envelopes\/([^/]+)\/files\/([^/]+)\/chunks$/], ["POST", /^\/v1\/envelopes\/([^/]+)\/receipt$/],
      ["PUT", /^\/v1\/push-registration$/], ["POST", /^\/v1\/transfers\/([^/]+)\/shares$/], ["DELETE", /^\/v1\/shares\/([^/]+)$/],
    ];
    const found = routes.find(([verb, pattern]) => verb === method && pattern.test(path));
    if (!found) {
      if (routes.some(([, pattern]) => pattern.test(path)) || /^\/v1\/(number-challenges|installations|billing|public-shares)/.test(path)) {
        return errorResponse(405, "http_error");
      }
      return errorResponse(404, "not_found");
    }
    const owner = await this.auth(call);
    const [, pattern] = found;
    const params = pattern.exec(path)!.slice(1);
    const intPath = (value: string) => intParam(value, { required: true });

    switch (`${method} ${pattern.source}`) {
      case `DELETE ${routes[0][1].source}`:
        await this.detachAndSchedule(owner, now);
        return empty();
      case `PUT ${routes[1][1].source}`: {
        const check = new Check();
        const enabled = check.boolean(check.object(parseJson(body), ["enabled"]).enabled);
        check.done();
        this.setDiscovery(owner, now, enabled);
        return empty();
      }
      case `POST ${routes[2][1].source}`: {
        const check = new Check();
        const number = check.string(check.object(parseJson(body), ["number"]).number, { pattern: PHONE });
        check.done();
        return json({ available: this.lookup(owner, now, number) });
      }
      case `POST ${routes[3][1].source}`: {
        const key = request.headers.get("Idempotency-Key");
        const value = manifest(parseJson(body));
        if (key === null) throw new Problem(400, "invalid_request");
        return json(this.createTransfer(owner, now, key, value), 201);
      }
      case `GET ${routes[4][1].source}`:
        return json(this.listTransfers(owner, now, query.get("cursor"), intParam(query.get("limit"), { ge: 1, le: 20, fallback: 10 })));
      case `DELETE ${routes[5][1].source}`:
        await this.cancelRequest(owner, params[0], now);
        return empty();
      case `GET ${routes[6][1].source}`:
        return json(this.transferResult(this.owned(owner, params[0], now)));
      case `POST ${routes[7][1].source}`:
        return json(this.ticket(owner, params[0], intPath(params[1]), now));
      case `PUT ${routes[8][1].source}`: {
        const position = intPath(params[1]);
        const expires = intParam(query.get("expires"), { required: true });
        const ticket = query.get("ticket");
        if (ticket === null) throw new Problem(400, "invalid_request");
        if (ticket.length > 64) throw new Problem(413, "request_too_large");
        if (ticket.length < 64) throw new Problem(400, "invalid_request");
        const offset = intParam(request.headers.get("Upload-Offset"), { ge: 0, required: true });
        const checksum = request.headers.get("X-Chunk-SHA256") ?? "";
        if (!DIGEST.test(checksum)) throw new Problem(400, "invalid_request");
        return json(this.upload(owner, params[0], position, now, expires, ticket, offset, checksum, body));
      }
      case `POST ${routes[9][1].source}`:
        return json(await this.finalize(owner, params[0], now));
      case `DELETE ${routes[10][1].source}`:
        await this.cancel(owner, params[0], now);
        return empty();
      case `GET ${routes[11][1].source}`:
        return json(this.inbox(owner, now, query.get("cursor"), intParam(query.get("limit"), { ge: 1, le: 50, fallback: 20 })));
      case `GET ${routes[12][1].source}`:
        return json(await this.envelope(owner, params[0], now));
      case `GET ${routes[13][1].source}`:
        return binary(this.downloadChunk(owner, params[0], intPath(params[1]), intParam(query.get("offset"), { fallback: 0 }), now));
      case `POST ${routes[14][1].source}`: {
        const check = new Check();
        const files = check.list(check.object(parseJson(body), ["files"]).files, { min: 1, max: 5 }).map((item) => check.string(item, { pattern: DIGEST }));
        check.done();
        return json(await this.receipt(owner, params[0], now, files));
      }
      case `PUT ${routes[15][1].source}`: {
        const check = new Check();
        const token = check.string(check.object(parseJson(body), ["token"]).token, { min: 16, max: 4096 });
        check.done();
        await this.registerPush(owner, now, token);
        return empty();
      }
      case `POST ${routes[16][1].source}`: {
        const key = request.headers.get("Idempotency-Key");
        const check = new Check();
        const payload = check.object(parseJson(body), ["consent", "ttlSeconds"]);
        const consent = check.boolean(payload.consent);
        const ttl = payload.ttlSeconds === undefined ? 86400 : check.integer(payload.ttlSeconds, { ge: 60, le: 604800 });
        check.done();
        if (key === null) throw new Problem(400, "invalid_request");
        return json(this.createShare(owner, params[0], now, key, consent, ttl), 201);
      }
      case `DELETE ${routes[17][1].source}`:
        this.revokeShare(owner, params[0], now);
        return empty();
    }
    return errorResponse(404, "not_found");
  }

  private async detachAndSchedule(owner: string, now: number) {
    this.detach(owner, now);
    await this.schedulePush();
  }

  // --- Trasy testowe (CHATRA_TEST_MODE=1, wyłącznie localhost) -----------------------------------

  private testOtp(): Otp {
    return {
      start: async (number) => {
        const sid = randomHex(16);
        this.tx(() => this.run("INSERT INTO test_otp VALUES (?,?)", sid, number));
        return sid;
      },
      verify: async (sid, code) => {
        if (code !== "123456") return null;
        return this.tx(() => {
          const row = this.one("DELETE FROM test_otp WHERE sid=? RETURNING number", sid);
          return row ? str(row.number) : null;
        });
      },
    };
  }

  private async testRoute(path: string, body: Uint8Array, now: number): Promise<Response> {
    const input = body.length ? parseJson(body) as Record<string, any> : {};
    switch (path) {
      case "/__test/reset":
        this.tx(() => { for (const table of TABLES) this.run(`DELETE FROM ${table}`); this.run("UPDATE mailbox_floor SET sequence=0 WHERE id=1"); });
        this.testPlay = null;
        return json({ ok: true });
      case "/__test/cleanup":
        this.cleanup(now);
        return json({ ok: true });
      case "/__test/health":
        return json(this.health(now));
      case "/__test/restore-barrier":
        this.restoreBarrier(now);
        return json({ ok: true });
      case "/__test/sql": {
        const query = String(input.query ?? "");
        if (!/^\s*SELECT\b/i.test(query)) return errorResponse(400, "select_only");
        const rows = this.all(query, ...((input.params ?? []) as SqlStorageValue[])).map((row) => Object.fromEntries(
          Object.entries(row).map(([k, v]) => [k, v instanceof ArrayBuffer ? { hex: Array.from(new Uint8Array(v), (b) => b.toString(16).padStart(2, "0")).join("") } : v])));
        return json(rows);
      }
      case "/__test/routing-number": {
        const row = this.one("SELECT * FROM installations WHERE id=?", String(input.installation ?? ""));
        return json({ number: row ? await this.number(row).catch(() => null) : null });
      }
      case "/__test/dispatch-push": {
        const sends: { token: string; event: string }[] = [];
        const modes: string[] = input.modes ?? ["ok"];
        let call = 0;
        await this.dispatchPush({
          send: async (token, data) => {
            const mode = modes[Math.min(call++, modes.length - 1)];
            sends.push({ token, event: data.event });
            if (mode === "unavailable") throw new ProviderUnavailable();
            return mode !== "unregistered";
          },
        }, now);
        return json({ sends });
      }
      case "/__test/play":
        this.testPlay = { status: input.status ?? 200, ackStatus: input.ackStatus ?? 204, item: input.item ?? {}, gets: [], acks: [] };
        return json({ ok: true });
      case "/__test/play-log":
        return json({ gets: this.testPlay?.gets ?? [], acks: this.testPlay?.acks ?? [] });
    }
    return errorResponse(404, "not_found");
  }
}

/** node:crypto (nodejs_compat): synchroniczny skrót wewnątrz transakcji SQLite. */
function createSha() {
  return nodeHash("sha256");
}
