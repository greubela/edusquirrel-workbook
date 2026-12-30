package it.evadid.workbook.serialization

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.session.user.UserId
import it.evadid.workbook.interactions.programming.ProgrammingEditorConfig

import it.evadid.core.datastructures.language.LanguageConfig

import it.evadid.workbook.support.OfflineController
import it.evadid.core.datastructures.language.AppLanguage.English
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.session.user.User
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement}
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.elements.display.ColumnPanel
import it.evadid.workbook.elements.structure.{ExerciseContainer, Workbook, WorkbookSection}
import it.evadid.workbook.elements.structure.WorkbookSection.WorkbookSectionMetadata
import it.evadid.workbook.sync.UpdateImportance
import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
import munit.FunSuite
import upickle.default.*
import upickle.core.TraceVisitor.TraceException
import it.evadid.core.util.error.SerializedException

class WorkbookSerializerSpec extends FunSuite {
  private val workbook = Workbook(
    elementId = WorkbookId("serializer-test"),
    metadata = WorkbookMetadata(
      author = Set(User("Test Author", UserId("test-author"), "author@example.test")),
      contributors = Set.empty,
      workbookTitle = LanguageMapContentId("serializer/title"),
      languages = LanguageConfig(List(English))
    ),
    sections = List.empty
  )

  private def populatedDefinition: Workbook = {
    val prerequisite = WorkbookSection(ElementId("intro"), WorkbookSectionMetadata(LanguageMapContentId("section/intro")),
      Seq(TextInteraction(ElementId("intro-answer"))))
    val panel = ColumnPanel(ElementId("panel"), List(TextInteraction(ElementId(" left/\"quoted\"\n学校 ")), TextInteraction(ElementId("right"))))
    val exercise = ExerciseContainer(ElementId("exercise"), LanguageMapContentId("exercise/title"), Seq(panel))
    val section = WorkbookSection(ElementId("main"), WorkbookSectionMetadata(LanguageMapContentId("section/main"),
      Seq(prerequisite), Seq(prerequisite)), Seq(exercise))
    // The prerequisite is not a root child: the self-contained graph must include it separately.
    workbook.copy(sections = Seq(section))
  }

  test("a workbook reads as far as it can and writes an unreadable element back as it was saved") {
    import it.evadid.workbook.elements.display.UnreadableElement
    val saved = SerializedWorkbook.fromElement(populatedDefinition)
    // An element of a type no factory reads, which alone references the panel and, through it, its columns.
    val withUnknown = read[SerializedWorkbook](write(saved).replace("ExerciseContainer", "RemovedContainer"))
    val loaded = withUnknown.toElement.asInstanceOf[Workbook]
    val unreadable = UnreadableElement.in(loaded)
    assertEquals(unreadable.map(_.elementId), List(ElementId("exercise")))
    assert(unreadable.head.error.getMessage.contains("RemovedContainer"))
    assertEquals(unreadable.head.savedIds, Set("exercise", "panel", " left/\"quoted\"\n学校 ", "right").map(ElementId(_)))
    assertEquals(loaded.allInteractionsInThisInstance, Nil)
    assertEquals(SerializedWorkbook.fromElement(loaded).elements.toSet, withUnknown.elements.toSet)
    assertEquals(read[Workbook](write[Workbook](loaded)), loaded)

    // A reference to a missing entry makes only the referencing element unreadable, not the elements around it.
    val withMissing = read[SerializedWorkbook](write(saved).replace("TextInteraction/right)", "TextInteraction/gone)"))
    assertEquals(UnreadableElement.in(withMissing.toElement).map(_.elementId), List(ElementId("panel")))
    // An unreadable section cannot stand where the workbook takes sections: the root is unreadable, reading fails.
    val withBrokenSection = read[SerializedWorkbook](write(saved).replace("LangMapId(section/main)", "no title"))
    intercept[Throwable](withBrokenSection.toElement)
  }

  test("uPickle Workbook String round trips include nested structure and out-of-tree prerequisites") {
    val original = populatedDefinition
    val json: String = write[Workbook](original)
    val restored: Workbook = read[Workbook](json)
    assertEquals(restored, original)
    assertEquals(restored.metadata, original.metadata)
    assertEquals(restored.sections.head.metadata.sectionsRequiredBefore.head, original.sections.head.metadata.sectionsRequiredBefore.head)
    assert(restored.sections.head.metadata.sectionsRequiredBefore.head eq restored.sections.head.metadata.sectionsRecommendedBefore.head)
    assertEquals(restored.allContainedInteractionsById.keySet, original.allContainedInteractionsById.keySet)
    assertEquals(read[WorkbookElement](json), original)
    assertEquals(read[Workbook](write[WorkbookElement](original)), original)
    val repeated = (1 to 3).foldLeft(restored)((value, _) => read[Workbook](write[Workbook](value)))
    assertEquals(repeated, original)
  }

  test("a saved workbook lists every element exactly once") {
    val original = populatedDefinition
    val json = ujson.read(write[Workbook](original))
    val ids = json("elements").arr.map(element => ElementId(element("elementId").str)).toList
    assertEquals(ids.sorted, (original +: original.allChildrenFullSubtree :+ original.sections.head.metadata.sectionsRequiredBefore.head
      :++ original.sections.head.metadata.sectionsRequiredBefore.head.allChildrenFullSubtree).map(_.elementId).distinct.sorted)
    assert(!json.render().contains("serializedElements"), "no element embeds another's serialization")
  }

  test("uPickle Workbook MessagePack round trips preserve the same self-contained graph") {
    val original = populatedDefinition
    val restored = readBinary[Workbook](writeBinary[Workbook](original))
    assertEquals(restored, original)
    assert(restored.sections.head.metadata.sectionsRequiredBefore.head eq restored.sections.head.metadata.sectionsRecommendedBefore.head)
  }

  test("Workbook definition round trips omit live learner history") {
    val text = TextInteraction(ElementId("live-answer"))
    val section = WorkbookSection(ElementId("live-section"), WorkbookSectionMetadata(LanguageMapContentId("section/live")), Seq(text))
    val original = workbook.copy(sections = Seq(section))
    val answers = OfflineController.of(text)
    answers.setStateFromUserInteraction(text, "learner answer", UpdateImportance.MAJOR)
    assertEquals(answers.currentValue(text), "learner answer")
    val json = write[Workbook](original)
    assert(!json.contains("learner answer"))
    val restored = read[Workbook](json)
    assertEquals(restored, original)
  }

  test("the Workbook reader rejects a valid section graph with the wrong root kind") {
    val section = populatedDefinition.sections.head
    val error = intercept[TraceException](read[Workbook](write[WorkbookSection](section)))
    assert(error.getCause.isInstanceOf[IllegalArgumentException])
    assertEquals(error.getCause.getMessage, "Unexpected workbook element: WorkbookSection")
  }

  test("populated workbooks round-trip repeatedly with native metadata and registry JSON") {
    import it.evadid.workbook.interactions.programming.ProgrammingExercise
    val first = WorkbookSection(ElementId("first"), WorkbookSectionMetadata(LanguageMapContentId("section/first")), List(TextInteraction(ElementId("text"))))
    val second = WorkbookSection(ElementId("second"), WorkbookSectionMetadata(LanguageMapContentId("section/second"), List(first), List(first)),
      List(ProgrammingExercise.free(ElementId("programming"), editorConfig = ProgrammingEditorConfig.embroidery)))
    val populated = workbook.copy(sections = List(second, first))
    val json = ujson.read(WorkbookElementFactory.serializerRegularJsonWorkbook.serialize(populated))
    val registry = json("allConstructorFields")("serializedElements").arr
    assert(registry.forall(_.isInstanceOf[ujson.Obj]))
    val metadata = registry.find(_("elementId").str == "second").get("allConstructorFields")("metadata")
    assert(metadata.isInstanceOf[ujson.Obj])
    assertEquals(metadata("sectionTitle").str, "LangMapId(section/second)")
    assertEquals(metadata("requiredBefore").arr.size, 1)
    for (serializer <- List(WorkbookElementFactory.serializerRefBasedJson, WorkbookElementFactory.serializerConstructorLike)) {
      val current = (1 to 3).foldLeft[WorkbookElement](populated)((value, _) =>
        serializer.deserialize(serializer.serialize(value)))
      assertEquals(current, populated)
    }
  }

  test("reference ids preserve slashes, quotes, newlines and significant whitespace") {
    val text = TextInteraction(ElementId(" text/\"quoted\"\n "))
    val section = WorkbookSection(ElementId(" section/one "), WorkbookSectionMetadata(LanguageMapContentId("section/title")), List(text))
    val populated = workbook.copy(sections = List(section))
    for (serializer <- List(WorkbookElementFactory.serializerRefBasedJson, WorkbookElementFactory.serializerConstructorLike)) {
      assertEquals(serializer.deserialize(serializer.serialize(populated)), populated)
    }
  }

  test("registry round trip resolves nonempty sections and prerequisites regardless of input order") {
    val first = WorkbookSection(ElementId("first"), WorkbookSectionMetadata(LanguageMapContentId("section/first")), List(TextInteraction(ElementId("text"))))
    val second = WorkbookSection(ElementId("second"), WorkbookSectionMetadata(LanguageMapContentId("section/second"), List(first), List(first)), Nil)
    val populated = workbook.copy(sections = List(second, first))
    val serialized = WorkbookElementFactory.serializerRegularJsonWorkbook.serialize(populated)
    val restored = WorkbookElementFactory.serializerRegularJsonWorkbook.deserialize(serialized)
    assertEquals(restored, populated)
    assertEquals(restored.sections.head.metadata.sectionsRequiredBefore, List(restored.sections(1)))
    assertEquals(restored.sections.head.metadata.sectionsRecommendedBefore, List(restored.sections(1)))
  }

  test("embedded registries reject unresolved references instead of re-expanding forever") {
    import it.evadid.workbook.serialization.{WorkbookElementSerializable, WorkbookElementReference}
    val root = workbook.toSerialized
      .withElementsAddedAs("sections", List(WorkbookElementReference(ElementId("missing"), Some("WorkbookSection"))))
      .withElementsAddedAs("serializedElements", List(TextInteraction(ElementId("unrelated")).toSerialized))
    assert(WorkbookElementFactory.parse(root).isInstanceOf[it.evadid.workbook.elements.display.UnreadableElement])
  }

  test("a reference to an element of another kind is refused while reading, not when the element is used") {
    import it.evadid.workbook.serialization.WorkbookElementReference
    val root = workbook.toSerialized
      .withElementsAddedAs("sections", List(WorkbookElementReference(ElementId("text"), Some("WorkbookSection"))))
      .withElementsAddedAs("serializedElements", List(TextInteraction(ElementId("text")).toSerialized))
    val error = WorkbookElementFactory.parse(root).asInstanceOf[it.evadid.workbook.elements.display.UnreadableElement].error
    assert(error.getMessage.contains("did not match"), error.getMessage)
  }

  test("workbooks discover interactions inside sections, exercise containers and display wrappers") {
    import it.evadid.workbook.elements.display.LabeledWorkbookElement
    import it.evadid.workbook.elements.display.LabeledWorkbookElement.{GoalLabel, WorkbookLabel}
    val answer = TextInteraction(ElementId("saved-answer"))
    val wrapped = LabeledWorkbookElement(ElementId("label"), answer, WorkbookLabel(LanguageMapContentId("serializer/goal"), GoalLabel))
    val container = ExerciseContainer(ElementId("exercise"), LanguageMapContentId("serializer/exercise"), List(wrapped))
    val section = WorkbookSection(ElementId("section"), WorkbookSectionMetadata(LanguageMapContentId("serializer/section")), List(container))
    val populated = workbook.copy(sections = List(section))
    assertEquals(populated.allInteractionsInThisInstance.map(_.elementId), List(answer.elementId))
    assertEquals(populated.allContainedInteractionsById.keySet, Set(answer.elementId))
    assert(populated.allContainedInteractionsById(answer.elementId) eq answer)
  }

}
