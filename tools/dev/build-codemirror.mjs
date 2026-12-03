#!/usr/bin/env node
// Maintainer tool, not part of any build: regenerates the vendored CodeMirror bundle the client loads
// (resources/programs/20261203CodeMirror/codemirror.mjs) from the versions locked by package.json.
// After changing those versions, run `npm install`, then this script, and commit the bundle.
import {build} from 'esbuild';
import {mkdirSync, readFileSync, readdirSync, writeFileSync} from 'node:fs';
import path from 'node:path';
import {pathToFileURL} from 'node:url';

const root = path.resolve(import.meta.dirname, '../..');
export const codeMirrorBundle = path.join(root, 'resources/programs/20261203CodeMirror/codemirror.mjs');

// The names the client's CodeMirror facade reads from the bundle, per package.
export const codeMirrorExports = {
  '@codemirror/state': 'Compartment EditorState MapMode StateEffect StateField Text Transaction',
  '@codemirror/view': 'EditorView Decoration keymap drawSelection highlightActiveLine lineNumbers highlightActiveLineGutter ViewPlugin GutterMarker WidgetType gutter',
  '@codemirror/commands': 'defaultKeymap history historyKeymap indentLess indentMore invertedEffects',
  '@codemirror/language': 'bracketMatching foldGutter foldKeymap indentUnit indentOnInput syntaxHighlighting defaultHighlightStyle syntaxTree',
  '@codemirror/search': 'highlightSelectionMatches searchKeymap',
  '@codemirror/autocomplete': 'closeBrackets closeBracketsKeymap',
  '@codemirror/lang-python': 'python', '@codemirror/lang-sql': 'sql MySQL', '@codemirror/lang-cpp': 'cpp',
  '@codemirror/lang-java': 'java', '@codemirror/lang-javascript': 'javascript',
  '@codemirror/theme-one-dark': 'oneDark', '@replit/codemirror-indentation-markers': 'indentationMarkers'
};

// Like the other vendored programs, the bundle starts with its source and licence: every bundled package with its
// version, their copyright lines and the MIT permission notice they share.
function header(metafile) {
  const folders = new Map(Object.keys(metafile.inputs).flatMap(input => {
    const match = /^(.*node_modules\/((?:@[^/]+\/)?[^/]+))\//.exec(input);
    return match ? [[match[2], path.resolve(root, match[1])]] : [];
  }));
  const packages = [...folders].sort(([a], [b]) => a < b ? -1 : 1).map(([name, folder]) => {
    const {version, license} = JSON.parse(readFileSync(path.join(folder, 'package.json'), 'utf8'));
    const file = readdirSync(folder).find(entry => /^licen[cs]e/i.test(entry));
    const text = file ? readFileSync(path.join(folder, file), 'utf8') : '';
    const copyrights = text.split('\n').filter(line => /^copyright/i.test(line.trim())).map(line => line.trim());
    const notice = text.split(/^copyright.*$/im).at(-1).trim();
    if (license !== 'MIT' || copyrights.length === 0) throw new Error(`${name} is not MIT licensed with a copyright line`);
    return {name, version, copyrights, notice};
  });
  const notice = packages[0].notice;
  const differing = packages.find(p => p.notice.replace(/\s+/g, ' ') !== notice.replace(/\s+/g, ' '));
  if (differing) throw new Error(`${differing.name} has a different licence text; add it to the header`);
  const lines = ['CodeMirror 6 (https://codemirror.net) for EduSquirrel: the exports of the client\'s CodeMirror facade,',
    'bundled by esbuild from these npm packages with tools/dev/build-codemirror.mjs.', '',
    ...packages.map(p => `${p.name} ${p.version}`), '', 'They are distributed under the MIT License:', '',
    ...[...new Set(packages.flatMap(p => p.copyrights))].sort(), '', ...notice.split('\n')];
  return `/*\n${lines.map(line => line && '    ' + line).join('\n')}\n*/\n`;
}

export async function buildCodeMirror(outfile = codeMirrorBundle) {
  const {outputFiles: [bundle], metafile} = await build({
    stdin: {contents: Object.entries(codeMirrorExports).map(([name, names]) => `export {${names.split(' ').join(',')}} from '${name}';`).join('\n'),
      resolveDir: root},
    absWorkingDir: root, outfile, write: false, metafile: true,
    bundle: true, format: 'esm', platform: 'browser', minify: true, legalComments: 'eof', logLevel: 'warning'
  });
  mkdirSync(path.dirname(outfile), {recursive: true});
  writeFileSync(outfile, header(metafile) + bundle.text);
  return outfile;
}

if (import.meta.url === pathToFileURL(process.argv[1]).href) console.log(`[codemirror] built ${path.relative(root, await buildCodeMirror())}`);
