// Which file the site serves for an address: the rule homepage.htaccess applies on the webspace, for the local page
// server (serve-site.mjs) and the browser tests' routes. Every page of the client is homepage/app.html (SiteRoute).
import {existsSync, statSync} from 'node:fs';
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
