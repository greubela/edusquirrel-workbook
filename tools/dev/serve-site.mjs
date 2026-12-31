#!/usr/bin/env node
// Serves a site folder (the repository or an assembled _site/) at http://127.0.0.1:PORT/, with the page addresses of
// homepage/app.html and its policy allowing a local backend (site-files.mjs). Only on 127.0.0.1: the repository root also holds deployment/secrets/.
//
//   node tools/dev/serve-site.mjs [folder] [--port N]
import {createReadStream, readFileSync} from 'node:fs';
import {createServer} from 'node:http';
import {contentType, siteFile, withLocalBackends} from './site-files.mjs';

const args = process.argv.slice(2);
const portAt = args.indexOf('--port');
const port = portAt >= 0 ? Number(args[portAt + 1]) : 8000;
const root = args.find((arg, i) => !arg.startsWith('--') && i !== portAt + 1) ?? '.';

createServer((request, response) => {
  let relative;
  try { relative = decodeURIComponent(new URL(request.url, 'http://localhost').pathname).slice(1); }
  catch { relative = null; }
  const file = relative === null ? null : siteFile(root, relative);
  if (!file) {
    response.writeHead(404, {'content-type': 'text/plain'}).end('Not found');
    return;
  }
  response.writeHead(200, {'content-type': contentType(file), 'cache-control': 'no-cache'});
  if (file.endsWith('.html')) response.end(withLocalBackends(readFileSync(file, 'utf8')));
  else createReadStream(file).pipe(response);
}).listen(port, '127.0.0.1', () => console.log(`serving ${root} at http://127.0.0.1:${port}/`));
