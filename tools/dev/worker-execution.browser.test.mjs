import assert from 'node:assert/strict';
import fs from 'node:fs/promises';
import path from 'node:path';
import {after, before, test} from 'node:test';
import {chromium} from 'playwright';
import {fulfillPyodide, pyodideRoot} from './pyodide-test-runtime.mjs';
import {serveFile} from './site-files.mjs';

// What the worker needs a real browser for: loading worker.js and the pinned Pyodide runtime, keeping the page
// responsive while jobs run, and Pyodide's own execution (streams, JSON conversion, globals). The command
// handlers' logic is tested in sbt: BackendWorkerTest (health, Snap XML, QR, flowcharts, unsupported commands),
// PyodideRuntimeStateSpec (job order and log batching) and ProgrammingUnitTestGraderSpec (the unit-test runner script,
// in CPython). The tests share one page and worker and run in order.

const root = path.resolve(import.meta.dirname, '../..');
/** A log event as sent (`{at, entry}`; an entry is a module call as its command's codec, e.g. `["Out", "a"]` or
  * `["Forward", 100]`, followed by `{site}` where the call's line is known, or `{call}`, `{warning}`, `{step}`) as the
  * kind and message a console shows. */
function logEvent({at, entry}) {
  if (Array.isArray(entry)) {
    const [name, ...args] = entry.filter(part => !(part && typeof part === 'object' && 'site' in part));
    if (name === 'Out') return {at, kind: 'Output', message: args[0]};
    if (name === 'Err') return {at, kind: 'Error', message: args[0]};
    return {at, kind: 'Call', message: `Turtle -> ${name[0].toLowerCase()}${name.slice(1)}(${args.join(', ')})`};
  }
  if ('call' in entry) return {at, kind: 'Call', message: entry.call};
  if ('warning' in entry) return {at, kind: 'Warning', message: entry.warning};
  return {at, kind: 'Step', message: JSON.stringify(entry.step)};
}
// Recording stubs as execution Python binds them (ExecutionRecording, checked in sbt by PythonConsoleProgramSpec): each
// call reaches the runtime's `_eva_record(name, args, kwargs)`.
const stubs = "import sys, types\n_eva_turtle = types.ModuleType('turtle')\n_eva_turtle.__all__ = ['forward', 'fd', 'left']\n" +
  "for _eva_name in _eva_turtle.__all__:\n    setattr(_eva_turtle, _eva_name, (lambda name: lambda *args, **kwargs: _eva_record(name, args, kwargs))(_eva_name))\n" +
  "    globals().setdefault(_eva_name, getattr(_eva_turtle, _eva_name))\ndel _eva_name\nsys.modules['turtle'] = _eva_turtle\n";
const progressOf = id => page.evaluate(id => progress[id].flat(), id).then(events => events.map(logEvent));
function result(reply) {
  function find(value) {
    if (!value || typeof value !== 'object') return;
    if (typeof value.json === 'string' && typeof value.classSimpleName === 'string') return JSON.parse(value.json);
    for (const child of Object.values(value)) { const found = find(child); if (found !== undefined) return found; }
  }
  const found = find(reply.response.result);
  // A run's result holds one ordered console log; its output and error streams are the log's text of each kind.
  if (found && Array.isArray(found.log)) {
    const log = found.log.map(logEvent);
    const text = kind => log.filter(entry => entry.kind === kind).map(entry => entry.message).join('');
    return {...found, log, stdout: text('Output'), stderr: text('Error')};
  }
  return found;
}

let browser, page;
const request = (requestId, name, json) => page.evaluate(([requestId, name, json]) => request(requestId, name, json), [requestId, name, json]);
const python = async (requestId, json) => {
  const reply = await request(requestId, 'worker.runPython', json);
  const value = result(reply);
  assert(value, JSON.stringify(reply));
  return value;
};
/** Runs `job` (a page function returning a promise) while a 1 ms interval and animation frames count the page's turns. */
const whileCounting = job => page.evaluate(async job => {
  let ticks = 0, frames = 0, frame;
  const interval = setInterval(() => { ticks++; document.querySelector('#status').textContent = String(ticks); }, 1);
  const animate = () => { frames++; frame = requestAnimationFrame(animate); };
  frame = requestAnimationFrame(animate);
  try { return {reply: await new Function('return ' + job)()(), ticks, frames}; }
  finally { clearInterval(interval); cancelAnimationFrame(frame); }
}, job.toString());

before(async () => {
  browser = await chromium.launch({chromiumSandbox: true, executablePath: process.env.CHROMIUM_PATH || chromium.executablePath()});
  const context = await browser.newContext({permissions:['local-network-access']}); // see serveFile
  await context.route('**/*', async route => {
    const url = new URL(route.request().url());
    if (url.pathname === '/edusquirrel-workbook/worker-test') return route.fulfill({contentType: 'text/html', body: '<!doctype html><p id="status">Ready</p>'});
    if (url.pathname === '/edusquirrel-workbook/artifacts/newest/worker.js') return serveFile(route, path.join(root, 'artifacts/newest/worker.js'));
    if (url.href.startsWith(pyodideRoot)) return fulfillPyodide(route);
    return route.abort();
  });
  page = await context.newPage();
  page.setDefaultTimeout(60000);
  await page.goto('http://localhost:9000/edusquirrel-workbook/worker-test');
  await page.evaluate(() => {
    const worker = new Worker('/edusquirrel-workbook/artifacts/newest/worker.js', {type: 'module'});
    const pending = new Map();
    // Progress updates precede a request's response; they are collected per request.
    window.progress = {};
    worker.onmessage = event => {
      const reply = JSON.parse(event.data);
      if (reply.$type === 'progress') { (window.progress[reply.requestId] ??= []).push(reply.update); return; }
      const promise = pending.get(reply.requestId); if (promise) { pending.delete(reply.requestId); promise.resolve(reply); }
    };
    worker.onerror = event => { for (const promise of pending.values()) promise.reject(new Error(event.message)); pending.clear(); };
    window.worker = worker;
    window.request = (requestId, name, json) => new Promise((resolve, reject) => { pending.set(requestId, {resolve, reject}); worker.postMessage(JSON.stringify({requestId, command: {name, json}})); });
  });
});
after(async () => {
  await page?.evaluate(() => worker.terminate());
  await browser?.close();
});

test('the worker loads in the browser and answers concurrent requests by their ids', async () => {
  assert.equal(result(await request('health', 'worker.health', {})).service, 'edusquirrel-worker');
  const replies = await page.evaluate(() => Promise.all([
    request('xml', 'worker.parseSnapXml', {xml: '<project><block s="a"/></project>', tag: 'block'}),
    request('qr', 'worker.calculateQrCode', {text: 'Hello', version: 2, mask: 3})
  ]));
  assert.deepEqual(replies.map(reply => reply.requestId), ['xml', 'qr']);
  assert(replies.every(reply => result(reply)), JSON.stringify(replies));
});

test('the page keeps updating and rendering while the worker parses a large program for its flowchart', async () => {
  const counted = await whileCounting(() => {
    const source = 'import turtle\nimport java_turtle\n\n' + Array.from({length: 8}, (_, index) =>
      `def shape${index}(edges: int, size: float, zigzag: bool) -> None:\n` +
      '    edges = java_turtle.cell(edges)\n    size = java_turtle.cell(size)\n    zigzag = java_turtle.cell(zigzag)\n' +
      '    if java_turtle.compare("le", edges[0], 0, False):\n        return\n' +
      '    i = java_turtle.cell(0)\n    while java_turtle.compare("lt", i[0], edges[0], False):\n' +
      '        step = java_turtle.cell(java_turtle.double_op("add", size[0], float(i[0])))\n' +
      '        if (zigzag[0] and java_turtle.compare("eq", java_turtle.int_op("rem", i[0], 2), 0, False)):\n' +
      '            step[0] = java_turtle.double_op("add", step[0], 1.0)\n' +
      '        turtle.forward(step[0])\n        turtle.right(java_turtle.double_op("div", 360.0, float(edges[0])))\n' +
      '        java_turtle.update(i, 1, False, False)\n').join('\n') + '\nshape0(4, 10.0, True)\n';
    return request('large-chart', 'worker.flowchart', {language: 'Python', source});
  });
  assert(result(counted.reply), JSON.stringify(counted.reply));
  assert(counted.ticks > 0 && counted.frames > 0, 'the GUI can update and render during worker parsing');
});

test('the page keeps updating while the worker calculates a large QR code', async () => {
  const counted = await whileCounting(() => request('heavy', 'worker.calculateQrCode', {text: 'A'.repeat(500), version: 40}));
  assert(result(counted.reply), JSON.stringify(counted.reply));
  assert(counted.ticks > 0, 'the GUI event loop continues while the worker calculates all masks');
});

test('Python receives its context, returns its final value and streams its output and errors before the response', async () => {
  const run = await python('python', {
    code: "print('Grüße')\nimport sys\nprint('warning',file=sys.stderr)\n{'sum':sum(numbers),'label':settings['label']}",
    context: {numbers: [2, 3], settings: {label: '学校'}}
  });
  assert.deepEqual(run.value, {sum: 5, label: '学校'});
  assert.equal(run.stdout, 'Grüße\n');
  assert.equal(run.stderr, 'warning\n');
  assert.deepEqual((await progressOf('python')).map(entry => [entry.kind, entry.message]),
    [['Output', 'Grüße\n'], ['Error', 'warning\n']], 'the log streams as progress before the response');
});

test('traced turtle calls and steps enter the log in order with their time, streamed to their own request', async () => {
  const traced = await python('traced', {
    code: 'import turtle\ndef side(length):\n    turtle.forward(length)\nprint("a", end="")\nside(100)\nturtle.left(90)\nprint("b")\n', turtleCalls: 'Traced', prelude: stubs,
    recordCalls: true
  });
  assert.deepEqual(traced.log.map(entry => [entry.kind, entry.message]),
    [['Output', 'a'], ['Call', 'side(100)'], ['Call', 'Turtle -> forward(100)'], ['Call', 'Turtle -> left(90)'], ['Output', 'b\n']]);
  assert(traced.log.every(entry => /^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d\.\d{9}Z$/.test(entry.at)), 'entries carry their creation time');
  assert.deepEqual(await progressOf('traced'), traced.log, 'the streamed entries are the final log');
  await python('traced-again', {code: 'import turtle\nturtle.forward(1)\n', turtleCalls: 'Traced', prelude: stubs});
  assert.deepEqual((await progressOf('traced-again')).map(entry => entry.message), ['Turtle -> forward(1)'],
    'a later job reports its calls to its own request');
  assert.equal((await progressOf('traced')).length, traced.log.length);
  const stepped = await python('stepped', {code: 'import turtle\nturtle.forward(1)\n', turtleCalls: 'Traced', prelude: stubs, steps: 10});
  assert.deepEqual(stepped.log.map(entry => entry.kind), ['Step', 'Step', 'Call', 'Step'],
    'a step enters the log before what its line logs; the final state ends it');
  assert.equal(JSON.parse(stepped.log[1].message).line, 2);
});

test('console mode prints turtle calls with the output and restores turtle afterwards', async () => {
  const turtleModule = async id => (await python(id, {code: "import sys\nid(sys.modules.get('turtle'))"})).value;
  const before = await turtleModule('turtle-before');
  const console = await python('console-program', {code: 'from turtle import *\nforward(100)\nprintln("hai")\n', turtleCalls: 'Logged', prelude: stubs});
  assert.equal(console.stdout, 'forward(100)\nhai\n');
  assert.equal(console.stderr, '');
  const mixed = await python('mixed-console', {
    code: 'import turtle as t\nfor i in range(2):\n    t.fd(i)\n    print("学校", end="!")\nt.forward(distance=3)\nimport sys\nprint("warning",file=sys.stderr)\n', turtleCalls: 'Logged', prelude: stubs
  });
  assert.equal(mixed.stdout, 'fd(0)\n学校!fd(1)\n学校!forward(distance=3)\n');
  assert.equal(mixed.stderr, 'warning\n');
  const failing = await python('failing-console', {code: 'forward(7)\nraise ValueError("stop")', turtleCalls: 'Logged', prelude: stubs});
  assert.equal(failing.stdout, 'forward(7)\n');
  assert.equal(failing.value.outcome, 'Failed', 'a program run ends with its outcome, its error as the traceback');
  assert(failing.value.error.includes('ValueError: stop'));
  const limited = await python('limited-console', {code: 'print("x" * 50)', turtleCalls: 'Logged', prelude: stubs,
    limits: {maxSteps: 100000, maxCommands: 10000, maxCallDepth: 64, maxLoopIterations: 10000, maxDataCommands: 200000,
      maxRecordedSteps: 1000, maxSeconds: 120, maxOutput: 20}});
  assert.deepEqual(limited.value, {outcome: 'LimitExceeded'}, 'what a run writes counts against its limits');
  assert.equal(await turtleModule('turtle-after'), before, 'console execution restores turtle after successful and failed runs');
});

test('values cross between JavaScript and Python as JSON', async () => {
  const none = await python('python-none', {code: "{'status':'Completed','problem':None,'commands':[],'steps':2}"});
  assert.deepEqual(none.value, {status: 'Completed', problem: null, commands: [], steps: 2});
  assert.equal(Object.hasOwn(none.value, 'problem'), true, 'Python None remains a JSON null');
  // The context is parsed in the page: passing it from here would drop its own `__proto__` key.
  const reply = await page.evaluate(() => request('python-json-context', 'worker.runPython', {
    code: "{'top':optional is None,'nested':data['items'][0] is None,'proto':data['__proto__']['value'] is None,'constructor':data['constructor'],'keys':sorted(data.keys()),'values':data['items'][1:]}",
    context: {optional: null, data: JSON.parse('{"items":[null,1,3.5,true,"学校😀"],"__proto__":{"value":null},"constructor":"kept"}')}
  }));
  assert.deepEqual(result(reply)?.value, {top: true, nested: true, proto: true, constructor: 'kept',
    keys: ['__proto__', 'constructor', 'items'], values: [1, 3.5, true, '学校😀']});
  for (const code of ["float('nan')", '{1,2}', '10**30'])
    assert.equal(result(await request('invalid-result', 'worker.runPython', {code})), undefined,
      'non-JSON results fail instead of silently losing data');
  assert.equal((await python('recover', {code: '6*7'})).value, 42);
});

test('output without a final newline is kept, and capturing can be turned off', async () => {
  const partial = await python('partial', {code: "print('学校😀',end='')\nimport sys\nprint('warn',end='',file=sys.stderr)"});
  assert.equal(partial.stdout, '学校😀');
  assert.equal(partial.stderr, 'warn');
  const muted = await python('muted', {code: "print('hidden')\nimport sys\nprint('hidden',file=sys.stderr)", captureStdout: false, captureStderr: false});
  assert.equal(muted.stdout, '');
  assert.equal(muted.stderr, '');
});

test('each job runs in fresh globals', async () => {
  await python('state', {code: 'counter=40'});
  assert.equal((await python('reset', {code: "'counter' in globals()"})).value, false);
});

test('concurrent runs keep their own output', async () => {
  const concurrent = await page.evaluate(() => Promise.all([
    request('first', 'worker.runPython', {code: "import asyncio\nprint('first')\nawait asyncio.sleep(0.05)\nprint('end')\n'one'"}),
    request('second', 'worker.runPython', {code: "print('second')\n'other'"})
  ]));
  assert.equal(result(concurrent[0]).stdout, 'first\nend\n');
  assert.equal(result(concurrent[1]).stdout, 'second\n');
});

test('a failing program reports its error with the output before it', async () => {
  const failed = await request('python-error', 'worker.runPython', {code: "print('before error')\nraise ValueError('boom')"});
  assert.equal(result(failed), undefined);
  assert(JSON.stringify(failed.response).includes('boom'));
  assert(failed.response.additionalOutput.loggerOut.includes('before error'));
});

test('the page keeps updating during a long Python run', async () => {
  const counted = await whileCounting(() => request('python-heavy', 'worker.runPython', {code: 'sum(i % 97 for i in range(1500000))'}));
  assert(result(counted.reply));
  assert(counted.ticks > 0, 'the GUI stays responsive during real Pyodide execution');
});

test('the unit-test runner script runs in Pyodide and publishes the failed invocation and its first differing command', async () => {
  const runnerSource = await fs.readFile(path.join(root, 'modules/core/shared/src/main/scala/it/evadid/vm/execution/unittest/ProgrammingTestRunner.scala'), 'utf8');
  // The script binds the shared Python runtime where it says RUNTIME (PythonRuntime.bound, with the names it defines).
  const runtimeSource = await fs.readFile(path.join(root, 'modules/core/shared/src/main/scala/it/evadid/vm/execution/python/PythonRuntime.scala'), 'utf8');
  const names = {PROGRAM: '<workbook>', TESTS: '<workbook-tests>', PRELUDE: '<eva-prelude>', RECORD: '_eva_record',
    INPUTS: '_eva_inputs', MAX_ENTRIES: 2000, MAX_ITEMS: 50, MAX_ITEM_DEPTH: 3, MAX_VALUE_LENGTH: 200};
  const runtime = ['runtime = __import__("types").ModuleType("_eva_runtime")', `runtime.__dict__.update(${JSON.stringify(names)})`,
    `exec(compile(${JSON.stringify(runtimeSource.match(/private val source: String =\s*"""([\s\S]*?\n)"""/)[1])}, "<eva-runtime>", "exec"), runtime.__dict__)`]
    .map(line => `    ${line}\n`).join('');
  // It names Arduino's calls and inputs as ExecutionRecording.arduinoCall and ArduinoFunctionality.moduleName do.
  const runner = runnerSource.match(/private val script =\s*"""([\s\S]*?\n)"""/)[1].replace('RUNTIME\n', runtime)
    .replace('ARDUINO_PREFIX', '"Arduino."').replace('ARDUINO_MODULE', '"Arduino"');
  const report = await python('runner', {code: runner, captureStdout: false, captureStderr: false, context: {_eva_request: {
    source: 'def draw(distance):\n    forward(distance)\ndef start():\n    draw(1)\n',
    tests: "assert run_function('draw', [8])['commands'] == [['forward',10]]",
    shared_module: {startup: 'start', functions: ['draw']},
    observe_program: true, publish_invocation: true, publish_comparison: true,
    turtle_primitives: {forward: {command: 'forward', arity: 1, inputs: ['Numeric']}},
    limits: {steps: 250000, output: 4096, commands: 10000}, mains: {}, prelude: stubs}}});
  assert.equal(report.stdout, '');
  assert.deepEqual({status: report.value.status, reason: report.value.reason}, {status: 'failed', reason: 'assertion'});
  assert.deepEqual(report.value.testInvocation, {target: 'draw', arguments: [{kind: 'int', value: '8'}],
    commandComparison: {actualCount: 1, expectedCount: 1, commandIndex: 0, actual: ['forward', 8], expected: ['forward', 10]}});
  assert.deepEqual(report.value.run.log.entries.map(entry => entry[0]), ['Module'],
    'the failed test holds the log of the run it called: its turtle command, without the calls of its functions');
});

test('Python also runs on the main thread, with globals independent of the worker interpreter', async () => {
  // Scala DOM tests cover facade loading; this verifies the real pinned runtime on the main thread.
  const localValue = await page.evaluate(async indexURL => {
    const {loadPyodide} = await import(indexURL + 'pyodide.mjs');
    const interpreter = await loadPyodide({indexURL});
    return interpreter.runPythonAsync('main_thread_only = 21\nmain_thread_only * 2');
  }, pyodideRoot);
  assert.equal(localValue, 42, 'Python also executes directly on the browser main thread');
  assert.equal((await python('isolated', {code: "'main_thread_only' in globals()"})).value, false,
    'main-thread globals do not leak into the worker interpreter');
});
