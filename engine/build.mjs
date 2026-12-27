// Bundles the engine into the app's assets. Run `npm run build` after changing src/.
import { build } from "esbuild";

await build({
  entryPoints: ["src/webview.js"],
  outfile: "../app/src/main/assets/engine/engine.js",
  bundle: true,
  minify: true,
  format: "iife",
  platform: "browser",
  target: "chrome100",
  legalComments: "eof",
  logLevel: "info",
});
