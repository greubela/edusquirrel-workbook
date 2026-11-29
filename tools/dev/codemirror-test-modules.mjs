import fs from 'node:fs/promises';
import {codeMirrorBundle} from './build-codemirror.mjs';

// Serves the client's CodeMirror bundle (built by tools/dev/build-codemirror.mjs); `gate` delays it, `fail` refuses it.
export async function routeCodeMirrorBundle(page, {gate, fail = false, onRequest = () => {}} = {}) {
  await page.route(url => url.pathname.endsWith('/artifacts/newest/codemirror.mjs'), async route => {
    onRequest();
    if (gate) await gate;
    if (fail) return route.fulfill({status:503, body:'Unavailable'});
    return route.fulfill({contentType:'text/javascript', body:await fs.readFile(codeMirrorBundle)});
  });
}
