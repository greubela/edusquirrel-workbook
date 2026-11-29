package it.evadid.homepage.webElements.editor.sql

class SqlEditorPaletteSpec extends munit.FunSuite {
  test("comparison blocks reuse Snap palette selectors with SQL spelling") {
    assertEquals(SqlEditorPalette.comparisonOperators, List("<", ">", "=", "<=", ">=", "<>"))
  }
}
