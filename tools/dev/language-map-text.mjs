// The text of an authored language-map value: a plain string, {"markdown"|"html"|"template": text},
// {"code": {language: code or lines}} or {"byProgrammingLanguage": {language: value}} (every variant, one per line block).
export function entryText(value) {
  if (typeof value === 'string') return value;
  if (value?.byProgrammingLanguage) return Object.values(value.byProgrammingLanguage).map(entryText).join('\n');
  if (value?.code) return Object.values(value.code).map(code => Array.isArray(code) ? code.join('\n') : code).join('\n');
  return Object.values(value ?? {})[0];
}

export const entryTexts = entries => Object.fromEntries(Object.entries(entries).map(([key, value]) => [key, entryText(value)]));
