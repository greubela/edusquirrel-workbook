import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import assert from 'node:assert/strict';
import fs from 'node:fs/promises';
import path from 'node:path';
import test from 'node:test';
import {chromium} from 'playwright';

const root = path.resolve(import.meta.dirname, '../..');
const pyodideRoot = 'https://cdn.jsdelivr.net/pyodide/v0.29.5/full/';
function result(reply) {
  function find(value) {
    if (!value || typeof value !== 'object') return;
    if (typeof value.json === 'string' && typeof value.classSimpleName === 'string') return JSON.parse(value.json);
    for (const child of Object.values(value)) { const found = find(child); if (found !== undefined) return found; }
  }
  const found = find(reply.response.result);
  // A run's result holds one ordered console log; its output and error streams are the log's text of each kind.
  if (found && Array.isArray(found.log)) {
    const text = kind => found.log.filter(entry => entry.kind === kind).map(entry => entry.message).join('');
    return {...found, stdout: text('Output'), stderr: text('Error')};
  }
  return found;
}

test('Pyodide runs on the main thread and in a worker, with independent interpreters and a responsive GUI', async () => {
  const browser = await chromium.launch({executablePath:process.env.CHROMIUM_PATH || '/usr/bin/chromium',args:['--no-sandbox']});
  try {
    const context = await browser.newContext();
    await context.route('**/*', async route => {
      const url = new URL(route.request().url());
      if (url.pathname === '/edusquirrel-workbook/worker-test') return route.fulfill({contentType:'text/html',body:'<!doctype html><p id="status">Ready</p>'});
      if (url.pathname === '/edusquirrel-workbook/artifacts/newest/worker.js') return route.fulfill({contentType:'text/javascript',body:await fs.readFile(path.join(root,'artifacts/newest/worker.js'))});
      if (url.href.startsWith(pyodideRoot)) {
        const name = url.pathname.split('/').at(-1);
        return route.fulfill({body:await fs.readFile(path.join(root,'node_modules/pyodide',name)),
          contentType:name.endsWith('.wasm')?'application/wasm':name.endsWith('.js')?'text/javascript':'application/octet-stream',
          headers:{'access-control-allow-origin':'*'}});
      }
      return route.abort();
    });
    const page = await context.newPage();
    await routeCodeMirrorBundle(page);
    await page.goto('http://localhost:9000/edusquirrel-workbook/worker-test');
    await page.evaluate(() => {
      const worker = new Worker('/edusquirrel-workbook/artifacts/newest/worker.js');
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
      window.request = (requestId, name, json) => new Promise((resolve,reject) => { pending.set(requestId,{resolve,reject}); worker.postMessage(JSON.stringify({requestId,command:{name,json}})); });
    });
    const health = await page.evaluate(() => request('health','worker.health',{}));
    assert.equal(result(health).service,'edusquirrel-worker');
    assert.deepEqual(new Set(result(health).commands),new Set(['worker.health','worker.parseSnapXml','worker.flowchart','worker.programAnalysis','worker.conversionAnalysis','worker.calculateQrCode','worker.runPython']));
    const replies = await page.evaluate(() => Promise.all([
      request('xml','worker.parseSnapXml',{xml:'<project><block s="Grüße"><block s="外"/></block></project>',tag:'block'}),
      request('qr','worker.calculateQrCode',{text:'Hello',version:2,mask:3})
    ]));
    assert.deepEqual(replies.map(reply=>reply.requestId),['xml','qr']);
    assert.deepEqual(result(replies[0]).map(element=>element.attributes.find(attribute=>attribute.name === 's')?.rawValue),['Grüße','外']);
    assert(result(replies[1]),JSON.stringify(replies[1]));
    assert.equal(result(replies[1]).modules.length,25);
    const chart = result(await page.evaluate(() => request('chart','worker.flowchart',{
      language:'Python', source:'# Grüße 外\r\nx = 1\r\nif x > 0:\r\n\tprint(x)\r\nprint(2)\r\n'
    })));
    assert.deepEqual(chart.nodes.map(node => node.line),[2,3,4,5]);
    assert.deepEqual(chart.entries,[2]);
    assert(chart.flow[0].some(row => row.line === 3 && row.kind === "if"), "worker sends the source-aligned nested flow plan");
    const flowchartHeavy = await page.evaluate(async () => {
      const source = 'import turtle\nimport java_turtle\n\n' + Array.from({length:8},(_,index) =>
        `def shape${index}(edges: int, size: float, zigzag: bool) -> None:\n` +
        '    edges = java_turtle.cell(edges)\n    size = java_turtle.cell(size)\n    zigzag = java_turtle.cell(zigzag)\n' +
        '    if java_turtle.compare("le", edges[0], 0, False):\n        return\n' +
        '    i = java_turtle.cell(0)\n    while java_turtle.compare("lt", i[0], edges[0], False):\n' +
        '        step = java_turtle.cell(java_turtle.double_op("add", size[0], float(i[0])))\n' +
        '        if (zigzag[0] and java_turtle.compare("eq", java_turtle.int_op("rem", i[0], 2), 0, False)):\n' +
        '            step[0] = java_turtle.double_op("add", step[0], 1.0)\n' +
        '        turtle.forward(step[0])\n        turtle.right(java_turtle.double_op("div", 360.0, float(edges[0])))\n' +
        '        java_turtle.update(i, 1, False, False)\n').join('\n') + '\nshape0(4, 10.0, True)\n';
      let ticks = 0, frames = 0, frame;
      const interval = setInterval(() => { ticks++; document.querySelector('#status').textContent = String(ticks); },1);
      const animate = () => { frames++; frame = requestAnimationFrame(animate); };
      frame = requestAnimationFrame(animate);
      try {
        const reply = await request('large-chart','worker.flowchart',{language:'Python', source});
        return {reply,ticks,frames,chars:source.length};
      } finally { clearInterval(interval); cancelAnimationFrame(frame); }
    });
    assert(flowchartHeavy.chars > 5000,'the fixture exercises generated typed cell operations');
    assert.deepEqual(result(flowchartHeavy.reply),{nodes:[],edges:[],entries:[]},'unsupported generated code returns an empty chart');
    assert(flowchartHeavy.ticks > 0 && flowchartHeavy.frames > 0,'the GUI can update and render during worker parsing');
    assert.equal(result(await page.evaluate(() => request('chart-recovered','worker.flowchart',{language:'Python', source:'print(1)'}))).nodes.length,1);
    const unsupported = await page.evaluate(() => request('no-handler','server-only',{}));
    assert.equal(result(unsupported),undefined);
    assert.equal(unsupported.requestId,'no-handler');
    const heavy = await page.evaluate(async () => {
      let ticks = 0;
      const interval = setInterval(() => { ticks++; document.querySelector('#status').textContent = String(ticks); },1);
      const reply = await request('heavy','worker.calculateQrCode',{text:'A'.repeat(500),version:40});
      clearInterval(interval);
      return {reply,ticks};
    });
    assert.equal(result(heavy.reply).modules.length,177);
    assert(heavy.ticks > 0,'the GUI event loop continues while the worker calculates all masks');
    const pythonReply = await page.evaluate(() => request('python','worker.runPython',{
      code:"print('Grüße')\nimport sys\nprint('warning',file=sys.stderr)\n{'sum':sum(numbers),'label':settings['label']}",
      context:{numbers:[2,3],settings:{label:'学校'}}
    }));
    const python = result(pythonReply);
    assert(python, JSON.stringify(pythonReply));
    assert.deepEqual(python.value,{sum:5,label:'学校'});
    assert.equal(python.stdout,'Grüße\n');
    assert.equal(python.stderr,'warning\n');
    assert.deepEqual(await page.evaluate(() => progress.python.flat().map(entry => [entry.kind, entry.message])),
      [['Output','Grüße\n'],['Error','warning\n']], 'the log streams as progress before the response');
    const traced = result(await page.evaluate(() => request('traced','worker.runPython',{
      code:'import turtle\ndef side(length):\n    turtle.forward(length)\nprint("a", end="")\nside(100)\nturtle.left(90)\nprint("b")\n',turtleCalls:'Traced'
    })));
    assert.deepEqual(traced.log.map(entry => [entry.kind, entry.message]),
      [['Output','a'],['Call','side(100)'],['Call','Turtle -> forward(100)'],['Call','Turtle -> left(90)'],['Output','b\n']]);
    assert(traced.log.every(entry => /^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d\.\d{9}Z$/.test(entry.at)), 'entries carry their creation time');
    assert.deepEqual(await page.evaluate(() => progress.traced.flat()), traced.log, 'the streamed entries are the final log');
    const tracedAgain = await page.evaluate(() => request('traced-again','worker.runPython',{code:'import turtle\nturtle.forward(1)\n',turtleCalls:'Traced'}));
    assert.deepEqual(await page.evaluate(() => progress['traced-again'].flat().map(entry => entry.message)), ['Turtle -> forward(1)'],
      'a later job reports its calls to its own request');
    assert.equal(await page.evaluate(() => (progress.traced ?? []).flat().length), traced.log.length);
    assert(result(tracedAgain));
    const turtleBeforeReply = await page.evaluate(() => request('turtle-before','worker.runPython',{
      code:"import sys\nid(sys.modules.get('turtle'))"
    }));
    assert(result(turtleBeforeReply), JSON.stringify(turtleBeforeReply));
    const turtleModuleBefore = result(turtleBeforeReply).value;
    const consoleProgram = result(await page.evaluate(() => request('console-program','worker.runPython',{
      code:'from turtle import *\nforward(100)\nprintln("hai")\n',turtleCalls:'Logged'
    })));
    assert.equal(consoleProgram.stdout,'forward(100)\nhai\n');
    assert.equal(consoleProgram.stderr,'');
    const mixedConsole = result(await page.evaluate(() => request('mixed-console','worker.runPython',{
      code:'import turtle as t\nfor i in range(2):\n    t.fd(i)\n    print("学校", end="!")\nt.forward(distance=3)\nimport sys\nprint("warning",file=sys.stderr)\n',turtleCalls:'Logged'
    })));
    assert.equal(mixedConsole.stdout,'fd(0)\n学校!fd(1)\n学校!forward(distance=3)\n');
    assert.equal(mixedConsole.stderr,'warning\n');
    await page.evaluate(() => request('console-state','worker.runPython',{
      code:'console_value = 21',turtleCalls:'Logged'
    }));
    const retainedConsole = result(await page.evaluate(() => request('console-retained','worker.runPython',{
      code:'println(console_value * 2)',turtleCalls:'Logged',resetGlobals:false
    })));
    assert.equal(retainedConsole.stdout,'42\n','console mode honors explicitly retained globals');
    const failingConsole = await page.evaluate(() => request('failing-console','worker.runPython',{
      code:'forward(7)\nraise ValueError("stop")',turtleCalls:'Logged'
    }));
    assert.equal(result(failingConsole),undefined);
    assert(failingConsole.response.additionalOutput.loggerOut.includes('forward(7)'));
    assert(JSON.stringify(failingConsole.response.result).includes('stop'));
    assert.equal(result(await page.evaluate(() => request('turtle-after','worker.runPython',{
      code:"import sys\nid(sys.modules.get('turtle'))"
    }))).value,turtleModuleBefore,'console execution restores turtle after successful and failed runs');
    const pythonNone = result(await page.evaluate(() => request('python-none','worker.runPython',{
      code:"{'status':'Completed','problem':None,'commands':[],'steps':2}"
    })));
    assert.deepEqual(pythonNone.value,{status:'Completed',problem:null,commands:[],steps:2});
    assert.equal(Object.hasOwn(pythonNone.value,'problem'),true,'Python None remains a JSON null');
    const pythonContext = result(await page.evaluate(() => request('python-json-context','worker.runPython',{
      code:"{'top':optional is None,'nested':data['items'][0] is None,'proto':data['__proto__']['value'] is None,'constructor':data['constructor'],'keys':sorted(data.keys()),'values':data['items'][1:]}",
      context:{optional:null,data:JSON.parse('{"items":[null,1,3.5,true,"学校😀"],"__proto__":{"value":null},"constructor":"kept"}')}
    })));
    assert.deepEqual(pythonContext.value,{top:true,nested:true,proto:true,constructor:'kept',
      keys:['__proto__','constructor','items'],values:[1,3.5,true,'学校😀']});
    const partial = result(await page.evaluate(() => request('partial','worker.runPython',{
      code:"print('学校😀',end='')\nimport sys\nprint('warn',end='',file=sys.stderr)"
    })));
    assert.equal(partial.stdout,'学校😀');
    assert.equal(partial.stderr,'warn');
    const muted = result(await page.evaluate(() => request('muted','worker.runPython',{
      code:"print('hidden')\nimport sys\nprint('hidden',file=sys.stderr)",captureStdout:false,captureStderr:false
    })));
    assert.equal(muted.stdout,'');
    assert.equal(muted.stderr,'');
    const callbacks = result(await page.evaluate(() => request('callbacks','worker.runPython',{
      code:'from pen import forward\nfor i in range(3): forward(i)',callbacks:{pen:['forward']}
    })));
    assert.deepEqual(callbacks.callbackOps.map(op=>op.args),[[0],[1],[2]]);
    const retainedCallback = result(await page.evaluate(() => request('retained-callback','worker.runPython',{
      code:'forward(10)',callbacks:{pen:['forward']},resetGlobals:false
    })));
    assert.deepEqual(retainedCallback.callbackOps.map(op=>op.args),[[10]]);
    await page.evaluate(() => request('state','worker.runPython',{code:'counter=40',resetGlobals:false}));
    assert.equal(result(await page.evaluate(() => request('state2','worker.runPython',{code:'counter+2',resetGlobals:false}))).value,42);
    assert.equal(result(await page.evaluate(() => request('reset','worker.runPython',{code:"'counter' in globals()"}))).value,false);
    const concurrent = await page.evaluate(() => Promise.all([
      request('first','worker.runPython',{code:"import asyncio\nprint('first')\nawait asyncio.sleep(0.05)\nprint('end')\n'one'"}),
      request('second','worker.runPython',{code:"print('second')\n'other'"})
    ]));
    assert.equal(result(concurrent[0]).stdout,'first\nend\n');
    assert.equal(result(concurrent[1]).stdout,'second\n');
    const failed = await page.evaluate(() => request('python-error','worker.runPython',{code:"print('before error')\nraise ValueError('boom')"}));
    assert.equal(result(failed),undefined);
    assert(JSON.stringify(failed.response).includes('boom'));
    assert(failed.response.additionalOutput.loggerOut.includes('before error'));
    for (const code of ["float('nan')",'{1,2}', '10**30']) {
      const invalid = await page.evaluate(code => request('invalid-result','worker.runPython',{code}),code);
      assert.equal(result(invalid),undefined,'non-JSON results fail instead of silently losing data');
    }
    assert.equal(result(await page.evaluate(() => request('recover','worker.runPython',{code:'6*7'}))).value,42);
    const pythonHeavy = await page.evaluate(async () => {
      let ticks=0; const interval=setInterval(()=>ticks++,1);
      const reply=await request('python-heavy','worker.runPython',{code:'sum(i % 97 for i in range(1500000))'});
      clearInterval(interval); return {reply,ticks};
    });
    assert(result(pythonHeavy.reply));
    assert(pythonHeavy.ticks>0,'the GUI stays responsive during real Pyodide execution');
    // Scala DOM tests cover facade loading; verify the real pinned runtime in both contexts here.
    await page.addScriptTag({url:pyodideRoot + 'pyodide.js'});
    const localValue = await page.evaluate(async indexURL => {
      const interpreter = await loadPyodide({indexURL});
      return interpreter.runPythonAsync('main_thread_only = 21\nmain_thread_only * 2');
    }, pyodideRoot);
    assert.equal(localValue,42,'Python also executes directly on the browser main thread');
    const isolated = result(await page.evaluate(() => request('isolated','worker.runPython',{
      code: "'main_thread_only' in globals()"
    })));
    assert.equal(isolated.value,false,'main-thread globals do not leak into the worker interpreter');
    const runnerSource = await fs.readFile(path.join(root,'modules/core/shared/src/main/scala/it/evadid/vm/test/ProgrammingTestRunner.scala'),'utf8');
    const runner = runnerSource.match(/private val script = """([\s\S]*?\n)"""/)[1];
    // A shared program, as unit tests of any language run: its functions are called with run_function.
    const shared = {source:'def draw(distance):\n    forward(distance)\ndef start():\n    draw(1)\n',
      module:{startup:'start',functions:['draw']}};
    const invocationCases = [
      {source:'forward(1)',tests:"assert run_program()['commands'] == []",grade:'failed',invocation:{target:null,arguments:[]}},
      {...shared,tests:"assert run_function('draw', [3])['commands'] == []",grade:'failed',
        invocation:{target:'draw',arguments:[{kind:'int',value:'3'}]}},
      {...shared,tests:"assert run_function('draw', [-0.0])['commands'] == []",grade:'failed',
        invocation:{target:'draw',arguments:[{kind:'double',value:'8000000000000000'}]}},
      {source:'forward(1)',tests:"assert run_program()['commands'] == [], 'private message'",grade:'failed',invocation:null},
      {source:'forward(1)',tests:"assert run_program() == run_program() == {}",grade:'failed',invocation:null},
      {source:'def f(): return 1',tests:'assert f() == 1',grade:'passed',invocation:null},
      {source:'import ast\ntouched=False\ndef poisoned_walk(node):\n    global touched\n    touched=True\n    return ()\nast.walk=poisoned_walk\ndef f(): return touched',
        tests:'assert f() == False',grade:'passed',invocation:null,isolate:true},
      {source:"import sys\ndef poisoned_frame(depth):\n    raise KeyboardInterrupt('private')\nsys._getframe=poisoned_frame\nforward(1)",
        tests:"assert run_program()['commands'] == [['forward',1]]",grade:'passed',invocation:null,isolate:true}
    ];
    for (const [index,fixture] of invocationCases.entries()) {
      const reports = [];
      for (const enabled of [false,true]) {
        const payload = {code:runner,captureStdout:false,captureStderr:false,context:{
          _eva_source:fixture.source,_eva_tests:fixture.tests,...(fixture.module ? {_eva_shared_module:fixture.module} : {}),
          _eva_observe_program:false,_eva_publish_invocation:enabled,
          _eva_turtle_primitives:{forward:{command:'forward',arity:1,inputs:['Numeric']}}}};
        const reply = fixture.isolate ? await page.evaluate(async payload => {
          const fresh = new Worker(new URL('artifacts/newest/worker.js',location.href));
          try {
            return await new Promise((resolve,reject) => {
              const timer = setTimeout(() => reject(new Error('Invocation worker timed out')),25000);
              fresh.onmessage = event => {const reply = JSON.parse(event.data); if (reply.$type === 'progress') return; clearTimeout(timer);resolve(reply);};
              fresh.onerror = event => {clearTimeout(timer);reject(new Error(event.message));};
              fresh.postMessage(JSON.stringify({requestId:'invocation',command:{name:'worker.runPython',json:payload}}));
            });
          } finally {fresh.terminate();}
        },payload) : await page.evaluate(({id,payload}) => request(id,'worker.runPython',payload),{id:'invocation-' + index + '-' + enabled,payload});
        const report = result(reply);
        assert(report,JSON.stringify(reply));
        assert.equal(report.stdout,''); assert.equal(report.stderr,''); assert.deepEqual(report.callbackOps,[]);
        reports.push(report.value);
      }
      assert.deepEqual(reports[0],{status:fixture.grade,reason:fixture.grade === 'failed' ? 'assertion' : ''});
      const {testInvocation,...grade} = reports[1];
      assert.deepEqual(grade,reports[0]);
      assert.deepEqual(testInvocation,fixture.invocation);
    }
    const comparisonCases = [
      {source:'forward(8)',tests:"assert run_program()['commands'] == [['forward',10]]",actual:['forward',8],expected:['forward',10],counts:[1,1],index:0},
      {source:'forward(8)',tests:"assert [['forward',10]] == run_program()['commands']",actual:['forward',8],expected:['forward',10],counts:[1,1],index:0},
      {source:'pass',tests:"assert run_program()['commands'] == [['forward',8]]",actual:null,expected:['forward',8],counts:[0,1],index:0},
      {source:'forward(8)',tests:"assert run_program()['commands'] == []",actual:['forward',8],expected:null,counts:[1,0],index:0},
      {...shared,tests:"assert run_function('draw', [8])['commands'] == [['forward',10]]",actual:['forward',8],expected:['forward',10],counts:[1,1],index:0},
      {source:'forward(8)',tests:"assert run_program()['commands'] == [['forward',8]]",passed:true},
      {source:'forward(8)',tests:"assert run_program()['commands'] == [['forward',True]]"},
      {source:'forward(8)',tests:"assert run_program()['commands'] == [['forward',1e309]]"},
      {source:'forward(8)',tests:"assert run_program()['commands'] != [['forward',8]]"},
      {source:'forward(8)',tests:"assert run_program()['commands'] == [], 'private'"},
      {source:'forward(8)',tests:"assert run_program()['commands'] + run_program()['commands'] == []"},
      {source:'forward(8)',tests:"assert run_program()['commands'] == [['forward',2+8]]"},
      {source:'forward(8)',tests:"assert run_program()['commands'] == " + JSON.stringify(Array.from({length:129},()=>['forward',1]))}
    ];
    for (const [index,fixture] of comparisonCases.entries()) {
      const reports=[];
      for (const enabled of [false,true]) {
        const payload={code:runner,captureStdout:false,captureStderr:false,context:{
          _eva_source:fixture.source,_eva_tests:fixture.tests,...(fixture.module ? {_eva_shared_module:fixture.module} : {}),
          _eva_observe_program:true,_eva_publish_invocation:true,_eva_publish_command_comparison:enabled,
          _eva_turtle_primitives:{forward:{command:'forward',arity:1,inputs:['Numeric']}}}};
        const reply=await page.evaluate(({id,payload})=>request(id,'worker.runPython',payload),{id:'comparison-'+index+'-'+enabled,payload});
        const report=result(reply);assert(report,JSON.stringify(reply));
        assert.equal(report.stdout,'');assert.equal(report.stderr,'');assert.deepEqual(report.callbackOps,[]);
        reports.push(report.value);
      }
      const comparison=reports[1].testInvocation?.commandComparison;
      const expected=fixture.counts?{actualCount:fixture.counts[0],expectedCount:fixture.counts[1],commandIndex:fixture.index,
        actual:fixture.actual,expected:fixture.expected}:undefined;
      assert.deepEqual(comparison,expected,fixture.tests);
      if(reports[1].testInvocation)delete reports[1].testInvocation.commandComparison;
      assert.deepEqual(reports[1],reports[0],'comparison capture does not change grading or existing observations');
      assert.equal(reports[0].status,fixture.passed?'passed':'failed');
    }
    await page.evaluate(() => worker.terminate());
  } finally { await browser.close(); }
});
