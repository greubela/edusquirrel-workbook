// The bundled Snap as a plain page, as tools/dev/generate-native-snap-fixtures.mjs and snap-conversion.browser.test.mjs
// load it: Snap's own editor, not our exercise-configured one. The scripts are those the Snap facade
// (modules/core/js/.../facades/Snap.scala) runs, in the same order; the list is repeated here as Node cannot read the
// Scala list.
export const snapBase = '/resources/programs/20260212TurtleStitch/';

export const snapScripts = ['morphic.js', 'symbols.js', 'widgets.js', 'blocks.js', 'threads.js', 'objects.js',
  'scenes.js', 'gui.js', 'paint.js', 'lists.js', 'byob.js', 'tables.js', 'sketch.js', 'video.js', 'maps.js',
  'extensions.js', 'xml.js', 'store.js', 'locale.js', 'cloud.js', 'api.js', 'embroider.js']
  .map(script => `${snapBase}turtlestitchsrc/${script}`);

/** A page with a 1200 x 800 canvas `#world` that runs Snap's scripts. */
export const plainSnapPage = `<!doctype html><html><head><meta charset="utf-8"></head><body><canvas id="world" width="1200" height="800"></canvas>
${snapScripts.map(script => `<script src="${script}"></script>`).join('\n')}</body></html>`;
