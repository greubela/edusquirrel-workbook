import {entryTexts} from './language-map-text.mjs';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import test from 'node:test';

// Scala unit tests render only placeholders for missing labels, so check here that every label the workbook chrome,
// the interaction editors and 2026GdP1 name is translated.
const root = path.resolve(import.meta.dirname, '../..');
const client = 'modules/client/src/main/scala/it/evadid/homepage/workbook';
const read = relative => fs.readFileSync(path.join(root, relative), 'utf8');
const sources = dir => fs.readdirSync(path.join(root, dir)).filter(name => name.endsWith('.scala')).map(name => read(`${dir}/${name}`));
const languages = ['de', 'en', 'dk'];
const map = (group, language) => new Map(Object.entries(entryTexts(JSON.parse(read(`resources/languageMaps/eva/${group}/map-${language}.json`))))
  .map(([key, value]) => [key.toLowerCase(), value]));
const matches = (text, pattern) => [...text.matchAll(pattern)].map(match => match[1]);

function assertTranslated(group, keys) {
  assert(keys.size > 0, `${group}: no keys found; the extraction patterns are out of date`);
  for (const language of languages) {
    const entries = map(group, language);
    for (const key of keys) assert(entries.get(key.toLowerCase())?.trim(), `${group}/${key}: missing ${language}`);
  }
}

test('2026GdP1 lesson texts and test descriptions exist in German, English and Danish', () => {
  const factory = read(`${client}/content/CreateGdp1WorkbookDraft.scala`);
  const keys = new Set([
    ...matches(factory, /key\("([A-Za-z0-9]+)"\)/g),
    ...matches(factory, /content\("([A-Za-z0-9]+)"\)/g),
    ...matches(factory, /DataTest\("([A-Za-z0-9]+)"/g),
    ...matches(factory, /sortedTest\("([A-Za-z0-9]+)"/g),
    ...matches(factory, /-> "(test[A-Za-z0-9]+)"/g),
    // Container titles and instructions built from the task name.
    ...['swap', 'bubble', 'sudoku'].flatMap(name => [`${name}Title`, `${name}Instruction`]),
    ...[1, 2, 3, 4, 5, 6, 7].flatMap(number => [`task${number}Title`, `task${number}Instruction`]),
  ]);
  assertTranslated('2026gdp1', keys);
});

const allSources = dir => fs.readdirSync(path.join(root, dir), {withFileTypes: true}).flatMap(entry =>
  entry.isDirectory() ? allSources(`${dir}/${entry.name}`) : entry.name.endsWith('.scala') ? [read(`${dir}/${entry.name}`)] : []);
// Labels named as <Enum>.<Part>("<Key>"), also in `if … then "A" else "B"`, become entries `<Part>-<Key>`.
const namedLabels = (code, enumName) => [
  ...[...code.matchAll(new RegExp(`${enumName}\\.([A-Za-z]+)\\("([A-Za-z]+)"\\)`, 'g'))].map(([, part, key]) => `${part}-${key}`),
  ...[...code.matchAll(new RegExp(`${enumName}\\.([A-Za-z]+)\\(if [^)]*? then "([A-Za-z]+)" else "([A-Za-z]+)"\\)`, 'g'))]
    .flatMap(([, part, ...keys]) => keys.map(key => `${part}-${key}`)),
];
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

// Every interaction-editor label is an entry `<Editor>-<Key>` of the one interactionEditor map. Labels are named as
// InteractionEditorLabel.<Editor>("<Key>") or through the few helpers and enums listed here; the test also rejects
// entries that nothing names, so the map holds no dead labels.
const enumCases = (source, name) => {
  const body = source.slice(source.indexOf(`enum ${name}`));
  return matches(body.slice(0, body.indexOf('\n}')), /case ([A-Za-z, ]+?)(?: extends|$)/gm).flatMap(names => names.split(',').map(n => n.trim()));
};
const editorSource = relative => read(`modules/client/src/main/scala/it/evadid/homepage/webElements/editor/${relative}`);
const coreSource = relative => read(`modules/core/shared/src/main/scala/it/evadid/workbook/${relative}`);

function interactionEditorLabels() {
  const code = scalaCode();
  const named = (editor, keys) => keys.map(key => `${editor}-${key}`);
  const component = enumCases(editorSource('code/ComponentEditor/CodeComponentLabels.scala'), 'Key').map(key =>
    ['PrivateMembers', 'StructureButtons'].includes(key) ? `ClassDiagram-${key}`
      : ['Shown', 'Hidden'].includes(key) ? `EvaEditor-${key}`
      : key === 'ClassDiagramHint' ? 'ClassDiagram-Hint' : `CodeComponentEditor-${key}`);
  const java = enumCases(editorSource('code/ComponentEditor/JavaEditor/JavaEditorLabels.scala'), 'Key').map(key =>
    key === 'Cancel' ? 'Editor-Cancel' : `JavaEditor-${key}`);
  const helpers = [
    ['MailEditor', editorSource('mailbox/MailboxEditor.scala'), /(?:labelText|action|moveAction|draftAction|draftField)\("([A-Z][A-Za-z]+)"/g],
    ['MailEditor', coreSource('interactions/emailSimulator/MailDraft.scala'), /MailDraftError\("([A-Za-z]+)"\)/g],
    ['PythonEditor', editorSource('code/uml/PythonEditor/PythonStructureDialog.scala'), /(?:labels|inputField|action)\("([A-Z][A-Za-z]+)"[),]/g],
    ['ProgramExecution', editorSource('code/EvaEditor/program/ProgrammingExecutionLabels.scala'), /label\("([A-Za-z]+)"\)/g],
    ['ClassDiagram', editorSource('code/uml/UmlDiagramLabels.scala'), /label\("([A-Za-z]+)"\)/g],
    ['BlockEditor', editorSource('code/uml/BlockEditor/BlockStructureLabels.scala'), /label\("([A-Za-z]+)"\)/g],
  ].flatMap(([editor, source, pattern]) => named(editor, matches(source, pattern)));
  return new Set([
    ...namedLabels(code, 'InteractionEditorLabel'),
    ...helpers, ...component, ...java,
    ...named('MailEditor', matches(coreSource('interactions/emailSimulator/Mail.scala'), /extends MailFolder\("([a-z][A-Za-z]*)"\)/g)
      .map(name => `Folder${name[0].toUpperCase()}${name.slice(1)}`)),
    ...named('QrEditor', enumCases(coreSource('interactions/qr/QrCodeRegion.scala'), 'QrCodeRegion').map(region => `Region${region}`)),
  ]);
}

test('interaction editor labels exist in German, English and Danish, and every entry is used', () => {
  const labels = interactionEditorLabels();
  assert(labels.size > 150, `only ${labels.size} labels found; the extraction patterns are out of date`);
  assertNamedAndUsed('interactionEditor', labels);
});
