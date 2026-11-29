import {entryTexts} from './language-map-text.mjs';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import test from 'node:test';

// Scala unit tests render only placeholders for missing labels, so check here that every label
// key the feedback panels, editor side panels, step-by-step panels, deferred renderings, data previews and 2026GdP1 use is translated.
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

test('feedback, step and data-preview labels exist in German, English and Danish', () => {
  const files = [
    ...sources(`${client}/htmlRenderer/controlElements/interactionInfo`),
    ...sources(`${client}/htmlRenderer/controlElements/interactionInfo/editorSidePanel`),
    ...sources(`${client}/htmlRenderer/workbookEditors`),
    ...sources(`${client}/htmlRenderer/interactionRenderer/steps`),
    read(`${client}/htmlRenderer/interactionRenderer/basic/ProgramDataPreview.scala`),
    read(`${client}/htmlRenderer/interactionRenderer/basic/HtmlProgrammingExerciseFullJavaRenderer.scala`),
    read(`${client}/htmlRenderer/interactionRenderer/turtleStitch/HtmlTurtleRecreateShapeRenderer.scala`),
    read('modules/client/src/main/scala/it/evadid/homepage/webElements/basic/DeferredRendering.scala'),
  ].join('\n');
  const keys = new Set([
    ...matches(files, /"basic\/([A-Za-z]+)"/g),
    // Keys passed to label helpers or returned as status/tone keys.
    ...matches(files, /(?:text|label)\("([A-Za-z]+)"\)/g),
    ...matches(files, /=> "((?:grading|scaffolding|requestScaffolding|textGrading)[A-Za-z]*)"/g),
    ...matches(files, /Tone\("[a-z]+", FeedbackIcon\.[A-Za-z]+, "([A-Za-z]+)"\)/g),
  ]);
  assertTranslated('basic', keys);
});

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

// Every interaction-editor label is an entry `<Editor>-<Key>` of the one interactionEditor map. Labels are named as
// InteractionEditorLabel.<Editor>("<Key>") or through the few helpers and enums listed here; the test also rejects
// entries that nothing names, so the map holds no dead labels.
const allSources = dir => fs.readdirSync(path.join(root, dir), {withFileTypes: true}).flatMap(entry =>
  entry.isDirectory() ? allSources(`${dir}/${entry.name}`) : entry.name.endsWith('.scala') ? [read(`${dir}/${entry.name}`)] : []);
const enumCases = (source, name) => {
  const body = source.slice(source.indexOf(`enum ${name}`));
  return matches(body.slice(0, body.indexOf('\n}')), /case ([A-Za-z, ]+?)(?: extends|$)/gm).flatMap(names => names.split(',').map(n => n.trim()));
};
const editorSource = relative => read(`modules/client/src/main/scala/it/evadid/homepage/webElements/editor/${relative}`);
const coreSource = relative => read(`modules/core/shared/src/main/scala/it/evadid/workbook/${relative}`);

function interactionEditorLabels() {
  const code = [...allSources('modules/client/src/main/scala'), ...allSources('modules/core/shared/src/main/scala')].join('\n');
  const named = (editor, keys) => keys.map(key => `${editor}-${key}`);
  const java = enumCases(editorSource('code/JavaEditor/JavaEditorLabels.scala'), 'Key').map(key =>
    ['ShowClasses', 'HideClasses'].includes(key) ? `ClassDiagram-${key}` : key === 'ClassDiagram' ? 'ClassDiagram-Title'
      : key === 'ClassDiagramHint' ? 'ClassDiagram-Hint' : key === 'Cancel' ? 'Editor-Cancel' : `JavaEditor-${key}`);
  const helpers = [
    ['MailEditor', editorSource('mailbox/MailboxEditor.scala'), /(?:labelText|action|moveAction|draftAction|draftField)\("([A-Z][A-Za-z]+)"/g],
    ['MailEditor', coreSource('interactions/emailSimulator/MailDraft.scala'), /MailDraftError\("([A-Za-z]+)"\)/g],
    ['PythonEditor', editorSource('code/PythonEditor/PythonComponentEditor.scala'), /(?:labels|inputField|open)\("([A-Z][A-Za-z]+)"[),]/g],
    ['ProgramExecution', editorSource('code/program/ProgrammingExecutionLabels.scala'), /label\("([A-Za-z]+)"\)/g],
    ['ClassDiagram', editorSource('code/EvaEditor/uml/UmlStructureSelector.scala'), /label\("([A-Za-z]+)"\)/g],
  ].flatMap(([editor, source, pattern]) => named(editor, matches(source, pattern)));
  return new Set([
    ...[...code.matchAll(/InteractionEditorLabel\.([A-Za-z]+)\("([A-Za-z]+)"\)/g)].map(([, editor, key]) => `${editor}-${key}`),
    ...[...code.matchAll(/InteractionEditorLabel\.([A-Za-z]+)\(if [^)]*? then "([A-Za-z]+)" else "([A-Za-z]+)"\)/g)]
      .flatMap(([, editor, ...keys]) => named(editor, keys)),
    ...helpers, ...java,
    ...named('PythonEditor', ['ModeFunction', 'ModeClass', 'ModeFull']),
    ...named('MailEditor', matches(coreSource('interactions/emailSimulator/Mail.scala'), /extends MailFolder\("([a-z][A-Za-z]*)"\)/g)
      .map(name => `Folder${name[0].toUpperCase()}${name.slice(1)}`)),
    ...named('QrEditor', enumCases(coreSource('interactions/qr/QrCodeRegion.scala'), 'QrCodeRegion').map(region => `Region${region}`)),
  ]);
}

test('interaction editor labels exist in German, English and Danish, and every entry is used', () => {
  const labels = interactionEditorLabels();
  assert(labels.size > 150, `only ${labels.size} labels found; the extraction patterns are out of date`);
  assertTranslated('interactionEditor', labels);
  const used = new Set([...labels].map(label => label.toLowerCase()));
  const unused = [...map('interactionEditor', 'en').keys()].filter(key => !used.has(key));
  assert.deepEqual(unused, [], 'interactionEditor entries that no code names');
});
