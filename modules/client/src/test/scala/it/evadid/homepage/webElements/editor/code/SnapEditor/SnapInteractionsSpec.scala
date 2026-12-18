package it.evadid.homepage.webElements.editor.code.SnapEditor

import munit.FunSuite

class SnapInteractionsSpec extends FunSuite {

  import SnapMenuItem.*

  /** Snap shows entries translated; a German stand-in proves matching goes through the translation. */
  private val german = Map("duplicate" -> "duplizieren", "delete" -> "löschen", "help..." -> "Hilfe...",
    "find blocks" -> "Blöcke suchen", "rename..." -> "Umbenennen...", "relabel..." -> "Umbenennen...")
  private val localize = (key: String) => german.getOrElse(key, key)

  private def entry(text: String) = Entry(Some(text), None)

  private def shown(interactions: SnapInteractions, items: SnapMenuItem*): Seq[SnapMenuItem] =
    interactions.shownMenuItems(items, identity, localize)

  test("a menu shows only the allowed entries, recognised in the shown language") {
    val only = SnapInteractions(Set(SnapMenuEntry.Duplicate, SnapMenuEntry.Delete), Set.empty)
    assertEquals(shown(only, entry("Hilfe..."), entry("duplizieren"), entry("löschen")),
      Seq(entry("duplizieren"), entry("löschen")))
  }

  test("a feature's menu entries follow the feature") {
    val search = entry("Blöcke suchen...")
    assertEquals(shown(SnapInteractions(Set.empty, Set(SnapFeature.BlockSearch)), search), Seq(search))
    assertEquals(shown(SnapInteractions(Set.empty, Set.empty), search), Nil)
  }

  test("an entry shown as a picture follows its menu entry") {
    val picture = Entry(None, Some("only duplicate this block"))
    assertEquals(shown(SnapInteractions(Set(SnapMenuEntry.DuplicateThisBlock), Set.empty), picture), Seq(picture))
    assertEquals(shown(SnapInteractions(Set.empty, Set.empty), picture), Nil)
  }

  test("renaming a variable stays while relabelling a block, translated alike, stays hidden") {
    val rename = Entry(Some("Umbenennen..."), Some("rename only\nthis reporter"))
    val relabel = entry("Umbenennen...")
    assertEquals(shown(SnapInteractions.Building, rename, relabel), Seq(rename))
  }

  test("a feature's keys work only while the feature is allowed") {
    assert(SnapInteractions(Set.empty, Set(SnapFeature.UndoRedo)).allowsKey("ctrl z"))
    assert(!SnapInteractions(Set.empty, Set.empty).allowsKey("ctrl z"))
  }
}
