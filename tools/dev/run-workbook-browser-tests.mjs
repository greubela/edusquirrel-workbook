import {access, readFile, readdir} from 'node:fs/promises';
import {spawn} from 'node:child_process';
import path from 'node:path';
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
// The seconds a suite takes in CI, three at a time on a 4-vCPU runner; a suite not listed counts as 30 s. Update them
// when a suite's duration changes much. Longest first, each suite goes to the shard with the least time so far, and a
// shard runs its suites longest first, so that the shards end together and no long suite is left running alone.
const seconds = {
  'account-session': 68, 'program-errors': 62, 'snap-language': 59, 'block-editor': 58, 'monks-workbook': 56,
  'main-flags': 42, 'project-import': 34, 'monks-workbook-solution': 30, 'startup-loading': 30, 'multi-module-editing': 29,
  'gdp-deployed-answer': 26, 'java-editor-appearance': 22, 'programming-project': 22, 'codemirror-loading': 20,
  'code-display': 20, 'snap-conversion': 17, 'text-input-feedback': 15, 'java-method-editing': 13,
  'codemirror-flowchart': 13, 'worker-execution': 12
};
const estimate = file => seconds[path.basename(file).replace(/(\.browser)?\.test\.mjs$/, '')] ?? 30;
// WORKBOOK_TEST_SHARD=i/n runs the i-th of n shards.
const [shard, shards] = (process.env.WORKBOOK_TEST_SHARD ?? '1/1').split('/').map(Number);
if (!(shards >= 1 && shard >= 1 && shard <= shards)) throw new Error('WORKBOOK_TEST_SHARD must be i/n with 1 <= i <= n');
const loads = Array(shards).fill(0);
const queue = [...files].sort((a, b) => estimate(b) - estimate(a) || a.localeCompare(b)).filter(file => {
  const lightest = loads.indexOf(Math.min(...loads));
  loads[lightest] += estimate(file);
  return lightest === shard - 1;
});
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
