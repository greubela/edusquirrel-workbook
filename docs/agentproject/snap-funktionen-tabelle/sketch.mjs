// Renders design sketches of Snap function layouts with the bundled TurtleStitch editor.
// Usage: node sketch.mjs <repo root> <xml dir> <out dir>
import {chromium} from 'playwright';
import fs from 'node:fs/promises';
import path from 'node:path';

const [root, xmlDir, outDir] = process.argv.slice(2);
const origin = 'http://localhost:9000';
const base = '/resources/programs/20260212TurtleStitch/';
const scripts = ["adjusted/adjustedMorphic.js", "turtlestitchsrc/symbols.js", "turtlestitchsrc/widgets.js",
  "turtlestitchsrc/blocks.js", "turtlestitchsrc/threads.js", "adjusted/adjustedObjects.js",
  "turtlestitchsrc/scenes.js", "turtlestitchsrc/gui.js", "turtlestitchsrc/paint.js",
  "turtlestitchsrc/lists.js", "turtlestitchsrc/byob.js", "turtlestitchsrc/tables.js",
  "turtlestitchsrc/sketch.js", "turtlestitchsrc/video.js", "turtlestitchsrc/maps.js",
  "turtlestitchsrc/extensions.js", "turtlestitchsrc/xml.js", "turtlestitchsrc/store.js",
  "turtlestitchsrc/locale.js", "turtlestitchsrc/cloud.js", "turtlestitchsrc/api.js",
  "turtlestitchsrc/embroider.js", "adjusted/lang-de.js"];
const W = 1280, H = 760;
const html = `<!doctype html><html><head><meta charset="utf-8"><style>body{margin:0}</style></head><body><canvas id="world" width="${W}" height="${H}"></canvas>
<script>window.base_prog_dir = '${base}';</script>
${scripts.map(s => `<script src="${base}${s}"></script>`).join('\n')}</body></html>`;

const browser = await chromium.launch({executablePath: '/opt/pw-browsers/chromium'});
const page = await browser.newPage({viewport: {width: W, height: H}, deviceScaleFactor: 2});
page.on('pageerror', e => console.log('pageerror', e.message));
await page.route('**/*', async route => {
  const url = new URL(route.request().url());
  if (url.origin !== origin) return route.abort();
  if (url.pathname === '/sketch.html') return route.fulfill({contentType: 'text/html; charset=utf-8', body: html});
  const file = path.resolve(root, '.' + decodeURIComponent(url.pathname));
  try { return route.fulfill({body: await fs.readFile(file), contentType: file.endsWith('.js') ? 'text/javascript; charset=utf-8' : undefined}); }
  catch { return route.fulfill({status: 404, body: ''}); }
});

async function open(xml) {
  await page.goto(origin + '/sketch.html');
  await page.waitForFunction(() => typeof IDE_Morph === 'function' && typeof SnapSerializer === 'function');
  await page.evaluate(xml => {
    SnapTranslator.language = 'de';
    window.world = new WorldMorph(document.getElementById('world'), false);
    window.ide = new IDE_Morph({noAutoFill: true, noUserSettings: true});
    ide.openIn(world);
    ide.rawOpenProjectString(xml);
    ide.setStageExtent(new Point(1, 1));
    ide.toggleStageSize(true, 0.0001);
    ide.fixLayout();
    for (let i = 0; i < 5; i++) world.doOneCycle();
    world.children.filter(m => m instanceof DialogBoxMorph).forEach(m => m.destroy());
    world.doOneCycle();
  }, xml);
}

/** Lays the program out: variant = today | list | grid | columns | folded. Returns scriptsPicture as data URL. */
async function layout(variant, options = {}) {
  return page.evaluate(([variant, options]) => {
    const sprite = ide.currentSprite, scripts = sprite.scripts;
    const gap = 28, pad = 20;
    const defs = ide.stage.globalBlocks.concat(sprite.customBlocks || []);
    const mains = scripts.children.filter(c => c instanceof BlockMorph);
    const folded = variant === 'folded';
    const tiles = mains.concat(variant === 'today' ? [] : defs.map(d => {
      const hat = new PrototypeHatBlockMorph(d);
      if (!folded && d.body) hat.nextBlock(d.body.expression.fullCopy());
      scripts.add(hat);
      if (folded && d.body) {
        const count = d.body.expression.allChildren().filter(m => m instanceof BlockMorph && !(m instanceof ReporterBlockMorph)).length;
        const c = new StringMorph('▸ ' + count + ' Blöcke', 12, null, true, false, false, null, null, new Color(200, 200, 200));
        hat.label = c; scripts.add(c);
      }
      return hat;
    }));
    tiles.forEach(t => t.fixLayout && t.fixLayout());
    const origin = scripts.topLeft().add(new Point(pad, pad));
    const size = t => { const b = t.fullBounds(); const w = b.width() + (t.label ? t.label.width() + 10 : 0); return [w, b.height()]; };
    const put = (t, x, y) => { t.setPosition(origin.add(new Point(x, y))); if (t.label) t.label.setPosition(new Point(t.fullBounds().right() + 10, t.fullBounds().center().y - t.label.height() / 2 + 6)); };
    if (variant === 'today' || variant === 'list') {
      let y = 0; tiles.forEach(t => { put(t, 0, y); y += size(t)[1] + gap; });
    } else if (variant === 'grid') {
      const n = options.columns || 3;
      const colW = [], rowH = [];
      tiles.forEach((t, i) => { const [w, h] = size(t); colW[i % n] = Math.max(colW[i % n] || 0, w); rowH[Math.floor(i / n)] = Math.max(rowH[Math.floor(i / n)] || 0, h); });
      tiles.forEach((t, i) => {
        const x = colW.slice(0, i % n).reduce((a, b) => a + b + gap * 1.5, 0);
        const y = rowH.slice(0, Math.floor(i / n)).reduce((a, b) => a + b + gap, 0);
        put(t, x, y);
      });
    } else { // columns flow (also folded)
      const maxH = options.height || 520;
      let x = 0, y = 0, colW = 0;
      tiles.forEach(t => {
        const [w, h] = size(t);
        if (y > 0 && y + h > maxH) { x += colW + gap * 1.5; y = 0; colW = 0; }
        put(t, x, y); y += h + gap; colW = Math.max(colW, w);
      });
    }
    scripts.adjustBounds && scripts.adjustBounds();
    for (let i = 0; i < 3; i++) world.doOneCycle();
    const pic = scripts.scriptsPicture();
    return pic.toDataURL('image/png');
  }, [variant, options]);
}

async function savePicture(dataUrl, file) {
  await fs.writeFile(file, Buffer.from(dataUrl.split(',')[1], 'base64'));
}

async function editorShot(file) {
  // The visible editor: palette plus scripts pane, as a student sees it without scrolling.
  const box = await page.evaluate(() => {
    const b = ide.spriteEditor.bounds; const p = ide.palette.bounds;
    return {x: p.left(), y: b.top(), width: b.right() - p.left(), height: b.height()};
  });
  await page.screenshot({path: file, clip: box});
}

await fs.mkdir(outDir, {recursive: true});
for (const name of ['klein', 'gross']) {
  const xml = await fs.readFile(path.join(xmlDir, name + '.xml'), 'utf8');
  for (const [variant, options] of [['today', {}], ['list', {}], ['grid', {columns: name === 'klein' ? 3 : 4}], ['columns', {height: 560}], ['folded', {height: 560}]]) {
    await open(xml);
    const pic = await layout(variant, options);
    await savePicture(pic, path.join(outDir, `${name}-${variant}-gesamt.png`));
    await page.evaluate(() => { ide.spriteEditor.scrollX(ide.spriteEditor.left() - ide.spriteEditor.contents.left()); ide.spriteEditor.scrollY(ide.spriteEditor.top() - ide.spriteEditor.contents.top()); for (let i = 0; i < 3; i++) world.doOneCycle(); });
    await editorShot(path.join(outDir, `${name}-${variant}-editor.png`));
    console.log('done', name, variant);
  }
  // Today, with one definition open in Snap's block editor dialog.
  await open(xml);
  await page.evaluate(() => {
    const sprite = ide.currentSprite; const defs = ide.stage.globalBlocks.concat(sprite.customBlocks || []);
    const def = defs.find(d => /haus|reihe/.test(d.spec)) || defs[0];
    const editor = new BlockEditorMorph(def, sprite); editor.popUp();
    editor.setPosition(ide.spriteEditor.topLeft().add(new Point(260, 40)));
    for (let i = 0; i < 5; i++) world.doOneCycle();
  });
  await editorShot(path.join(outDir, `${name}-today-dialog.png`));
}
await browser.close();
