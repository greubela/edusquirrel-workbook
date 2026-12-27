// Choosing a section, a human language or a programming language through the workbook's rail menus
// (docs/lookandfeel/workbook-navigation.md). Outside a workbook, the flags stand in the header.

/** The open flyout of the rail menu of `kind` ('sections', 'flags' or 'programming-languages'). */
export async function openRailMenu(page, kind) {
  const menu = page.locator(`.workbook-rail-menu--${kind}`);
  const flyout = menu.locator('.workbook-rail-menu__flyout');
  if (!await flyout.isVisible()) await menu.locator('.workbook-rail-menu__face').click();
  await flyout.waitFor();
  return flyout;
}

/** The flag of the human language named `name` (e.g. 'English'), in the rail's menu or, outside a workbook, the header. */
export async function humanLanguageFlag(page, name) {
  await page.locator('.workbook-rail-menu--flags, .workbook-header .select-language-line').first().waitFor();
  if (await page.locator('.workbook-rail-menu--flags').count() === 0)
    return page.locator(`.workbook-header .select-language-line > [aria-label="${name}"]`);
  return (await openRailMenu(page, 'flags')).locator(`[aria-label="${name}"]`);
}

export async function chooseHumanLanguage(page, name) {
  await (await humanLanguageFlag(page, name)).click();
}

/** Selects the section that `pick` chooses among the section menu's section buttons, e.g. `sections => sections.first()`. */
export async function chooseSection(page, pick) {
  await pick((await openRailMenu(page, 'sections')).locator('.section-block')).click();
}

/** The button of the programming language named `name` (e.g. 'Snap!') in the rail's menu. */
export async function programmingLanguageButton(page, name) {
  return (await openRailMenu(page, 'programming-languages')).getByRole('button', {name, exact: true});
}

export async function chooseProgrammingLanguage(page, name) {
  await (await programmingLanguageButton(page, name)).click();
}

/** The current section's title in the section menu. */
export async function currentSectionTitle(page) {
  return page.locator('.section-row--current .section-block-title').textContent();
}

/** Changes the user's settings: opens the settings page from the user menu, lets `change` act on it, and closes it. */
export async function changeSettings(page, change) {
  await page.locator('.workbook-user-menu-button').click();
  await page.getByRole('menuitem', {name: 'Settings', exact: true}).click();
  await change(page.locator('dialog[open] .settings-page'));
  await page.keyboard.press('Escape');
  await page.locator('.settings-page').waitFor({state: 'detached'});
}

// What opens an editor in the workbook, in page order: a programming line's preview (a click on it opens Eva; the
// button is in the line's Code row) or another line's "Open editor" button.
export const editorOpeners = scope => scope.locator('.program-card__preview:not(.program-card__preview--static)')
  .or(scope.getByRole('button', {name: /Editor öffnen|Open editor/i}));
