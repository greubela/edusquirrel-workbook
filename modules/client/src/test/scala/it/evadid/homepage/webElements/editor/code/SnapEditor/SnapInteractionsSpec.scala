package it.evadid.homepage.webElements.editor.code.SnapEditor

import it.evadid.homepage.support.DesignDecision
import munit.FunSuite

class SnapInteractionsSpec extends FunSuite {
  import SnapMenuItem.*

  /** Snap shows entries translated; a German stand-in proves matching goes through the translation. */
  private val german = Map("duplicate" -> "duplizieren", "delete" -> "löschen", "help..." -> "Hilfe...",
    "find blocks" -> "Blöcke suchen", "result pic..." -> "Ergebnisbild...")
  private val localize = (key: String) => german.getOrElse(key, key)

  private def entry(text: String) = Entry(Some(text), None)
  private def shown(interactions: SnapInteractions, items: SnapMenuItem*): Seq[SnapMenuItem] =
    interactions.shownMenuItems(items, identity, localize)

  test("a menu shows only the allowed entries, recognised in the shown language") {
    val only = SnapInteractions(Set(SnapMenuEntry.Duplicate, SnapMenuEntry.Delete), Set.empty)
    assertEquals(shown(only, entry("Hilfe..."), entry("duplizieren"), entry("löschen"), entry("script pic...")),
      Seq(entry("duplizieren"), entry("löschen")))
  }

  test("entries no interaction names are never shown, even with every interaction allowed") {
    assertEquals(shown(SnapInteractions.All, entry("bootstrap"), entry("x..."), entry("duplizieren")), Seq(entry("duplizieren")))
  }

  test("a feature's menu entries follow the feature") {
    val search = entry("Blöcke suchen...")
    assertEquals(shown(SnapInteractions(Set.empty, Set(SnapFeature.BlockSearch)), search), Seq(search))
    assertEquals(shown(SnapInteractions(Set.empty, Set.empty), search), Nil)
  }

  test("an entry shown as a picture is recognised by its hint") {
    val picture = Entry(None, Some("only duplicate this block"))
    assertEquals(shown(SnapInteractions(Set(SnapMenuEntry.DuplicateThisBlock), Set.empty), picture), Seq(picture))
    assertEquals(shown(SnapInteractions(Set(SnapMenuEntry.Duplicate), Set.empty), picture), Nil)
  }

  test("lines separate only shown entries") {
    val only = SnapInteractions(Set(SnapMenuEntry.Duplicate, SnapMenuEntry.Delete), Set.empty)
    assertEquals(shown(only, Line, entry("Hilfe..."), Line, entry("duplizieren"), Line, entry("Hilfe..."), Line,
      entry("löschen"), Line, entry("script pic...")),
      Seq(entry("duplizieren"), Line, entry("löschen")))
  }

  test("keys reach only allowed features; other keys start scripts and esc always stops them") {
    val building = SnapInteractions(Set.empty, Set(SnapFeature.UndoRedo))
    assert(building.allowsKey("ctrl z"))
    assert(!building.allowsKey("ctrl f"))
    assert(!building.allowsKey("ctrl enter"))
    assert(!building.allowsKey("a"))
    assert(building.allowsKey("esc"))
    assert(SnapInteractions(Set.empty, Set(SnapFeature.RunScripts)).allowsKey("a"))
  }

  test("by default students build programs from blocks but do not run, export or inspect them".tag(DesignDecision)) {
    val default = SnapCodeEditorConfig().interactions
    List(SnapMenuEntry.Duplicate, SnapMenuEntry.Delete, SnapMenuEntry.EditBlockDefinition)
      .foreach(allowed => assert(default.menuEntries(allowed), allowed))
    List(SnapMenuEntry.Help, SnapMenuEntry.Relabel, SnapMenuEntry.Export, SnapMenuEntry.ShowCode, SnapMenuEntry.Pictures)
      .foreach(closed => assert(!default.menuEntries(closed), closed))
    assert(default.allows(SnapFeature.BlockSearch))
    assert(!default.allows(SnapFeature.RunScripts))
    assert(!default.allows(SnapFeature.ProjectFiles))
    assertEquals(shown(default, entry("Ergebnisbild...")), Nil)
  }
}
