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

// Core's texts are entries `Message-<Key>` (docs/architecture/messages.md#translations), named literally where they arise:
// Messages("<Key>") or MessageText.entryId("<Key>"), the ids of steps, patterns and behavior differences, the built-ins'
// meanings, the Snap blocks of timed speech and the reasons of unsupported code (the enum's case names).
const matches = (code, pattern) => [...code.matchAll(pattern)].map(found => found[1]);
// A pattern several languages share is named after the language: s"$prefix-loop-variable-kept".
const languagePrefixes = ['java', 'python', 'scala', 'arduino', 'snap'];
function namedMessages(code) {
  const ids = [...matches(code, /PipelineStepInfo\("([\w-]+)"/g), ...matches(code, /\bstep(?:\[[^\n(]*\])?\("([\w-]+)"/g),
    ...matches(code, /(?:PatternInfo|TreePattern)\("([\w-]+)"/g), ...matches(code, /\bid(?:: String)? = "([\w-]+)"/g),
    ...matches(code, /Messages\.(?:step|pattern)\("([\w-]+)"/g), ...matches(code, /UntypedWritten\(\w+, "([\w-]+)"/g),
    ...matches(code, /(?:PatternInfo\(|\bid = )s"\$(?:\{[^}]*\}|\w+)-([\w-]+)"/g).flatMap(id => languagePrefixes.map(prefix => `${prefix}-${id}`))];
  return [
    ...matches(code, /Messages\("([A-Za-z][\w-]*)"/g),
    ...matches(code, /MessageText\.entryId\("([A-Za-z][\w-]*)"/g),
    ...ids.flatMap(id => [`Step-${id}`, `Pattern-${id}`]),
    ...[...matches(code, /BehaviorDifference\("([\w-]+)"/g), ...matches(code, /Messages\.difference\("([\w-]+)"/g)].map(id => `Difference-${id}`),
    ...matches(code, /\bat\(T\.\w+, "(\w+)"\)/g).map(key => `Intrinsic-${key}`),
    ...matches(code, /untimed = Map\(([^)]*)\)/g).flatMap(pairs => matches(pairs, /"(\w+)"/g)).map(block => `SnapBlock-${block}`),
    ...matches(code, /enum UnsupportedReason[^{]*\{([\s\S]*?)\n {2}def /g).flatMap(body => matches(body, /^ {2}case ([A-Z]\w*)/gm))
      .map(reason => `Reason${reason}`)
  ].map(key => `Message-${key}`);
}

// Every interaction-editor label is an entry `<Editor>-<Key>` of the one interactionEditor map, named in code as
// InteractionEditorLabel.<Editor>("<Key>"); the test also rejects entries that nothing names, so the map holds no dead labels.
// A component shared by languages is given its language's `InteractionEditorLabel.<Editor>` and names keys of it as language("<Key>").
test('interaction editor labels exist in German, English and Danish, and every entry is used', () => {
  const code = scalaCode();
  const ofLanguage = matches(code, /\blanguage\("([A-Za-z]+)"\)/g);
  const labels = new Set([...namedLabels(code, 'InteractionEditorLabel'), ...matches(code, /InteractionEditorLabel\.([A-Za-z]+)\)/g)
    .flatMap(editor => ofLanguage.map(key => `${editor}-${key}`))]);
  assert(labels.size > 150, `only ${labels.size} labels found; the extraction patterns are out of date`);
  const messages = namedMessages(code);
  assert(messages.length > 200, `only ${messages.length} messages found; the extraction patterns are out of date`);
  const entries = map('interactionEditor', 'en');
  assertNamedAndUsed('interactionEditor', new Set([...labels, ...messages.filter(key => entries.has(key.toLowerCase()))]));
});
