import {entryTexts} from './language-map-text.mjs';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import test from 'node:test';

// Scala unit tests render only placeholders for missing labels, so check here that every label the workbook chrome and
// the interaction editors name is translated.
const root = path.resolve(import.meta.dirname, '../..');
const read = relative => fs.readFileSync(path.join(root, relative), 'utf8');
const languages = ['de', 'en', 'dk'];
const map = (group, language) => new Map(Object.entries(entryTexts(JSON.parse(read(`resources/languageMaps/eva/${group}/map-${language}.json`))))
  .map(([key, value]) => [key.toLowerCase(), value]));

function assertTranslated(group, keys) {
  assert(keys.size > 0, `${group}: no keys found; the extraction patterns are out of date`);
  for (const language of languages) {
    const entries = map(group, language);
    for (const key of keys) assert(entries.get(key.toLowerCase())?.trim(), `${group}/${key}: missing ${language}`);
  }
}

const allSources = dir => fs.readdirSync(path.join(root, dir), {withFileTypes: true}).flatMap(entry =>
  entry.isDirectory() ? allSources(`${dir}/${entry.name}`) : entry.name.endsWith('.scala') ? [read(`${dir}/${entry.name}`)] : []);
// Labels are LanguageMapContentIds named as <Enum>.<Part>("<Key>"); each becomes the entry `<Part>-<Key>`.
const namedLabels = (code, enumName) => [...code.matchAll(new RegExp(`\\b${enumName}\\.([A-Za-z]+)\\("([A-Za-z]+)"\\)`, 'g'))]
  .map(([, part, key]) => `${part}-${key}`);
function assertNamedAndUsed(group, labels) {
  assertTranslated(group, labels);
  const used = new Set([...labels].map(label => label.toLowerCase()));
  assert.deepEqual([...map(group, 'en').keys()].filter(key => !used.has(key)), [], `${group} entries that no code names`);
}
const scalaCode = () => [...allSources('modules/client/src/main/scala'), ...allSources('modules/core/shared/src/main/scala')].join('\n');

test('workbook chrome labels exist in German, English and Danish, and every basic entry is used', () => {
  const labels = new Set(namedLabels(scalaCode(), 'WorkbookLabel'));
  assert(labels.size > 50, `only ${labels.size} labels found; the extraction patterns are out of date`);
  assertNamedAndUsed('basic', labels);
});

// Every interaction-editor label is an entry `<Editor>-<Key>` of the one interactionEditor map, named in code as
// InteractionEditorLabel.<Editor>("<Key>"); the test also rejects entries that nothing names, so the map holds no dead labels.
test('interaction editor labels exist in German, English and Danish, and every entry is used', () => {
  const labels = new Set(namedLabels(scalaCode(), 'InteractionEditorLabel'));
  assert(labels.size > 150, `only ${labels.size} labels found; the extraction patterns are out of date`);
  assertNamedAndUsed('interactionEditor', labels);
});
