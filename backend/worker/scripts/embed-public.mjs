// Osadza stronę odbioru linku (backend/public) w Workerze; ten sam HTML/JS/CSS co w pilocie FastAPI.
import { readFileSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const here = dirname(fileURLToPath(import.meta.url));
const source = join(here, "..", "..", "public");
const files = { "/r/": ["index.html", "text/html"], "/r/app.js": ["app.js", "application/javascript"], "/r/style.css": ["style.css", "text/css"] };
const entries = Object.entries(files).map(([path, [name, type]]) =>
  `  ${JSON.stringify(path)}: { type: ${JSON.stringify(type)}, body: ${JSON.stringify(readFileSync(join(source, name), "utf8"))} },`);
writeFileSync(join(here, "..", "src", "public.generated.ts"),
  `// Wygenerowane przez scripts/embed-public.mjs z backend/public. Nie edytuj ręcznie.\nexport const PUBLIC_FILES: Record<string, { type: string; body: string }> = {\n${entries.join("\n")}\n};\n`);
