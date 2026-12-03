import {access, readFile, readdir} from 'node:fs/promises';
import {spawn} from 'node:child_process';
import path from 'node:path';
import {buildCodeMirror} from './build-codemirror.mjs';
import {chromium} from 'playwright';

const root = path.resolve(import.meta.dirname, '../..');
const suiteStarted = performance.now();
await Promise.all(['client.js', 'worker.js'].map(file => access(path.join(root, 'artifacts/newest', file)))).catch(() => {
  throw new Error('Build the current client and worker first: sbt -batch buildClientDev buildWorkerDev');
});
// Catch runner sandbox restrictions before starting the long workbook suite.
const probe = await chromium.launch({
  executablePath: process.env.CHROMIUM_PATH || chromium.executablePath(), chromiumSandbox: true
});
try { await probe.newPage(); }
finally { await probe.close(); }
console.log('Chromium sandbox startup verified.');
await buildCodeMirror();
const files = [];
const selected = process.argv.slice(2);
for (const name of (await readdir(path.join(root, 'tools/dev'))).filter(name => name.endsWith('.test.mjs')).sort()) {
  const source = await readFile(path.join(root, 'tools/dev', name), 'utf8');
  if ((name.endsWith('.browser.test.mjs') || source.includes("from 'playwright'")) &&
      (selected.length === 0 || selected.some(pattern => name.includes(pattern)))) files.push(`tools/dev/${name}`);
}
if (files.length === 0) throw new Error('No browser tests matched the selection');
const failures = [];
// Each suite owns its browser/context and uses routed fixtures or an ephemeral port.
// Three processes suit a 4-vCPU CI runner without flooding it with Chromium; WORKBOOK_TEST_CONCURRENCY overrides it.
const concurrency = Math.max(1, Number.parseInt(process.env.WORKBOOK_TEST_CONCURRENCY ?? '3', 10) || 3);
async function run(file) {
  console.log(`\n[workbook] ${file}`);
  const started = performance.now();
  const result = await new Promise(resolve => {
    const child = spawn(process.execPath, ['--test', '--experimental-test-isolation=none', file], {
      cwd: root, stdio: 'inherit', timeout: 180_000,
      env: {...process.env,
        CHROMIUM_PATH: process.env.CHROMIUM_PATH || chromium.executablePath()}
    });
    child.once('error', error => resolve({error}));
    child.once('close', (status, signal) => resolve({status, signal}));
  });
  console.log(`[workbook] ${file}: ${((performance.now() - started) / 1000).toFixed(1)}s`);
  if (result.error) console.error(result.error);
  if (result.error || result.status !== 0) {
    const reason = result.error?.code || result.signal || `exit ${result.status}`;
    failures.push(`${file} (${reason})`);
  }
}
// The longest suites start first, so that none of them is left running alone at the end.
const longest = ['monks-workbook-solution', 'snap-language', 'java-method-editing', 'gdp1.', 'codemirror-loading'];
const rank = file => {
  const index = longest.findIndex(name => path.basename(file).startsWith(name));
  return index < 0 ? longest.length : index;
};
// WORKBOOK_TEST_SHARD=i/n runs every n-th suite of the longest-first order, so CI shards stay balanced.
const [shard, shards] = (process.env.WORKBOOK_TEST_SHARD ?? '1/1').split('/').map(Number);
if (!(shards >= 1 && shard >= 1 && shard <= shards)) throw new Error('WORKBOOK_TEST_SHARD must be i/n with 1 <= i <= n');
const queue = [...files].sort((a, b) => rank(a) - rank(b)).filter((_, index) => index % shards === shard - 1);
const scheduled = queue.length;
async function consume() {
  while (queue.length) await run(queue.shift());
}
await Promise.all(Array.from({length: Math.min(concurrency, scheduled)}, consume));

if (failures.length) {
  console.error(`\nWorkbook browser checks failed (${failures.length}/${scheduled} files):\n${failures.join('\n')}`);
  process.exitCode = 1;
} else {
  console.log(`\nWorkbook browser checks passed (${scheduled} file${scheduled === 1 ? '' : 's'}, ${((performance.now() - suiteStarted) / 1000).toFixed(1)}s).`);
}
