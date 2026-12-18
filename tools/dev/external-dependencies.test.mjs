import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import test from 'node:test';
const root = path.resolve(import.meta.dirname, '../..');
test('CodeMirror comes only from the vendored bundle in the program resources, not from a module CDN or a build', async () => {
  const facade = await readFile(path.join(root,'modules/core/js/src/main/scala/it/evadid/facades/CodeMirror.scala'),'utf8');
  const bundle = await readFile(path.join(root,'resources/programs/20261211CodeMirror/codemirror.js'),'utf8');
  assert.doesNotMatch(facade, /https:\/\//, 'the facade imports the vendored bundle');
  assert(facade.includes('"programs/20261211CodeMirror/codemirror.js"'), 'the facade imports the vendored bundle as a resource');
  // Plain static servers (Python's http.server on Windows) send .mjs as text/plain, which module scripts refuse.
  assert.doesNotMatch(facade, /\.mjs"/, 'the vendored module ends in .js, which every static server sends as JavaScript');
  assert.match(bundle, /^\/\*[\s\S]*MIT License[\s\S]*?\*\//, 'the bundle starts with its packages and their licence');
  const scripts = JSON.parse(await readFile(path.join(root,'package.json'),'utf8')).scripts;
  assert(!Object.values(scripts).some(script => /codemirror/i.test(script)), 'no npm script builds CodeMirror');
});
