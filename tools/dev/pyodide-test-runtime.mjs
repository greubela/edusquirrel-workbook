import fs from 'node:fs/promises';
import path from 'node:path';

const installed = path.resolve(import.meta.dirname, '../../node_modules/pyodide');
const {version} = JSON.parse(await fs.readFile(path.join(installed, 'package.json'), 'utf8'));

// The CDN folder the Pyodide facade loads from; the installed npm package (package.json pins the same version) stands
// in for it, so a facade and package of different versions fail these tests.
export const pyodideRoot = `https://cdn.jsdelivr.net/pyodide/v${version}/full/`;

const contentTypes = {'.wasm': 'application/wasm', '.js': 'text/javascript', '.mjs': 'text/javascript', '.json': 'application/json'};

/** Answers a request below `pyodideRoot` with the installed package's file; returns undefined for other requests. */
export async function fulfillPyodide(route) {
  const url = new URL(route.request().url());
  if (!url.href.startsWith(pyodideRoot)) return undefined;
  const name = path.basename(url.pathname);
  return route.fulfill({body: await fs.readFile(path.join(installed, name)),
    contentType: contentTypes[path.extname(name)] || 'application/octet-stream',
    headers: {'access-control-allow-origin': '*'}});
}
