// Live check of the engine in Node, signed out: search, info, and short downloads.
// Usage: node test/smoke.mjs <out-dir> [videoId]
import fs from "node:fs";
import path from "node:path";
import { createEngine } from "../src/engine.js";

const out = process.argv[2];
const videoId = process.argv[3] || "jNQXAC9IVRw";
if (!out) throw new Error("usage: node test/smoke.mjs <out-dir> [videoId]");
fs.mkdirSync(out, { recursive: true });

const engine = createEngine({
  fetch: (url, init) => fetch(url, init),
  openSink: (name) => {
    const fd = fs.openSync(path.join(out, name), "w");
    return { write: (chunk) => void fs.writeSync(fd, chunk), close: () => fs.closeSync(fd) };
  },
  removeFile: (name) => fs.rmSync(path.join(out, name), { force: true }),
  loadCredentials: () => null,
  saveCredentials: () => {},
});

const step = async (name, task) => {
  const at = Date.now();
  const value = await task();
  console.log(`ok ${name} (${Date.now() - at} ms)`);
  return value;
};

setTimeout(() => {
  console.error("timed out");
  process.exit(1);
}, 60000).unref();

const [results, info] = await Promise.all([
  step("search", () => engine.search("faded alan walker")),
  step("info", () => engine.getInfo(videoId)),
]);
console.log(results.length, "results, first:", results[0]);
console.log(JSON.stringify(info));
const files = await Promise.all([
  step("m4a", () => engine.download({ jobId: "t1", videoId, kind: "m4a" })),
  step("opus", () => engine.download({ jobId: "t2", videoId, kind: "opus" })),
  step("video", () => engine.download({ jobId: "t3", videoId, kind: "video", quality: "360p" })),
]);
for (const f of files) {
  const sizes = [f.audioFile, f.videoFile].filter(Boolean).map((n) => `${n}=${fs.statSync(path.join(out, n)).size}`);
  console.log(sizes.join(" "), f.audioMime, f.videoMime, f.quality, "|", f.title, "|", f.author);
}
process.exit(0);
