import { Problem } from "./http";

export const MIB = 1024 * 1024;
export const PHONE = /^\+[1-9][0-9]{7,14}$/;
export const DIGEST = /^[0-9a-f]{64}$/;

/**
 * Walidacja zgodna z modelami pydantic pilota (strict, extra=forbid). Przekroczenie górnej granicy
 * (le, max_length) daje 413 request_too_large, każda inna niezgodność 400 invalid_request.
 */
export class Check {
  private bad = false;
  private oversize = false;

  fail(oversize = false): void {
    this.bad = true;
    if (oversize) this.oversize = true;
  }

  object(value: unknown, keys: string[]): Record<string, unknown> {
    if (typeof value !== "object" || value === null || Array.isArray(value)) { this.fail(); return {}; }
    for (const key of Object.keys(value)) if (!keys.includes(key)) this.fail();
    return value as Record<string, unknown>;
  }

  string(value: unknown, rule: { min?: number; max?: number; pattern?: RegExp } = {}): string {
    if (typeof value !== "string") { this.fail(); return ""; }
    if (rule.max !== undefined && value.length > rule.max) this.fail(true);
    if (rule.min !== undefined && value.length < rule.min) this.fail();
    if (rule.pattern && !rule.pattern.test(value)) this.fail();
    return value;
  }

  integer(value: unknown, rule: { gt?: number; ge?: number; le?: number } = {}): number {
    if (typeof value !== "number" || !Number.isInteger(value)) { this.fail(); return 0; }
    if (rule.le !== undefined && value > rule.le) this.fail(true);
    if (rule.ge !== undefined && value < rule.ge) this.fail();
    if (rule.gt !== undefined && value <= rule.gt) this.fail();
    return value;
  }

  boolean(value: unknown): boolean {
    if (typeof value !== "boolean") { this.fail(); return false; }
    return value;
  }

  list(value: unknown, rule: { min: number; max: number }): unknown[] {
    if (!Array.isArray(value)) { this.fail(); return []; }
    if (value.length > rule.max) this.fail(true);
    if (value.length < rule.min) this.fail();
    return value;
  }

  literal<T extends string>(value: unknown, options: readonly T[]): T {
    if (typeof value !== "string" || !options.includes(value as T)) { this.fail(); return options[0]; }
    return value as T;
  }

  done(): void {
    if (this.bad) throw new Problem(this.oversize ? 413 : 400, this.oversize ? "request_too_large" : "invalid_request");
  }
}

export function parseJson(body: Uint8Array): unknown {
  try {
    return JSON.parse(new TextDecoder("utf-8", { fatal: true, ignoreBOM: false }).decode(body));
  } catch {
    throw new Problem(400, "invalid_request");
  }
}

/** Liczba całkowita z zapytania, nagłówka lub ścieżki. Bardzo duże wartości zostają duże (odrzuca je logika zakresów). */
export function intParam(value: string | null, rule: { ge?: number; le?: number; required?: boolean; fallback?: number } = {}): number {
  if (value === null || value === "") {
    if (rule.required || rule.fallback === undefined) throw new Problem(400, "invalid_request");
    return rule.fallback;
  }
  if (!/^[+-]?[0-9]+$/.test(value)) throw new Problem(400, "invalid_request");
  const parsed = Number(value);
  if (rule.le !== undefined && parsed > rule.le) throw new Problem(413, "request_too_large");
  if (rule.ge !== undefined && parsed < rule.ge) throw new Problem(400, "invalid_request");
  return parsed;
}

export interface FileSpec { mime: string; variant: "original" | "no_location"; size: number; sha256: string }
export interface Manifest { recipient: string | null; files: FileSpec[]; delivery: "hd" | "link" }

export function manifest(value: unknown): Manifest {
  const check = new Check();
  const body = check.object(value, ["recipient", "files", "delivery"]);
  const recipient = body.recipient === undefined || body.recipient === null ? null : check.string(body.recipient, { pattern: PHONE });
  const files = check.list(body.files, { min: 1, max: 5 }).map((item) => {
    const file = check.object(item, ["mime", "variant", "size", "sha256"]);
    return {
      mime: check.string(file.mime, { pattern: /^(image|video)\/[a-z0-9][a-z0-9.+-]{0,61}$/ }),
      variant: check.literal(file.variant, ["original", "no_location"] as const),
      size: check.integer(file.size, { gt: 0, le: 25 * MIB }),
      sha256: check.string(file.sha256, { pattern: DIGEST }),
    };
  });
  const delivery = body.delivery === undefined ? "hd" : check.literal(body.delivery, ["hd", "link"] as const);
  check.done();
  if (delivery === "hd" && recipient === null) throw new Problem(400, "invalid_request");
  if (delivery === "link" && recipient !== null) throw new Problem(400, "invalid_request");
  return { recipient, files, delivery };
}
