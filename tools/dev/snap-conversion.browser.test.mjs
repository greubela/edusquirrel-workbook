import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {serveFile} from './site-files.mjs';
import path from 'node:path';
import {after, before, test} from 'node:test';
import {chromium} from 'playwright';

const root = path.resolve(import.meta.dirname, '../..');
const origin = 'http://localhost:9000';
const block = (selector, inputs = '') => `<block s="${selector}">${inputs}</block>`;
const literal = value => `<l>${value}</l>`;
const variable = name => `<block var="${name}"/>`;
const script = body => `<script>${body}</script>`;
const forward = input => block('forward', input);
const project = (body, definitions = '', variables = '', detached = '') =>
  `<project name="native-corpus" app="TurtleStitch 2.11" version="2"><notes/><scenes select="1"><scene name="native-corpus"><notes/>${definitions ? '<palette><category name="Variables" color="243,118,29,1"/></palette>' : ''}<hidden/><headers/><code/><blocks>${definitions}</blocks><primitives/><stage name="Stage" width="480" height="360" costume="0" tempo="60" color="255,255,255,1"><costumes><list/></costumes><sounds><list/></sounds><variables/><blocks/><scripts/><sprites select="1"><sprite name="Sprite" x="0" y="0" heading="90" scale="1" rotation="1" costume="0" color="0,0,0,1"><costumes><list/></costumes><sounds><list/></sounds><variables/><blocks/><scripts>${script(block('receiveGo') + body)}${detached}</scripts></sprite></sprites></stage><variables>${variables}</variables></scene></scenes></project>`;
// As the bundled TurtleStitch saves definitions: plain `%name` inputs and a category its palette declares.
const customDefinitions = `<block-definition s="step %distance" type="command" category="Variables"><header></header><code></code><translations></translations><inputs><input type="%n"></input></inputs>${script(forward(variable('distance')))}</block-definition>` +
  `<block-definition s="twice %value" type="reporter" category="Variables"><header></header><code></code><translations></translations><inputs><input type="%n"></input></inputs>${script(block('doReport', block('reportVariadicProduct', `<list>${variable('value')}${literal(2)}</list>`)))}</block-definition>`;
const cases = [
  {name:'nested loops', xml:project(block('doRepeat', literal(2) + script(block('doRepeat', literal(3) + script(forward(literal(7)))) + block('turn', literal(90)))))},
  {name:'variables and arithmetic', xml:project(block('doSetVar', literal('steps') + literal(4)) + block('doRepeat', literal(3) + script(forward(variable('steps')) + block('doChangeVar', literal('steps') + literal(2)))), '', '<variable name="steps"><l>4</l></variable>')},
  {name:'custom command and reporter', xml:project('<custom-block s="step %n"><custom-block s="twice %n"><l>4</l></custom-block></custom-block>', customDefinitions)},
  {name:'detached script', xml:project(forward(literal(11)), '', '', script(forward(literal(999))))},
  {name:'empty numeric input', xml:project(forward(literal('')))},
  {name:'timed thought bubble', xml:project(forward(literal(3)) + block('doThinkFor', literal('hello') + literal(0)))},
  {name:'unsupported native visibility block', xml:project(forward(literal(3)) + block('hide')), unsupported:true}
];

for (const name of ['py-text-intrinsics', 'py-list-intrinsics', 'py-math-intrinsics']) {
  cases.push({name, xml:await readFile(path.join(root, 'modules/core/jvm/src/test/resources/snap-native', name + '.xml'), 'utf8')});
}

function result(reply) {
  function find(value) {
    if (!value || typeof value !== 'object') return;
    if (typeof value.json === 'string' && typeof value.classSimpleName === 'string') return JSON.parse(value.json);
    for (const child of Object.values(value)) { const found = find(child); if (found !== undefined) return found; }
  }
  const value = find(reply.response?.result);
  assert(value, JSON.stringify(reply));
  return value;
}

// Plain TurtleStitch as tools/dev/generate-native-snap-fixtures.mjs loads it: the original editor, not our
// exercise-configured one. Each fixture loads it afresh in the host page's frame, since one editor reused across loads
// alters later custom definitions; the host page keeps one worker for all fixtures.
const base = '/resources/programs/20260212TurtleStitch/';
const snapScripts = ['adjusted/adjustedMorphic.js', 'turtlestitchsrc/symbols.js', 'turtlestitchsrc/widgets.js',
  'turtlestitchsrc/blocks.js', 'turtlestitchsrc/threads.js', 'adjusted/adjustedObjects.js',
  'turtlestitchsrc/scenes.js', 'turtlestitchsrc/gui.js', 'turtlestitchsrc/paint.js',
  'turtlestitchsrc/lists.js', 'turtlestitchsrc/byob.js', 'turtlestitchsrc/tables.js',
  'turtlestitchsrc/sketch.js', 'turtlestitchsrc/video.js', 'turtlestitchsrc/maps.js',
  'turtlestitchsrc/extensions.js', 'turtlestitchsrc/xml.js', 'turtlestitchsrc/store.js',
  'turtlestitchsrc/locale.js', 'turtlestitchsrc/cloud.js', 'turtlestitchsrc/api.js',
  'turtlestitchsrc/embroider.js'];
const corpusPage = `<!doctype html><html><head><meta charset="utf-8"></head><body><canvas id="world" width="1200" height="800"></canvas>
<script>window.base_prog_dir = '${base}';</script>
${snapScripts.map(script => `<script src="${base}${script}"></script>`).join('\n')}</body></html>`;

// Native Snap! is the oracle: each fixture runs in plain TurtleStitch, and its export, read by our shared parsing and
// converted to Python, must draw the same. One test per fixture, sharing one browser page.
let browser, page, corpus;
before(async () => {
  browser = await chromium.launch({chromiumSandbox:true, executablePath:process.env.CHROMIUM_PATH || chromium.executablePath()});
  page = await browser.newPage({permissions:['local-network-access']}); // see serveFile
  page.setDefaultTimeout(30000);
  await page.route('**/*', async route => {
    const url = new URL(route.request().url());
    if (url.origin !== origin) return route.abort();
    if (url.pathname === '/corpus.html') return route.fulfill({contentType:'text/html; charset=utf-8', body:corpusPage});
    if (url.pathname === '/host.html') return route.fulfill({contentType:'text/html; charset=utf-8', body:'<!doctype html><iframe id="snap" width="1200" height="800"></iframe>'});
    const file = path.resolve(root, '.' + decodeURIComponent(url.pathname));
    if (!file.startsWith(root + path.sep)) return route.abort();
    try {
      await serveFile(route, file);
    } catch {await route.fulfill({status:404,body:'Not found'});}
  });
  await page.goto(origin + '/host.html');
  corpus = await (await page.$('#snap')).contentFrame();
  await page.evaluate(() => {
    const worker = new Worker('/artifacts/newest/worker.js');
    const pending = new Map();
    worker.onmessage = event => {const reply = JSON.parse(event.data); const waiter = pending.get(reply.requestId); if (waiter) {pending.delete(reply.requestId); waiter.resolve(reply);}};
    worker.onerror = event => {for (const waiter of pending.values()) waiter.reject(new Error(event.message)); pending.clear();};
    const request = (requestId, name, json) => new Promise((resolve,reject) => {
      pending.set(requestId,{resolve,reject}); worker.postMessage(JSON.stringify({requestId,command:{name,json}}));
    });
    window.corpusRequest = (requestId, state) => request(requestId, 'worker.programAnalysis', {state});
    // The libraries an exercise gives its programs: states carry their dependencies.
    const libraries = ['Turtle','System','FetchText'];
    // Typed answer states: a Snap project from its parsed root element, Python as its main script.
    window.snapState = async (requestId, xml) => {
      const reply = await request(requestId, 'worker.parseSnapXml', {xml, tag:'project'});
      const find = value => {
        if (!value || typeof value !== 'object') return;
        if (typeof value.json === 'string' && typeof value.classSimpleName === 'string') return JSON.parse(value.json);
        for (const child of Object.values(value)) { const found = find(child); if (found !== undefined) return found; }
      };
      const [project] = find(reply.response?.result) ?? [];
      if (!project) throw new Error(`Snap XML did not parse: ${JSON.stringify(reply)}`);
      const header = new DOMParser().parseFromString(xml, 'application/xml').querySelector('headers > metaInformation');
      // Editors add the exercise's libraries to uploaded projects, recorded fixtures included.
      const recorded = header ? JSON.parse(header.textContent) : {$type:'SnapStateMetaInformation',variables:{},functions:{}};
      const metaInformation = {...recorded, availableDependencies:[...new Set([...(recorded.availableDependencies ?? []), ...libraries])]};
      return {$type:'SnapStructured',value:{$type:'Saved',model:{nodes:[{$type:'Project',element:project}]},metaInformation}};
    };
    window.pythonState = code => ({$type:'TextBased',value:{modules:[{id:{$type:'PathBased',path:'main.py'},kind:'python-module',text:code}],
      dependencies:libraries}});
  });
});
after(async () => {
  await browser?.close();
});

for (const fixture of cases) test(`native Snap! and its Python conversion draw the same: ${fixture.name}`, async () => {
  await page.evaluate(() => new Promise(resolve => {
    const frame = document.getElementById('snap');
    frame.onload = resolve;
    frame.src = '/corpus.html?' + Date.now();
  }));
  await corpus.waitForFunction(() => typeof IDE_Morph === 'function' && typeof SnapSerializer === 'function');
  const native = await corpus.evaluate(async ({name, xml}) => {
    const world = new WorldMorph(document.getElementById('world'), false);
    const ide = new IDE_Morph({noAutoFill: true, noUserSettings: true, noSprites: false});
    ide.openIn(world);
    for (let i = 0; i < 5; i++) world.doOneCycle();
    // openProjectString opens on a later step; the raw call replaces the project before it is read and run.
    ide.rawOpenProjectString(xml);
    for (let i = 0; i < 3; i++) world.doOneCycle();
    const sprite = ide.currentSprite;
    const trace = [];
    for (const [method, command] of [['forward','Forward'],['turn','Right'],['turnLeft','Left']]) {
      const original = sprite[method];
      sprite[method] = function(value) {trace.push([command, Number(value)]); return original.call(this,value);};
    }
    const errors = [];
    const handleError = Process.prototype.handleError;
    Process.prototype.handleError = function(error, element) {
      errors.push(`${error?.message ?? error} (in ${element?.selector ?? 'block'})`);
      return handleError.call(this, error, element);
    };
    ide.scene.captureGlobalSettings();
    const exported = ide.serializer.serialize(new Project(ide.scenes, ide.scene));
    const hat = sprite.scripts.children.find(child => child.selector === 'receiveGo');
    const threads = ide.stage.threads;
    const process = threads.startProcess(hat,sprite);
    try {
      for (let tick=0;tick<500 && threads.processes.includes(process);tick++) {
        threads.step(); await new Promise(resolve => setTimeout(resolve,0));
      }
    } finally { Process.prototype.handleError = handleError; }
    if (process.errorFlag || threads.processes.includes(process))
      throw new Error(`Native Snap did not complete '${name}': ${process.errorFlag ? `the script raised ${JSON.stringify(errors)}` : 'still running after 500 steps'}; trace ${JSON.stringify(trace)}`);
    return {xml:exported,trace};
  }, fixture);
  const snap = result(await page.evaluate(({id,code}) => snapState(id+'-xml',code).then(state => corpusRequest(id,state)), {id:fixture.name,code:native.xml}));
  if (fixture.unsupported) {
    assert(snap.unsupportedSource.length > 0 || snap.run.outcome !== 'Completed', fixture.name);
    assert.equal(snap.python[0], 0, fixture.name);
    return;
  }
  assert.equal(snap.run.outcome,'Completed', JSON.stringify(snap));
  // The startup run's turtle calls: module calls are logged as their command's codec, e.g. ["Forward", 100], followed by
  // their call site ({site}) where it is known, which differs between the two programs.
  const system = new Set(['Out', 'Err']);
  const commands = analysis => analysis.run.log.entries.filter(entry => Array.isArray(entry) && !system.has(entry[0]))
    .map(entry => entry.filter(part => !(part && typeof part === 'object' && 'site' in part)));
  assert.deepEqual(commands(snap),native.trace,fixture.name);
  assert.equal(snap.python[0],1, JSON.stringify(snap));
  const python = result(await page.evaluate(({id,code}) => corpusRequest(id,pythonState(code)), {id:fixture.name+'-python',code:snap.python[1]}));
  assert.deepEqual(commands(python),native.trace,`${fixture.name} via Python:\n${snap.python[1]}\nnative export:\n${native.xml}`);
});
