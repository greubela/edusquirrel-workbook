import fs from 'node:fs/promises';
import path from 'node:path';
import {codeMirrorBundle} from './build-codemirror.mjs';

const resource = '/' + path.relative(path.resolve(import.meta.dirname, '../..'), codeMirrorBundle).split(path.sep).join('/');

// Serves the client's vendored CodeMirror bundle as JavaScript, which the fixtures' static routes do not do for .mjs;
// `gate` delays it, `fail` refuses it.
export async function routeCodeMirrorBundle(page, {gate, fail = false, onRequest = () => {}} = {}) {
  await page.route(url => url.pathname.endsWith(resource), async route => {
    onRequest();
    if (gate) await gate;
    if (fail) return route.fulfill({status:503, body:'Unavailable'});
    return route.fulfill({contentType:'text/javascript', body:await fs.readFile(codeMirrorBundle)});
  });
}
