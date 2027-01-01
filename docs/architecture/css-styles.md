# CSS styles

Static presentation belongs in dedicated files under `homepage/css/`, using `generic/colors.css` (every color, including
shadow ink), `generic/dimensions.css` (sizes, spacing, radii, shadows) and `generic/typography.css` (font families, the
font-size scale `--font-size-xs` … `--font-size-xl`, `--font-size-smaller` for text inside text, and font weights; rules
use these instead of literal font values, except the feedback demo's own fonts (`tools/dev/typography.test.mjs` checks
this). Laminar binds semantic state and classes. The page document itself links only
`page-start.css`, the image every page starts with. Every workbook page and editor page loads `workbook/workbook.css`
(`SitePages`), which only imports, in cascade order, the page frame and navigation (`workbook-structure.css`,
`workbook-header.css`, `workbook-catalog.css`) and then workbook content (`display-elements.css`, editors and
interaction files); keep page-level and interaction-specific rules in separate files. Workbooks have no sheets of their
own: what one workbook needs, such as room for a long title on phones, holds for every workbook. Inline SVG uses classes or variables; drawings that cannot see the page's variables
(canvas, an SVG drawn into an image) read the colours at the DOM boundary, like block and evacuation drawings:
`BlockPalette` and `EvacuationPalette` in core name the `--color-block-*`, `--color-snap-*` and `--color-evacuation-*`
tokens and give them roles, `CssColors` in the client reads them. Only computed drawing geometry stays in code.

How the shared controls look: [controls and layout](../lookandfeel/controls-and-layout.md).

## Rules

- **Spacing and radii from the scales.** Padding, margins, gaps and corner radii use `--space-xs` … `--space-3xl` and
  `--radius-xs` … `--radius-lg`, `--radius-pill` (`dimensions.css`); a value between steps takes the nearest step, a
  composed one is a `calc` of steps. Only 0, 1px (hairline offsets), percentages (50% for a circle) and em (spacing
  that grows with the text) stay literal. `tools/dev/css-scale.test.mjs` reports other lengths.
- **Avoid `:has()`** wherever a class can say the same: set the class where the DOM is rendered. Chrome re-checks a
  `:has()` rule on every DOM change below its subject, which above an editor means every keystroke. Use it only on small
  subtrees that hold no editor, never on `html`, `body`, dialogs or editor containers, and state the reason next to it.
