#!/usr/bin/env node
// Builds the CodeMirror bundle the client loads (artifacts/newest/codemirror.mjs) from the versions locked by
// package.json, so the site, deployments and browser checks run the same editor code without a module CDN.
import {build} from 'esbuild';
import path from 'node:path';
import {pathToFileURL} from 'node:url';

const root = path.resolve(import.meta.dirname, '../..');
export const codeMirrorBundle = path.join(root, 'artifacts/newest/codemirror.mjs');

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

export async function buildCodeMirror(outfile = codeMirrorBundle) {
  await build({
    stdin: {contents: Object.entries(codeMirrorExports).map(([name, names]) => `export {${names.split(' ').join(',')}} from '${name}';`).join('\n'),
      resolveDir: root},
    outfile, bundle: true, format: 'esm', platform: 'browser', minify: true, legalComments: 'eof', logLevel: 'warning'
  });
  return outfile;
}

if (import.meta.url === pathToFileURL(process.argv[1]).href) console.log(`[codemirror] built ${path.relative(root, await buildCodeMirror())}`);
