package it.evadid.workbook.content

import it.evadid.workbook.elements.display.MailSortingSolution
import it.evadid.workbook.content.test.CreateTestWorkbook
import munit.FunSuite
import it.evadid.workbook.elements.structure.Workbook
import it.evadid.workbook.serialization.WorkbookElementFactory
import it.evadid.workbook.session.AllWorkbookInfo
import upickle.default.*

class WorkbookDefinitionsSpec extends FunSuite {
  private val factories = DigitalWorkbookCatalog.entries.flatMap(entry => entry.native.map(native => entry.id -> native.factory)) :+
    ("design" -> (() => CreateTestWorkbook()))

  test("catalogue identifiers are unique") {
    val entries = DigitalWorkbookCatalog.entries
    assertEquals(entries.map(_.id).distinct.size, entries.size)
  }

  factories.foreach { (name, factory) =>
    test(s"$name workbook's mail-sorting solutions each find their mailbox") {
      val workbook = factory().createWorkbook
      val unresolved = workbook.allChildrenFullSubtree.collect { case solution: MailSortingSolution if solution.mailboxIn(workbook).isEmpty => solution.elementId }
      assertEquals(unresolved, Nil, workbook.workbookId)
    }

    test(s"$name workbook definition has unique IDs and round-trips every format, re-serializing to identical JSON") {
      val workbook = factory().createWorkbook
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
      val info = factory().createEverything
      val restored = read[AllWorkbookInfo](write(info))
      assertEquals(restored, info)
      restored.config.activeSection.foreach(section => assert(restored.loadedWorkbook.sections.contains(section), section.elementId))
    }
  }
}
