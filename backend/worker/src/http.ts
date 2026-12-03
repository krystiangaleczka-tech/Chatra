/** Błędy API w tym samym kształcie co pilot FastAPI: {code, correlationId, retryAfter?}. */
export class Problem extends Error {
  constructor(readonly status: number, readonly code: string, readonly retry?: number) {
    super(code);
  }
}

export class ProviderUnavailable extends Error {}

export function errorResponse(status: number, code: string, retry?: number): Response {
  const body: Record<string, unknown> = { code, correlationId: crypto.randomUUID().replace(/-/g, "") };
  const headers: Record<string, string> = { "Content-Type": "application/json", "Cache-Control": "no-store" };
  if (retry) {
    body.retryAfter = retry;
    headers["Retry-After"] = String(retry);
  }
  return new Response(JSON.stringify(body), { status, headers });
}

export function json(value: unknown, status = 200): Response {
  return new Response(JSON.stringify(value), { status, headers: { "Content-Type": "application/json", "Cache-Control": "no-store" } });
}

export function empty(): Response {
  return new Response(null, { status: 204, headers: { "Cache-Control": "no-store" } });
}

export function binary(data: Uint8Array): Response {
  return new Response(data, {
    headers: {
      "Content-Type": "application/octet-stream", "Cache-Control": "no-store", "X-Content-Type-Options": "nosniff",
      "Content-Disposition": "attachment", "Referrer-Policy": "no-referrer",
    },
  });
}

export const PUBLIC_HEADERS: Record<string, string> = {
  "Cache-Control": "no-store", "Referrer-Policy": "no-referrer", "X-Robots-Tag": "noindex, nofollow, noarchive",
  "X-Content-Type-Options": "nosniff",
  "Content-Security-Policy": "default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; base-uri 'none'; frame-ancestors 'none'; form-action 'none'",
};
