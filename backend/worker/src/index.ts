import { PUBLIC_HEADERS, errorResponse } from "./http";
import { PUBLIC_FILES } from "./public.generated";
import { Env, HdStore } from "./store";

export { HdStore };

const CHUNK = 256 * 1024;

/** Jeden obiekt = jedna baza SQLite pilota; jurysdykcja UE, gdy skonfigurowana. */
function store(env: Env): DurableObjectStub<HdStore> {
  const namespace = env.CHATRA_JURISDICTION ? env.HD.jurisdiction(env.CHATRA_JURISDICTION as DurableObjectJurisdiction) : env.HD;
  return namespace.get(namespace.idFromName("chatra-hd"));
}

function isLocal(url: URL): boolean {
  return url.hostname === "localhost" || url.hostname === "127.0.0.1" || url.hostname === "[::1]";
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);
    if (env.CHATRA_TEST_MODE === "1" && !isLocal(url)) return errorResponse(403, "test_mode_forbidden");
    if (request.method === "GET") {
      const page = PUBLIC_FILES[url.pathname];
      if (page) return new Response(page.body, { headers: { "Content-Type": page.type, ...PUBLIC_HEADERS } });
    }
    if (!url.pathname.startsWith("/v1/") && !(env.CHATRA_TEST_MODE === "1" && url.pathname.startsWith("/__test/"))) {
      if (url.pathname === "/__admin/restore-barrier" && request.method === "POST") return restoreBarrier(request, env);
      return errorResponse(404, "not_found");
    }
    // Limit ciała jak BoundRequest pilota: porcja uploadu 256 KiB, reszta 8 KiB. Sprawdzany przed odczytem całości.
    const chunkRequest = request.method === "PUT" && url.pathname.endsWith("/chunks");
    const limit = chunkRequest ? CHUNK : 8192;
    const declared = Number(request.headers.get("Content-Length") ?? "0");
    if (declared > limit) return errorResponse(413, "request_too_large");
    let body: Uint8Array;
    try {
      body = await readLimited(request, limit);
    } catch {
      return errorResponse(413, "request_too_large");
    }
    const headers = new Headers(request.headers);
    headers.delete("X-Chatra-Client");
    headers.set("X-Chatra-Client", request.headers.get("CF-Connecting-IP") ?? "unknown");
    if (env.CHATRA_TEST_MODE !== "1") headers.delete("X-Test-Clock");
    const forwarded = new Request(request.url, { method: request.method, headers, body: body.length ? body : undefined });
    const response = await store(env).fetch(forwarded);
    const out = new Response(response.body, response);
    if (!out.headers.has("Cache-Control")) out.headers.set("Cache-Control", "no-store");
    return out;
  },

  async scheduled(_event: ScheduledController, env: Env, ctx: ExecutionContext): Promise<void> {
    ctx.waitUntil(store(env).scheduled(Math.floor(Date.now() / 1000)));
  },
} satisfies ExportedHandler<Env>;

async function readLimited(request: Request, limit: number): Promise<Uint8Array> {
  if (!request.body) return new Uint8Array();
  const reader = request.body.getReader();
  const parts: Uint8Array[] = [];
  let size = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    size += value.length;
    if (size > limit) { await reader.cancel(); throw new Error("too_large"); }
    parts.push(value);
  }
  const out = new Uint8Array(size);
  let offset = 0;
  for (const part of parts) { out.set(part, offset); offset += part.length; }
  return out;
}

/** Bariera po odtworzeniu kopii (PITR): wymaga sekretu CHATRA_ADMIN_TOKEN; bez niego trasa nie istnieje. */
async function restoreBarrier(request: Request, env: Env): Promise<Response> {
  const token = env.CHATRA_ADMIN_TOKEN;
  const header = request.headers.get("Authorization") ?? "";
  if (!token || token.length < 32 || header !== `Bearer ${token}`) return errorResponse(404, "not_found");
  await store(env).restoreBarrier(Math.floor(Date.now() / 1000));
  return new Response(null, { status: 204 });
}
