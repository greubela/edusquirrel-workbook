import assert from 'node:assert/strict';
import {mkdtemp, readFile, rm} from 'node:fs/promises';
import {tmpdir} from 'node:os';
import path from 'node:path';
import test from 'node:test';
import {buildCodeMirror, codeMirrorBundle, codeMirrorExports} from './build-codemirror.mjs';
const root = path.resolve(import.meta.dirname, '../..');
test('CodeMirror comes only from the vendored bundle of the locked packages, not from a module CDN', async t => {
  const facade = await readFile(path.join(root,'modules/core/js/src/main/scala/it/evadid/facades/CodeMirror.scala'),'utf8');
  const packages = JSON.parse(await readFile(path.join(root,'package.json'),'utf8')).devDependencies;
  assert.doesNotMatch(facade, /https:\/\//, 'the facade imports the vendored bundle');
  assert(facade.includes(`"${path.relative(path.join(root, 'resources'), codeMirrorBundle).split(path.sep).join('/')}"`),
    'the facade imports the vendored bundle as a resource');
  for (const name of Object.keys(codeMirrorExports)) assert(packages[name], `${name} is a locked dependency`);
  const scratch = await mkdtemp(path.join(tmpdir(), 'edusquirrel-codemirror-'));
  t.after(() => rm(scratch, {recursive: true, force: true}));
  const rebuilt = await readFile(await buildCodeMirror(path.join(scratch, 'codemirror.mjs')), 'utf8');
  assert((await readFile(codeMirrorBundle, 'utf8')).replaceAll('\r\n', '\n') === rebuilt,
    'the vendored bundle is current: after changing CodeMirror versions, run node tools/dev/build-codemirror.mjs');
});
