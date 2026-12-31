// Which file the site serves for an address: the rule homepage.htaccess applies on the webspace, for the local page
// server (serve-site.mjs) and the browser tests' routes. Every page of the client is homepage/app.html (SiteRoute).
// Also how these servers deliver it: the content type of each file and the local page server's policy additions.
import {createReadStream, existsSync, statSync} from 'node:fs';
import {readFile, stat} from 'node:fs/promises';
import {createServer} from 'node:http';
import {extname, resolve, sep} from 'node:path';

const mime = {'.html': 'text/html', '.htm': 'text/html', '.js': 'text/javascript', '.mjs': 'text/javascript',
  '.css': 'text/css', '.json': 'application/json', '.svg': 'image/svg+xml', '.png': 'image/png', '.jpg': 'image/jpeg',
  '.jpeg': 'image/jpeg', '.gif': 'image/gif', '.webp': 'image/webp', '.ico': 'image/x-icon', '.wasm': 'application/wasm',
  '.woff2': 'font/woff2', '.xml': 'application/xml', '.txt': 'text/plain', '.zip': 'application/zip'};

/** The content type of `file`, for every server and route of tools/dev. */
export const contentType = file => mime[extname(file).toLowerCase()] || 'application/octet-stream';

/** The backend of a local run on its default port (deployment/local-test.sh, which points the pages at it). The page document's policy names only
  * the production origins; the local page server adds these to its connect-src. */
const localBackends = ['http://localhost:9000', 'http://127.0.0.1:9000'];

/** `html` with the local backends added to its Content-Security-Policy's connect-src; unchanged without one. */
export const withLocalBackends = html => html.replace(/(connect-src [^;"]*)/, `$1 ${localBackends.join(' ')}`);

/** The file below `root` that `relative` (a decoded path below the site's root, without query) names: a folder's
  * index.html, or for an address below homepage/ without file extension that names nothing, homepage/app.html.
  * Null for nothing and for paths leaving `root`. */
export function siteFile(root, relative) {
  const base = resolve(root);
  const file = resolve(base, relative);
  if (file !== base && !file.startsWith(base + sep)) return null;
  const isFile = path => existsSync(path) && statSync(path).isFile();
  if (isFile(file)) return file;
  if (existsSync(file) && isFile(resolve(file, 'index.html'))) return resolve(file, 'index.html');
  if (relative.startsWith('homepage/') && !extname(relative)) return resolve(base, 'homepage/app.html');
  return null;
}

const servedIds = new Map(), servedFiles = [];
let fileServer;

/** Answers a browser test's `route` with `file` (and `headers`), as `route.fulfill` with the file's content would, but
  * the browser reads the file from a server on 127.0.0.1 that only serves the files passed here. A fulfilled body
  * travels base64-encoded through Playwright's pipe to Chromium: there, client.js (about 70 MB), loaded by several pages
  * at once, made a write to the pipe fail (ENOBUFS), and Chromium, its pipe closed, quit in the middle of a suite.
  * Rejects, as reading it would, when `file` is no file. A document the test fulfills itself has no address, which
  * Chromium counts as public: its context needs the permission 'local-network-access' to read from this server. */
export async function serveFile(route, file, headers = {}) {
  if (!(await stat(file)).isFile()) throw new Error(`Not a file: ${file}`);
  fileServer ??= new Promise((resolveServer, reject) => {
    const server = createServer((request, response) => {
      const entry = servedFiles[Number(new URL(request.url, 'http://127.0.0.1').pathname.split('/')[1])];
      if (!entry) return void response.writeHead(404, {'content-type': 'text/plain'}).end('Not found');
      response.writeHead(200, {'content-type': contentType(entry.file), 'cache-control': 'no-cache', ...entry.headers});
      createReadStream(entry.file).on('error', () => response.destroy()).pipe(response);
    });
    server.once('error', reject);
    server.listen(0, '127.0.0.1', () => { server.unref(); resolveServer(`http://127.0.0.1:${server.address().port}`); });
  });
  const key = JSON.stringify([file, headers]);
  if (!servedIds.has(key)) servedIds.set(key, servedFiles.push({file, headers}) - 1);
  // The page keeps its own address: the browser only reads the response from the server.
  return route.continue({url: `${await fileServer}/${servedIds.get(key)}/${encodeURIComponent(file.split(sep).at(-1))}`});
}

/** Routes every request of a browser test's `target` (a Playwright page or context) to the site's files below `root`,
  * as the site serves them at `origin` + `prefix`, each through serveFile.
  * - `handle(route, url)` answers a request first: it returns its answer's promise, or undefined to leave the request to
  *   the site.
  * - `wait(url)` may return a promise the site's answer waits for, to hold a file back.
  * - `patches` maps the end of a file's path to a script added to that file's end.
  * Requests to other origins or outside `prefix` are aborted; a file that is missing is answered 404 after
  * `onMissing(url.pathname)`. */
export function routeSite(target, root, {origin = 'http://localhost:9000', prefix = '/', handle, wait,
    patches = {}, onMissing = () => {}} = {}) {
  return target.route('**/*', async route => {
    const url = new URL(route.request().url());
    const answer = handle?.(route, url);
    if (answer) return answer;
    if (url.origin !== origin || !url.pathname.startsWith(prefix)) return route.abort();
    const relative = decodeURIComponent(url.pathname.slice(prefix.length));
    if (relative.split('/').includes('..')) return route.abort();
    await wait?.(url);
    const file = siteFile(root, relative);
    const patch = Object.entries(patches).find(([end]) => url.pathname.endsWith(end))?.[1];
    try {
      if (!file) throw new Error(`Not found: ${relative}`);
      // A patched file goes through Playwright's pipe; the patched files are small.
      if (patch === undefined) return await serveFile(route, file);
      return await route.fulfill({body: (await readFile(file, 'utf8')) + patch, contentType: contentType(file)});
    } catch {
      onMissing(url.pathname);
      await route.fulfill({status: 404, body: 'Not found'});
    }
  });
}
