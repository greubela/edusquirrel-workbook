import fs from 'node:fs/promises';
import path from 'node:path';

const resource = '/resources/programs/20261211CodeMirror/codemirror.mjs';
const codeMirrorBundle = path.resolve(import.meta.dirname, '../..' + resource);

// Serves the client's vendored CodeMirror bundle as JavaScript, which the fixtures' static routes do not do for .mjs;
// `gate` delays it.
export async function routeCodeMirrorBundle(page, {gate, onRequest = () => {}} = {}) {
  await page.route(url => url.pathname.endsWith(resource), async route => {
    onRequest();
    if (gate) await gate;
    return route.fulfill({contentType:'text/javascript', body:await fs.readFile(codeMirrorBundle)});
  });
}
