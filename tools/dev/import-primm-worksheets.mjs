// Imports the PRIMM Python course (Git submodule resources/programs/20260223MaxDrostePrimm) into the native workbook:
// the German language map resources/languageMaps/eva/primmPythonWorkbook/map-de.json (programs in map-universal.json;
// the English and Danish maps are translated from the German one by hand), the course structure
// modules/client/.../content/wip/PrimmPythonCourse.scala and the pictures in resources/workbookresources/primmPython/.
// The worksheet files are read as data (their object literal is parsed, never run). Texts are kept word for word;
// the changes the embedded editor requires are listed in `adaptations` below. Edit this importer, not its outputs:
//   node tools/dev/import-primm-worksheets.mjs
import fs from 'node:fs';
import path from 'node:path';

const root = path.resolve(import.meta.dirname, '../..');
const source = path.join(root, 'resources/programs/20260223MaxDrostePrimm');
const group = 'primmPythonWorkbook';
const imageDirectory = 'primmPython';

/** The course as Max's index.htm loads it: file and the stem of its language-map keys and element IDs. */
export const sheets = [
  ['python_intro/01_Einstieg.js', 'einstieg'],
  ['python_intro/02_Turtle_Einstieg.js', 'turtleEinstieg'],
  ['python_intro/03_Turtle_Schleifen_While.js', 'turtleWhile'],
  ['python_intro/04_Turtle_Schleifen_For.js', 'turtleFor'],
  ['python_intro/05_Turtle_Verzweigungen.js', 'turtleVerzweigungen'],
  ['python_intro/06_Verzweigungen.js', 'verzweigungen'],
  ['python_intro/07_Funktionen.js', 'funktionen'],
  ['python_intro/08_Listen.js', 'listen'],
];

// ---- reading the worksheet files as data

export function parseWorksheet(text) {
  const start = text.indexOf('worksheets.push(');
  if (start < 0) throw new Error('No worksheets.push(...) found');
  let i = start + 'worksheets.push('.length;
  const fail = what => { throw new Error(`${what} at ${i}: ${text.slice(i, i + 40)}`); };
  const space = () => {
    for (;;) {
      while (i < text.length && /\s/.test(text[i])) i++;
      if (text.startsWith('//', i)) while (i < text.length && text[i] !== '\n') i++;
      else if (text.startsWith('/*', i)) i = text.indexOf('*/', i) + 2;
      else return;
    }
  };
  const string = () => {
    const quote = text[i++];
    let out = '';
    while (text[i] !== quote) {
      if (i >= text.length) fail('Unterminated string');
      if (quote === '`' && text.startsWith('${', i)) fail('Template expression');
      if (text[i] === '\\') {
        const escaped = text[i + 1];
        i += 2;
        if (escaped === 'u') { out += String.fromCharCode(parseInt(text.substr(i, 4), 16)); i += 4; }
        else out += {n: '\n', t: '\t', r: '\r', '\n': ''}[escaped] ?? escaped;
      } else out += text[i++];
    }
    i++;
    return out;
  };
  const value = () => {
    space();
    const c = text[i];
    if (c === '{' || c === '[') {
      i++;
      const object = c === '{', result = object ? {} : [];
      for (;;) {
        space();
        if (text[i] === (object ? '}' : ']')) { i++; return result; }
        if (object) {
          let key;
          if (text[i] === '"' || text[i] === "'") key = string();
          else { key = (/^[A-Za-z_$][\w$]*/.exec(text.slice(i)) ?? fail('Key'))[0]; i += key.length; }
          space();
          if (text[i++] !== ':') fail('Expected :');
          result[key] = value();
        } else result.push(value());
        space();
        if (text[i] === ',') i++;
      }
    }
    if (c === '"' || c === "'" || c === '`') {
      let joined = string();
      space();
      while (text[i] === '+') { i++; space(); joined += string(); space(); }
      return joined;
    }
    const literal = /^(true|false|null|-?\d+(\.\d+)?)/.exec(text.slice(i)) ?? fail('Unexpected value');
    i += literal[0].length;
    return JSON.parse(literal[0]);
  };
  return value();
}

// ---- HTML to Markdown

const entities = {nbsp: ' ', gt: '>', lt: '<', amp: '&', quot: '"', apos: "'"};
const decode = text => text.replace(/&(\w+);/g, (all, name) => entities[name] ?? all);

/** A small HTML tree of the authored subset: elements, and `<` that starts no tag is text. */
function parseHtml(html) {
  const rootNode = {tag: 'root', attributes: '', children: []};
  const stack = [rootNode];
  const tagPattern = /<(\/?)([A-Za-z][\w-]*)([^>]*?)(\/?)>/y;
  let i = 0, textStart = 0;
  const flush = end => { if (end > textStart) stack.at(-1).children.push(decode(html.slice(textStart, end))); };
  while (i < html.length) {
    if (html[i] === '<') {
      tagPattern.lastIndex = i;
      const match = tagPattern.exec(html);
      if (match) {
        flush(i);
        const [all, closing, name, attributes, selfClosing] = match;
        const tag = name.toLowerCase();
        if (closing) {
          const open = stack.findLastIndex(node => node.tag === tag);
          if (open > 0) stack.length = open;
        } else {
          const node = {tag, attributes, children: []};
          stack.at(-1).children.push(node);
          if (!selfClosing && !['br', 'img', 'hr'].includes(tag)) stack.push(node);
        }
        i += all.length;
        textStart = i;
        continue;
      }
    }
    i++;
  }
  flush(html.length);
  return rootNode;
}

const attribute = (node, name) => new RegExp(`${name}\\s*=\\s*(["'])(.*?)\\1`).exec(node.attributes)?.[2];
const classes = node => (attribute(node, 'class') ?? '').split(/\s+/);
/** Variants for other programming languages are dropped until the workbook offers them. */
const otherLanguage = node => classes(node).some(name => name.startsWith('task-language-') && name !== 'task-language-python');
const plainText = node => typeof node === 'string' ? node : otherLanguage(node) ? '' : node.children.map(plainText).join('');
const elements = node => node.children.filter(child => typeof child !== 'string');
/** The rows of a table, each its cells; cells standing outside a row (Max's grade table misses one `<tr>`) form a row. */
const tableRows = node => elements(node).flatMap(child => ['thead', 'tbody'].includes(child.tag) ? tableRows(child) : [child])
  .reduce((rows, child) => child.tag === 'tr' ? [...rows, elements(child)]
    : rows.length && rows.at(-1).loose ? [...rows.slice(0, -1), Object.assign([...rows.at(-1), child], {loose: true})]
    : [...rows, Object.assign([child], {loose: true})], []);
/** Markdown expresses a table only with one header row on top and no row headers below it. */
const markdownTable = node => {
  const [head, ...body] = tableRows(node);
  return !!head && head.every(cell => cell.tag === 'th') && body.every(row => row.every(cell => cell.tag === 'td'));
};
/** Whether the text holds a picture or a table Markdown cannot express. */
const notMarkdown = node => typeof node !== 'string' &&
  (['img', 'figure'].includes(node.tag) || (node.tag === 'table' && !markdownTable(node)) || node.children.some(notMarkdown));

function markdown(node, list = null) {
  if (typeof node === 'string') return node.replace(/\s*\n\s*/g, ' ');
  if (otherLanguage(node)) return '';
  const inner = () => node.children.map(child => markdown(child)).join('');
  switch (node.tag) {
    case 'code': {
      const code = plainText(node);
      const fence = code.includes('`') ? '``' : '`';
      return code.trim() ? `${fence}${code}${fence}` : '';
    }
    case 'pre': return `\n\n\`\`\`python\n${plainText(node).replace(/\n+$/, '')}\n\`\`\`\n\n`;
    case 'strong': case 'b': return `**${inner().trim()}**`;
    case 'em': case 'i': return `*${inner().trim()}*`;
    case 'br': return '  \n';
    case 'p': case 'div': return `\n\n${inner().trim()}\n\n`;
    case 'a': {
      const target = attribute(node, 'href') ?? '';
      return target.startsWith('http') ? `[${inner().replace(/[[\]]/g, '\\$&')}](${target})` : inner();
    }
    case 'table': {
      const cell = node => markdown(node).trim().replace(/\|/g, '\\|');
      const [head, ...body] = tableRows(node).map(row => `| ${row.map(cell).join(' | ')} |`);
      const columns = tableRows(node)[0].length;
      return `\n\n${[head, `|${' --- |'.repeat(columns)}`, ...body].join('\n')}\n\n`;
    }
    case 'ol': case 'ul':
      return '\n\n' + node.children.filter(child => typeof child !== 'string')
        .map((child, index) => `${node.tag === 'ol' ? `${index + 1}.` : '-'} ${markdown(child).trim()}`).join('\n') + '\n\n';
    default: return inner();
  }
}

const unknownCopyright = {licence: 'unknown', author: 'unknown'};

/** The image entry of the course's picture `file`, which it copies to the workbook resources. */
function imageEntry(file, caption, copyright) {
  copyImage(file);
  return {image: `${imageDirectory}/${file}`, ...(caption === undefined ? {} : {caption}), copyright};
}

/** A language-map value: Markdown. A picture is an image entry of its own and a table must be one Markdown can express
  * (see docs/architecture/language-maps.md), so a text holding another fails the import. */
export function content(html) {
  const tree = parseHtml(html);
  if (notMarkdown(tree)) throw new Error(`A picture or a table Markdown cannot express: ${html.slice(0, 80)}`);
  const text = markdown(tree).replace(/[ \t]+\n/g, match => match.endsWith('  \n') ? '  \n' : '\n')
    .replace(/\n{3,}/g, '\n\n').trim();
  return /[*`\[\n]/.test(text) ? {markdown: text} : text;
}

// ---- adaptations to the embedded editor

/** Max's own environment (Visual Studio Code, Thonny, `mainloop`) is replaced by the editor in the workbook. */
const runInstruction = /^Führen Sie den Code in einem Python-Interpreter aus\./;
const copyInstruction = /^<a href="#worksheet-code">Kopieren Sie den Code/;
const starterSentence = / ?<i>Hinweis: (In den Hinweisen finden Sie eine Starthilfe, die Sie kopieren können|Sie finden in den Hinweisen eine Starthilfe, die Sie kopieren können)\.<\/i>/;
const starterReplacement = ' <i>Hinweis: Der Editor enthält bereits eine Starthilfe.</i>';
/** Max's hints of programming tasks give way to the editor's AI hints; sentences pointing to them go. */
const hintSentence = / Sie finden alle Varianten in den Hinweisen\./;
const withoutMainloop = code => code.replace(/\n*mainloop\(\)\s*$/, '').replace(/\s*$/, '\n');
/** Starter code in Max's first hint of a programming task, with its indentation repaired where it is broken. */
const starter = subtask => {
  const first = subtask.hints?.[0] ?? '';
  const match = /^<pre>([\s\S]*)<\/pre>$/.exec(first.trim());
  return match ? withoutMainloop(decode(match[1]).replace('\n     pendown()', '\n        pendown()')) : null;
};
/** Input with `input()` is not supported yet: a program reads a fixed value instead, and the note `inputNote` tells
  * learners where to change it. Subtasks that need input are marked by a ToDo. */
const fixedInputs = {verzweigungen: ['input("Gib hier einen Wochentag ein:")', '"Montag"']};
const needsInput = new Set(['verzweigungenT2S0', 'verzweigungenT4S0', 'verzweigungenT4S1', 'verzweigungenT4S2', 'verzweigungenT4S3',
  'funktionenT3S3']);
const withFixedInput = (stem, code) => {
  const [call, value] = fixedInputs[stem] ?? ['', ''];
  const fixed = call ? code.replace(call, value) : code;
  if (fixed.includes('input(')) throw new Error(`${stem}: the program reads input`);
  return fixed;
};
/** Instructions to run or test code get an editor, starting from the worksheet's program. */
const runsCode = text => /ausführen|Führen Sie den Code|Testen Sie/.test(text);

/** Texts of the worksheets that do not fit their program (copied from another task, or naming a line or input the
  * program does not have here), replaced by texts that do; the English and Danish maps follow by hand. */
const corrections = {
  // Hints copied from turtleWhileT3S1 (`laenge` + 10); the task asks about the colour "green".
  turtleWhileT3S0Hint0: {markdown: 'Überlegen Sie, wofür die Funktion `pencolor()` in Zeile 3 zuständig ist.'},
  turtleWhileT3S0Hint1: 'Ändert sich durch die neue Farbe auch die Form der Zeichnung, also die Länge und Richtung der Linien?',
  // These programs have no variable `laenge` (copied from turtleWhileT0S1Hint2).
  turtleForT0S1Hint2: {markdown: 'Achten Sie besonders auf die Schleife und darauf, was `write(i)` bei jedem Durchlauf schreibt.'},
  turtleVerzweigungenT0S0Hint2: {markdown: 'Achten Sie besonders auf die Schleife und darauf, wie die Bedingung in Zeile 8 bei jedem Durchlauf die Stiftfarbe festlegt.'},
  // Hint copied from turtleWhileT3S2 (`laenge` + 10); the task asks about `range(5,10)`.
  turtleForT3S2Hint0: {markdown: 'Überlegen Sie, welche Werte die Variable `i` bei `range(5,10)` annimmt, wie oft die Schleife dadurch durchlaufen wird und welche Zahlen `write(i)` schreibt.'},
  // The task compares `if` with `elif`, which stands in line 4; hints and sentence starters were copied from
  // turtleVerzweigungenT2S5 (`else` in line 11).
  verzweigungenT2S5Task: {markdown: 'Beschreiben Sie den Unterschied zwischen der `if`-Anweisung in Zeile 2 und der `elif`-Anweisung in Zeile 4.'},
  verzweigungenT2S5Phrasing: {markdown: '- Die `if`-Anweisung in Zeile 2 prüft ...\n- Die `elif`-Anweisung in Zeile 4 wird nur dann geprüft, wenn ...'},
  verzweigungenT2S5Hint0: {markdown: 'Überlegen Sie, wann die Bedingung in Zeile 4 überhaupt geprüft wird.'},
  verzweigungenT2S5Hint1: {markdown: 'Was passiert mit der `elif`-Anweisung, wenn die Bedingung der `if`-Anweisung in Zeile 2 schon erfüllt ist?'},
  verzweigungenT2S5Hint2: {markdown: 'Wofür könnte das Schlüsselwort `elif` stehen?'},
  // The first line reads a fixed weekday here instead of `input()` (`fixedInputs`); the note below the program names it.
  verzweigungenT2S0Hint0: 'Lesen Sie den Hinweis unter dem Programm noch einmal durch.',
};

// ---- generation

/** The copyright of each sheet's picture, as its caption credits it (the worksheets name it only in the caption). */
const copyrights = {
  einstieg: {licence: 'cc', author: 'Pablo BD'},
  turtleEinstieg: {licence: 'unknown', author: 'Python-Lernen.de'},
  turtleWhile: {licence: 'cc', author: 'Arne Müseler'},
  turtleFor: {licence: 'unknown', author: 'Reuben Hustler'},
  turtleVerzweigungen: {licence: 'unknown', author: 'uudux.org'},
  verzweigungen: {licence: 'unknown', author: 'Eckhard Stengel/IMAGO'},
  funktionen: {licence: 'unknown', author: 'Kenny Eliason'},
};

const usedImages = new Set();
function copyImage(file) {
  usedImages.add(file);
}

const scalaString = text => '"' + text.replace(/\\/g, '\\\\').replace(/"/g, '\\"').replace(/\n/g, '\\n') + '"';

export function importCourse() {
  const map = {
    workbookTitle: 'Python-Einstieg mit PRIMM',
    overviewSection: 'Überblick',
    overviewText: {markdown: 'Die Arbeitsblätter führen nach dem PRIMM-Prinzip in Python ein: Sie sagen zuerst voraus, was ein Programm macht (*Predict*), führen es aus (*Run*), untersuchen es (*Investigate*), verändern es (*Modify*) und schreiben schließlich eigenen Code (*Make*). Programme schreiben und führen Sie direkt hier im Editor aus.'},
    credits: {markdown: 'Arbeitsblätter: Maximilian Droste, [Digitales Arbeitsblatt PRIMM](https://github.com/doktoroste/digitales-arbeitsblatt-primm).'},
    introductionTitle: 'Einführung',
    programTitle: 'Programm',
    codeHelpersTitle: 'Erklärungen zum Code',
    runEditorTitle: 'Code ausführen',
    todoTitle: 'ToDo',
    todoSurvey: 'Die optionale Rückmeldung zu jeder Aufgabe (zwei Einschätzungen und Probleme) ist noch nicht umgesetzt.',
    todoInput: {markdown: 'Diese Teilaufgabe setzt Eingaben mit `input()` voraus, die der Editor noch nicht unterstützt.'},
    inputNote: {markdown: '*Hinweis:* Eingaben mit `input()` sind im Editor noch nicht möglich. Der Wochentag steht deshalb fest in der ersten Zeile. Ändern Sie ihn dort, um andere Tage auszuprobieren.'},
    checkLoop: 'Der Code verwendet eine Schleife.',
    checkSwapped: {markdown: 'Am Ende gilt `zahl1 = 5` und `zahl2 = 10`.'},
    checkNegativeAmount: {markdown: '`berechne_preis` gibt bei negativer Menge 0 zurück und rechnet positive Mengen weiter richtig.'},
    checkDefinesZeigePreis: {markdown: 'Der Code definiert die Funktion `zeige_preis(getraenk, menge)`.'},
    checkDefinesEinzahlen: {markdown: 'Der Code definiert die Funktion `einzahlen(betrag)`.'},
    checkDefinesAbheben: {markdown: 'Der Code definiert die Funktion `abheben(betrag)`.'},
    checkDefinesKontostandAnzeigen: {markdown: 'Der Code definiert die Funktion `kontostand_anzeigen()`.'},
    checkDefinesCelsiusToFahrenheit: {markdown: 'Der Code definiert die Funktion `celsius_to_fahrenheit(celsius)`.'},
    checkDefinesFahrenheitToCelsius: {markdown: 'Der Code definiert die Funktion `fahrenheit_to_celsius(fahrenheit)`.'},
    checkDefinesKmToM: {markdown: 'Der Code definiert die Funktion `km_to_m(kilometer)`.'},
    checkDefinesMToKm: {markdown: 'Der Code definiert die Funktion `m_to_km(meter)`.'},
    checkConversions: 'Die vier Umrechnungsfunktionen rechnen Beispielwerte richtig um.',
    checkStops: 'Eine Liste enthält genau die geforderten Haltestellen in der richtigen Reihenfolge.',
  };
  /** Programs do not depend on the human language: they go to `map-universal.json`. Pictures carry their caption, so
    * they stay in the language's map. */
  const universal = {};
  const put = (key, original) => {
    if (Object.hasOwn(map, key) || Object.hasOwn(universal, key)) throw new Error(`Duplicate key ${key}`);
    const value = corrections[key] ?? original;
    if (value?.code) universal[key] = value;
    else map[key] = value;
  };
  const scalaSheets = sheets.map(([file, stem]) => {
    const sheet = parseWorksheet(fs.readFileSync(path.join(source, 'content', file), 'utf8'));
    const program = withFixedInput(stem, withoutMainloop(sheet.code.python));
    put(`${stem}Title`, sheet.title);
    put(`${stem}Description`, content(sheet.description));
    put(`${stem}Image`, imageEntry(sheet.image.replace(/^img\//, ''), content(sheet.imageDescription),
      copyrights[stem] ?? unknownCopyright));
    put(`${stem}Program`, {code: {Python: program.replace(/\n$/, '')}});
    const helpers = (sheet.codeHelpers.python ?? []).filter(helper => !/mainloop/.test(helper.title));
    helpers.forEach((helper, index) => {
      put(`${stem}Helper${index}Title`, content(helper.title));
      put(`${stem}Helper${index}Text`, content(helper.content));
    });
    const tasks = sheet.tasks.map((task, taskIndex) => {
      const t = `${stem}T${taskIndex}`;
      put(`${t}Title`, task.title);
      if (task.description) put(`${t}Description`, content(task.description));
      (task.helpers ?? []).forEach((helper, index) => {
        put(`${t}Helper${index}Title`, content(helper.title));
        put(`${t}Helper${index}Text`, content(helper.content));
      });
      const subtasks = task.subtasks.filter(subtask => !copyInstruction.test(subtask.task)).map((subtask, subIndex) => {
        const s = `${t}S${subIndex}`;
        const code = subtask.answerType === 'code';
        const start = code ? starter(subtask) : null;
        let text = subtask.task;
        if (runInstruction.test(text)) text = 'Führen Sie den Code aus.';
        if (start) text = text.replace(starterSentence, starterReplacement);
        if (code) text = text.replace(hintSentence, '');
        // A picture in the task's text becomes an image entry below the text: its alternative text is the caption.
        const pictures = [...text.matchAll(/<img\b[^>]*>/g)].map(match => match[0]);
        if (pictures.length > 1) throw new Error(`More than one picture in ${s}`);
        put(`${s}Task`, content(text.replace(/<img\b[^>]*>/g, '')));
        pictures.map(picture => parseHtml(picture).children[0]).forEach(picture => {
          const file = attribute(picture, 'src')?.replace(/^img\//, '');
          if (!file) throw new Error(`A picture without a source in ${s}`);
          const caption = attribute(picture, 'alt');
          put(`${s}Image`, imageEntry(file, caption ? decode(caption) : undefined, unknownCopyright));
        });
        if (subtask.phrasingHelpers?.length)
          put(`${s}Phrasing`, {markdown: subtask.phrasingHelpers.map(helper => `- ${markdown(parseHtml(helper)).trim()}`).join('\n')});
        // Programming tasks use the editor's AI hints instead of Max's; the others show theirs as hint cards.
        const hints = code ? [] : subtask.hints ?? [];
        if (hints.length && subtask.answerType === 'none') throw new Error(`Hints without an answer in ${s}`);
        hints.forEach((hint, index) => put(`${s}Hint${index}`, content(hint)));
        let answer;
        switch (subtask.answerType) {
          case 'none': answer = `PrimmAnswer.Instruction(runsProgram = ${runsCode(text)})`; break;
          case 'text': case 'textShort': case 'textLong': answer = 'PrimmAnswer.Text'; break;
          case 'textShortCheckable':
            if (subtask.feedbackText) put(`${s}Explanation`, content(subtask.feedbackText));
            answer = `PrimmAnswer.Checked(Seq(${subtask.correctAnswers.map(scalaString).join(', ')}), explained = ${!!subtask.feedbackText})`;
            break;
          case 'multipleChoice': {
            subtask.choices.forEach((choice, index) => {
              put(`${s}Option${index}`, content(choice.text));
              if (choice.feedbackText) put(`${s}Explanation${index}`, content(choice.feedbackText));
            });
            const correct = subtask.choices.flatMap((choice, index) => choice.correct ? [index] : []);
            const explained = subtask.choices.flatMap((choice, index) => choice.feedbackText ? [index] : []);
            answer = `PrimmAnswer.Choice(${subtask.choices.length}, Seq(${correct.join(', ')}), Set(${explained.join(', ')}))`;
            break;
          }
          case 'code': answer = `PrimmAnswer.Code(${start ? scalaString(start) : 'program'})`; break;
          default: throw new Error(`Unknown answer type ${subtask.answerType} in ${file}`);
        }
        const todos = needsInput.has(s) ? ['todoInput'] : [];
        return `PrimmSubtask(${answer}, phrasing = ${!!subtask.phrasingHelpers?.length}, hints = ${hints.length}, todos = Seq(${todos.map(scalaString).join(', ')})${pictures.length ? ', image = true' : ''})`;
      });
      return `PrimmTask(description = ${!!task.description}, helpers = ${(task.helpers ?? []).length}, Seq(\n          ${subtasks.join(',\n          ')}))`;
    });
    return `{
      val program = ${scalaString(program)}
      PrimmSheet(${scalaString(stem)}, program, helpers = ${helpers.length}, notes = Seq(${fixedInputs[stem] ? scalaString('inputNote') : ''}), Seq(
        ${tasks.join(',\n        ')}))
    }`;
  });
  const unused = Object.keys(corrections).filter(key => !Object.hasOwn(map, key));
  if (unused.length) throw new Error(`Corrections of unknown texts: ${unused.join(', ')}`);
  return {map, universal, scala: scalaSheets};
}

function write() {
  const {map, universal, scala} = importCourse();
  const mapFile = name => path.join(root, 'resources/languageMaps/eva', group, `map-${name}.json`);
  fs.mkdirSync(path.dirname(mapFile('de')), {recursive: true});
  fs.writeFileSync(mapFile('de'), JSON.stringify(map, null, 2) + '\n');
  fs.writeFileSync(mapFile('universal'), JSON.stringify(universal, null, 2) + '\n');
  const images = path.join(root, 'resources/workbookresources', imageDirectory);
  fs.mkdirSync(images, {recursive: true});
  for (const file of usedImages) fs.copyFileSync(path.join(source, 'img', file), path.join(images, file));
  const scalaFile = path.join(root, 'modules/core/shared/src/main/scala/it/evadid/workbook/content/wip/PrimmPythonCourse.scala');
  fs.writeFileSync(scalaFile, `package it.evadid.workbook.content.wip

import it.evadid.workbook.content.wip.CreatePrimmPythonWorkbook.*

/** The structure of the PRIMM Python course, generated by tools/dev/import-primm-worksheets.mjs from the worksheets of
  * resources/programs/20260223MaxDrostePrimm; change the importer and run it again instead of editing this file.
  */
object PrimmPythonCourse {
  val sheets: Seq[PrimmSheet] = Seq(
    ${scala.join(',\n    ')})
}
`);
  console.log(`Wrote ${Object.keys(map).length} entries, ${scala.length} sheets and ${usedImages.size} pictures.`);
}

if (import.meta.url === `file://${process.argv[1]}`) write();
