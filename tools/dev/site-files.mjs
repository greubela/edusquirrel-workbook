// Which file the site serves for an address: the rule homepage.htaccess applies on the webspace, for the local page
// server (serve-site.mjs) and the browser tests' routes. Every page of the client is homepage/app.html (SiteRoute).
import {createReadStream, existsSync, statSync} from 'node:fs';
import {stat} from 'node:fs/promises';
import {createServer} from 'node:http';
import {extname, resolve, sep} from 'node:path';

const mime = {'.html': 'text/html', '.htm': 'text/html', '.js': 'text/javascript', '.mjs': 'text/javascript',
  '.css': 'text/css', '.json': 'application/json', '.svg': 'image/svg+xml', '.png': 'image/png', '.jpg': 'image/jpeg',
  '.jpeg': 'image/jpeg', '.gif': 'image/gif', '.webp': 'image/webp', '.ico': 'image/x-icon', '.wasm': 'application/wasm',
  '.woff2': 'font/woff2', '.xml': 'application/xml', '.txt': 'text/plain', '.zip': 'application/zip'};

/** The content type of `file`. */
export const contentType = file => mime[extname(file).toLowerCase()] || 'application/octet-stream';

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
