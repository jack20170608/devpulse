import { cp, readdir, rm } from "node:fs/promises";
import path from "node:path";
import { fileURLToPath } from "node:url";

const projectRoot = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const outDir = path.join(projectRoot, "out");
const staticDir = path.resolve(
  projectRoot,
  "..",
  "devpulse-server",
  "src",
  "main",
  "resources",
  "static",
);

// Only these names are owned by the Next.js export. Legacy dashboard/workbench
// assets in the same directory stay untouched.
const generatedNames = [
  "_next",
  "_not-found",
  "_not-found.html",
  "_not-found.txt",
  "__next.__PAGE__.txt",
  "__next._tree.txt",
  "404.html",
  "index.html",
  "index.txt",
  "icon.svg",
  "devpulse-logo.svg",
  "previews",
];

for (const name of generatedNames) {
  await rm(path.join(staticDir, name), { recursive: true, force: true });
}

for (const entry of await readdir(outDir, { withFileTypes: true })) {
  await cp(path.join(outDir, entry.name), path.join(staticDir, entry.name), {
    recursive: true,
  });
}

console.log(`Exported Next.js workbench to ${staticDir}`);
