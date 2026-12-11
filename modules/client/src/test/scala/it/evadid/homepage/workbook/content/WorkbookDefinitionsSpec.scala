package it.evadid.homepage.workbook.content

import it.evadid.homepage.workbook.content.test.CreateTestWorkbook
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.workbook.elements.structure.Workbook
import it.evadid.workbook.serialization.WorkbookElementFactory
import it.evadid.workbook.session.AllWorkbookInfo
import upickle.default.*

class WorkbookDefinitionsSpec extends EditorDomSuite {
  private val factories = DigitalWorkbookCatalog.entries.flatMap(entry => entry.native.map(native => entry.id -> native.factory)) :+
    ("design" -> CreateTestWorkbook.apply)

  test("catalogue identifiers and native entry points are unique") {
    val entries = DigitalWorkbookCatalog.entries
    assertEquals(entries.map(_.id).distinct.size, entries.size)
    val native = entries.flatMap(_.native)
    assertEquals(native.map(_.containerId).distinct.size, native.size)
    assertEquals(native.map(_.page).distinct.size, native.size)
    native.foreach(entry => assertEquals(DigitalWorkbookCatalog.nativeWorkbook(entry.containerId), Some(entry)))
    assertEquals(DigitalWorkbookCatalog.nativeWorkbook("unknown"), None)
  }

  test("no two workbooks store exercises under the same key") {
    // Stored answers are found by key; a key two workbooks share would read one exercise's answers into another.
    val keys = factories.flatMap((name, factory) =>
      factory(null).createWorkbook.allInteractionsInThisInstance.map(_.keyForSerialization).distinct.map(_ -> name))
    val shared = keys.groupMap(_._1)(_._2).filter(_._2.size > 1)
    assertEquals(shared, Map.empty[String, Seq[String]])
  }

  factories.foreach { (name, factory) =>
    test(s"$name workbook definition has unique IDs and round-trips every format, re-serializing to identical JSON") {
      val workbook = factory(null).createWorkbook
      val ids = workbook.allChildrenFullSubtree.map(_.elementId)
      assert(ids.nonEmpty, workbook.workbookId)
      assertEquals(ids.distinct.size, ids.size, workbook.workbookId)
      // Answers are stored under these keys within the workbook; a duplicate would merge two exercises' answers.
      val storageKeys = workbook.allInteractionsInThisInstance.map(_.keyForSerialization)
      assertEquals(storageKeys.diff(storageKeys.distinct), Nil, workbook.workbookId)
      val json = write[Workbook](workbook)
      assertEquals(read[Workbook](json), workbook, workbook.workbookId)
      assertEquals(write[Workbook](read[Workbook](json)), json, "a stored definition is stable when saved again")
      assertEquals(readBinary[Workbook](writeBinary[Workbook](workbook)), workbook, workbook.workbookId)
      for serializer <- List(WorkbookElementFactory.serializerRefBasedJson, WorkbookElementFactory.serializerConstructorLike) do
        assertEquals(serializer.deserialize(serializer.serialize(workbook)), workbook, workbook.workbookId)
    }

    test(s"$name workbook info keeps its active section, which belongs to the restored workbook") {
      val info = factory(null).createEverything
      val restored = read[AllWorkbookInfo](write(info))
      assertEquals(restored, info)
      restored.config.activeSection.foreach(section => assert(restored.loadedWorkbook.sections.contains(section), section.elementId))
    }
  }
}
