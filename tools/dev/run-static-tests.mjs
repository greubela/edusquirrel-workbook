import {readdir} from 'node:fs/promises';
import {spawnSync} from 'node:child_process';

// A test that needs a browser is named *.browser.test.mjs; run-workbook-browser-tests.mjs runs those.
const files = (await readdir(new URL('.', import.meta.url)))
  .filter(name => name.endsWith('.test.mjs') && !name.endsWith('.browser.test.mjs'))
  .sort().map(name => `tools/dev/${name}`);
// Node 22 exposes isolation under its experimental name; Node 24 retains this alias.
const result = spawnSync(process.execPath, ['--test', '--experimental-test-isolation=none', ...files], {stdio: 'inherit'});
if (result.error) throw result.error;
process.exitCode = result.status ?? 1;
