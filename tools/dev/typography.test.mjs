import assert from 'node:assert/strict';
import {readdir, readFile} from 'node:fs/promises';
import path from 'node:path';
import test from 'node:test';

// Font families, sizes and weights are defined once, in generic/typography.css (docs/architecture/css-styles.md);
// every other stylesheet refers to its variables.
const root = path.resolve(import.meta.dirname, '../..');
const css = path.join(root, 'homepage/css');
const definitions = path.join(css, 'generic/typography.css');
// The feedback demo keeps its own fonts (Hanken Grotesk, Anonymous Pro) and its fluid title, the one size outside the scale.
const exceptions = new Set([
  'ultrichdemo.css: font-family: var(--fd-sans)',
  'ultrichdemo.css: font-family: var(--fd-mono)',
  'ultrichdemo.css: font-size: clamp(24px, 2.6vw, 38px)',
]);

async function stylesheets(directory) {
  const files = [];
  for (const entry of await readdir(directory, {withFileTypes: true})) {
    const file = path.join(directory, entry.name);
    if (entry.isDirectory()) files.push(...await stylesheets(file));
    else if (file.endsWith('.css')) files.push(file);
  }
  return files;
}

/** Whether `value` names only typography variables or `inherit`; in the `font` shorthand, a line height may follow
  * the size after a slash. */
function usesVariables(property, value) {
  const rest = value.replace(/var\(--font-[a-z0-9-]+\)/g, '').replace(/!important/, '').trim();
  if (value.trim() === 'inherit') return true;
  if (!value.includes('var(--font-')) return false;
  return rest === '' || (property === 'font' && /^\/\s*[0-9.]+(\s|$)/.test(rest) && rest.replace(/^\/\s*[0-9.]+/, '').trim() === '');
}

test('stylesheets set fonts only through the variables of typography.css', async () => {
  const literals = [];
  for (const file of await stylesheets(css)) {
    if (file === definitions) continue;
    // @font-face declares a font's name; it is no use of one.
    const text = (await readFile(file, 'utf8')).replace(/\/\*[\s\S]*?\*\//g, '').replace(/@font-face\s*\{[^}]*\}/g, '');
    for (const [, property, value] of text.matchAll(/(?<![-\w])(font|font-size|font-family|font-weight)\s*:\s*([^;{}]+)/g)) {
      const found = `${path.relative(css, file)}: ${property}: ${value.trim()}`;
      if (!usesVariables(property, value) && !exceptions.has(found)) literals.push(found);
    }
  }
  assert.deepEqual(literals, []);
});
