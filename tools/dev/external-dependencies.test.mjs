import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import test from 'node:test';
import {codeMirrorExports} from './build-codemirror.mjs';
const root = path.resolve(import.meta.dirname, '../..');
test('CodeMirror comes only from the bundle of locked packages, not from a module CDN', async () => {
  const facade = await readFile(path.join(root,'modules/core/js/src/main/scala/it/evadid/facades/CodeMirror.scala'),'utf8');
  const packages = JSON.parse(await readFile(path.join(root,'package.json'),'utf8')).devDependencies;
  assert.doesNotMatch(facade, /https:\/\//, 'the facade imports the local bundle');
  for (const name of Object.keys(codeMirrorExports)) assert(packages[name], `${name} is a locked dependency`);
});
