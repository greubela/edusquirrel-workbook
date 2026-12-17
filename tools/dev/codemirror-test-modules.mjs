import fs from 'node:fs/promises';
import path from 'node:path';

const resource = '/resources/programs/20261211CodeMirror/codemirror.js';
const codeMirrorBundle = path.resolve(import.meta.dirname, '../..' + resource);

// Serves the client's vendored CodeMirror bundle as JavaScript; `gate` delays it.
export async function routeCodeMirrorBundle(page, {gate, onRequest = () => {}} = {}) {
  await page.route(url => url.pathname.endsWith(resource), async route => {
    onRequest();
    if (gate) await gate;
    return route.fulfill({contentType:'text/javascript', body:await fs.readFile(codeMirrorBundle)});
  });
}
