#!/usr/bin/env node
// Builds the page of the example worksheets (Caesar, Vigenère, grades) of the PRIMM worksheet repository, a Git
// submodule: its index.htm loads only the Python course, so the page is that index loading content/examples instead.
// Fails when the index no longer marks its worksheet list, rather than publishing a page without worksheets.
import { readFileSync, readdirSync, writeFileSync } from "node:fs";
import { join, resolve } from "node:path";
import { pathToFileURL } from "node:url";

export const primmFolder = "resources/programs/20260223MaxDrostePrimm";
export const primmExamplesPage = "examples.htm";

const listStart = "<!-- Add all worksheets you want to load here -->";
const listEnd = "<!-- Bootstrap JS -->";

export function examplesPage(index, worksheets) {
  const start = index.indexOf(listStart);
  const end = index.indexOf(listEnd, start);
  if (start < 0 || end < 0) throw new Error(`The PRIMM index no longer marks its worksheet list ("${listStart}" … "${listEnd}")`);
  const scripts = worksheets.map(file => `    <script src="content/examples/${file}"></script>`).join("\n");
  return `${index.slice(0, start + listStart.length)}\n${scripts}\n\n    ${index.slice(end)}`;
}

export function buildPrimmExamples(project = process.cwd()) {
  const folder = join(project, primmFolder);
  const worksheets = readdirSync(join(folder, "content", "examples"))
    .filter(file => /^\d+_.+\.js$/.test(file) && !file.startsWith("00_")).sort();
  if (worksheets.length === 0) throw new Error(`No example worksheets in ${primmFolder}/content/examples (is the submodule checked out?)`);
  const page = join(folder, primmExamplesPage);
  writeFileSync(page, examplesPage(readFileSync(join(folder, "index.htm"), "utf8"), worksheets));
  return page;
}

if (process.argv[1] && import.meta.url === pathToFileURL(resolve(process.argv[1])).href) {
  try {
    console.log(`PRIMM examples built: ${buildPrimmExamples()}`);
  } catch (error) {
    console.error(error.message);
    process.exitCode = 1;
  }
}
