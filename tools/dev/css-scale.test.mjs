import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import test from 'node:test';

// Spacing and corner radii come from the scales in generic/dimensions.css (docs/architecture/css-styles.md): a rule
// sets padding, margin, gap or border-radius through `--space-*` and `--radius-*`, never as a literal length in px or
// rem. Allowed besides: 0, 1px (a hairline offset), percentages (50% for a circle) and em (spacing that grows with the
// text). One pass of a regular expression over each sheet: milliseconds.
const root = path.resolve(import.meta.dirname, '../..');
const scales = 'homepage/css/generic/dimensions.css';
const sheets = dir => fs.readdirSync(path.join(root, dir), {withFileTypes: true}).flatMap(entry =>
  entry.isDirectory() ? sheets(`${dir}/${entry.name}`) : entry.name.endsWith('.css') ? [`${dir}/${entry.name}`] : []);
const declaration = /(?:^|[;{\s])((?:padding|margin|gap|row-gap|column-gap)(?:-[a-z-]+)?|border(?:-[a-z]+)*-radius)\s*:\s*([^;{}]+)/gm;
const allowed = /(?<![\w.-])-?(?:0|1px)(?![\w.])/g;
const literal = /(?<![\w-])\d*\.?\d+(?:px|rem)\b/;

/** The declarations of `css` that set spacing or a radius as a literal length, as `line: property: value`. */
export function literalLengths(css) {
  const lines = css.split('\n');
  return lines.flatMap((line, index) => [...line.matchAll(declaration)]
    .filter(([, , value]) => literal.test(value.replace(allowed, '')))
    .map(([, property, value]) => `${index + 1}: ${property}: ${value.trim()}`));
}

test('spacing and radii in the stylesheets come from the scales', () => {
  const found = sheets('homepage/css').filter(sheet => sheet !== scales)
    .flatMap(sheet => literalLengths(fs.readFileSync(path.join(root, sheet), 'utf8')).map(at => `${sheet}:${at}`));
  assert.deepEqual(found, []);
});

test('the check finds literal lengths and allows the exceptions', () => {
  assert.deepEqual(literalLengths('a { padding: 8px var(--space-sm); }\nb { border-radius: 0.5rem; }'),
    ['1: padding: 8px var(--space-sm)', '2: border-radius: 0.5rem']);
  assert.deepEqual(literalLengths('a { margin: -1px 0; gap: var(--space-md); border-radius: 50%; padding: 0.2em 1px; }'), []);
});
