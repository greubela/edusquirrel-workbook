import assert from 'node:assert/strict';
import {access, readdir, readFile} from 'node:fs/promises';
import path from 'node:path';
import {fileURLToPath, pathToFileURL} from 'node:url';
import test from 'node:test';
import {createHash} from 'node:crypto';
import {runInNewContext} from 'node:vm';
import {siteFile, withLocalBackends} from './site-files.mjs';

const root = path.resolve(import.meta.dirname, '../..');
const sitePages = 'modules/client/src/main/scala/it/evadid/homepage/control/startup/SitePages.scala';
async function filesBelow(directory, extension) {
  const files = [];
  for (const entry of await readdir(directory, {withFileTypes:true})) {
    const file = path.join(directory, entry.name);
    if (entry.isDirectory()) files.push(...await filesBelow(file, extension));
    else if (file.endsWith(extension)) files.push(file);
  }
  return files;
}
function localPath(href, from) {
  const url=new URL(href,pathToFileURL(from));
  return url.protocol==='file:' ? fileURLToPath(url) : null;
}

test('the pages\' stylesheets and their local imports all resolve to existing CSS files', async () => {
  const visited=new Set();
  async function check(file) {
    if (visited.has(file)) return;
    visited.add(file);
    await access(file);
    assert.equal(path.extname(file),'.css');
    const css=await readFile(file,'utf8');
    for (const match of css.matchAll(/@import\s+(?:url\(\s*['"]?([^'"\)]+)['"]?\s*\)|['"]([^'"]+)['"])\s*;/g)) {
      const imported=localPath(match[1] || match[2],file);
      if (imported) await check(imported);
    }
  }
  // The stylesheets, relative to the site's root: the start image's in the page document, the pages' own where the client
  // starts them.
  for (const source of ['homepage/app.html',sitePages]) {
    const text=await readFile(path.join(root,source),'utf8');
    const stylesheets=[...text.matchAll(/"((?:homepage|resources)\/[^"]+\.css)"/g)].map(match=>match[1]);
    assert(stylesheets.length>0, `discover the stylesheets of ${source}`);
    for (const stylesheet of stylesheets) await check(path.join(root,stylesheet));
  }
});

test('the page document allows exactly its inline script, which finds the site root before anything loads', async () => {
  const html=await readFile(path.join(root,'homepage/app.html'),'utf8');
  const scripts=[...html.matchAll(/<script>(.*?)<\/script>/gs)].map(match=>match[1]);
  assert.equal(scripts.length,1);
  const hash=createHash('sha256').update(scripts[0]).digest('base64');
  assert.match(html,new RegExp(`script-src [^;]*'sha256-${hash.replace(/[+/]/g,'\\$&')}'`));
  for (const [address,base] of [['/homepage/editor/eva/','/'],['/edusquirrel/homepage/workbook/monks','/edusquirrel/'],
    ['/edusquirrel-workbook/homepage/workbook/','/edusquirrel-workbook/']]) {
    let inserted;
    const element={};
    runInNewContext(scripts[0],{location:{pathname:address},Object,document:{createElement:()=>element,head:{prepend:value=>inserted=value}}});
    assert.equal(inserted.href,base,address);
  }
  assert(html.indexOf('<script>')<html.indexOf('data-eva-client'),'the base comes before the client');
});

test('only the local page server lets the page document reach a local backend', async () => {
  const html=await readFile(path.join(root,'homepage/app.html'),'utf8');
  const connectSrc=page=>page.match(/connect-src ([^;"]*)/)[1].split(' ');
  assert(!connectSrc(html).some(origin=>/localhost|127\.0\.0\.1/.test(origin)),'the production policy names no local origin');
  assert(connectSrc(withLocalBackends(html)).includes('http://localhost:9000'));
});

test('addresses below homepage/ without a file open the page document; files and other paths stay as they are', () => {
  const app=path.join(root,'homepage/app.html');
  for (const address of ['homepage/workbook/monks/','homepage/editor/eva','homepage/monksWorkbook/','homepage/workbook/'])
    assert.equal(siteFile(root,address),app,address);
  assert.equal(siteFile(root,'homepage/'),path.join(root,'homepage/index.html'));
  assert.equal(siteFile(root,'homepage/css/site-page.css'),path.join(root,'homepage/css/site-page.css'));
  for (const address of ['homepage/css/missing.css','resources/missing/','../outside'])
    assert.equal(siteFile(root,address),null,address);
});
