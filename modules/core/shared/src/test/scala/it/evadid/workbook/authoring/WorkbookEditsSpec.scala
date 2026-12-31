package it.evadid.workbook.authoring

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.abstractions.ElementId

import it.evadid.core.datastructures.language.AppLanguage.{English, German, Python}
import it.evadid.core.datastructures.language.{LanguageMapContent, LanguageScope}
import it.evadid.core.util.io.JsonText
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.elements.display.ContentDisplay
import it.evadid.workbook.elements.structure.{ExerciseContainer, Workbook}
import it.evadid.workbook.abstractions.grading.AcceptedAnswer
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction
import it.evadid.workbook.interactions.programming.ProgrammingExercise
import munit.FunSuite

class WorkbookEditsSpec extends FunSuite {
  private def template(key: String) = ElementTemplate.all.find(_.key == key).get

  extension [T](edit: Either[WorkbookEditProblem, T]) private def ok: T = edit.fold(problem => fail(problem.text.technical), identity)

  /** A workbook with two sections; the second requires the first and holds a box with a text and a programming task. */
  private def built: (WorkbookDraft, ElementId, ElementId, ElementId) = {
    val start = WorkbookDraft.create(WorkbookId("loops-intro"))
    val first = start.workbook.sections.head.elementId
    val (withSecond, second) = WorkbookEdits.addSection(start, 1).ok
    val linked = WorkbookEdits.setDependencies(withSecond, second, Seq(first), Nil).ok
    val (withBox, box) = WorkbookEdits.insert(linked, InsertionSlot(second, 0), template(ElementTemplate.BoxKey)).ok
    val (withText, text) = WorkbookEdits.insert(withBox, InsertionSlot(box, 0), template("Text")).ok
    val (withTask, _) = WorkbookEdits.insert(withText, InsertionSlot(box, 1), template("Programming")).ok
    (withTask, second, box, text)
  }

  test("templates build a section's boxes and elements, and the download reads back as the same workbook") {
    val (draft, second, box, text) = built
    assertEquals(draft.textGroup, "loopsIntro")
    val container = draft.workbook.sections(1).sectionContent.head.asInstanceOf[ExerciseContainer]
    assertEquals(container.elementId, box)
    assertEquals(container.containerContent.map(_.getClass), Seq(classOf[ContentDisplay], classOf[ProgrammingExercise]))
    assertEquals(draft.workbook.sections(1).metadata.sectionsRequiredBefore.map(_.elementId), Seq(draft.workbook.sections.head.elementId))
    // Every new text has a placeholder in each workbook language.
    val textId = draft.textId(text.text)
    assertEquals(draft.content(textId, LanguageScope.Only(German)), Some(LanguageMapContent.plain("Neuer Text")))
    assertEquals(draft.content(textId, LanguageScope.Only(English)), Some(LanguageMapContent.plain("New text")))

    val files = WorkbookArchive.files(draft)
    assertEquals(JsonText.read[Workbook](files.head._2), draft.workbook, "the .evaworkbook file is the factory's format")
    assertEquals(files.map(_._1).sorted, Seq("languageMaps/loopsIntro/map-de.json", "languageMaps/loopsIntro/map-en.json", s"${draft.workbook.elementId}.evaworkbook"))
    val read = WorkbookArchive.read(files).ok
    assertEquals(read.texts, draft.texts)
    assertEquals(read.textGroup, draft.textGroup)
    assertEquals(read.workbook, draft.workbook)
  }

  test("moving, renaming and removing keep the references; refused edits change nothing") {
    val (draft, second, box, text) = built
    val moved = WorkbookEdits.move(draft, text, 1).ok
    assertEquals(moved.workbook.sections(1).sectionContent.head.childrenOfThisElement.last.elementId, text)

    val renamed = WorkbookEdits.rename(moved, box, "square-task").ok
    assertEquals(renamed.workbook.sections(1).sectionContent.head.elementId, ElementId("square-task"))
    val renamedSection = WorkbookEdits.rename(renamed, renamed.workbook.sections.head.elementId, "intro").ok
    assertEquals(renamedSection.workbook.sections(1).metadata.sectionsRequiredBefore.map(_.elementId), Seq(ElementId("intro")))

    assertEquals(WorkbookEdits.rename(renamedSection, ElementId("square-task"), "intro"),
      Left(WorkbookEditProblem.IdTaken(ElementId("intro"))), "ids stay unique")
    assertEquals(WorkbookEdits.rename(renamedSection, ElementId("square-task"), "a b"), Left(WorkbookEditProblem.InvalidId))
    assertEquals(WorkbookEdits.insert(renamedSection, InsertionSlot(ElementId("square-task"), 0), template(ElementTemplate.BoxKey)).left.toOption,
      Some(WorkbookEditProblem.NotAllowedHere), "no box inside a box")
    assertEquals(WorkbookEdits.setLanguages(renamedSection, Nil, None, Seq(Python), None), Left(WorkbookEditProblem.NoHumanLanguage),
      "a workbook keeps a language")

    val withoutFirst = WorkbookEdits.remove(renamedSection, ElementId("intro")).ok
    assertEquals(withoutFirst.workbook.sections.map(_.elementId), Seq(second))
    assertEquals(withoutFirst.workbook.sections.head.metadata.sectionsRequiredBefore, Nil)
  }

  test("settings change texts, their kind and a programming task") {
    val (draft, _, _, text) = built
    val id = draft.textId(text.text)
    val markdown = WorkbookEdits.setTextKind(WorkbookEdits.setText(draft, id, LanguageScope.Only(German), Some(LanguageMapContent.plain("**fett**"))), id, TextKind.Markdown)
    assertEquals(markdown.textKind(id), TextKind.Markdown)
    assertEquals(markdown.content(id, LanguageScope.Only(German)).map(_.asString), Some("**fett**"))
    val image = WorkbookEdits.setTextKind(markdown, id, TextKind.Image)
    assertEquals(image.entries(id).map(_.language), Seq(LanguageScope.AllLanguages))

    val task = draft.workbook.allChildrenFullSubtree.collectFirst { case exercise: ProgrammingExercise => exercise }.get
    val fields = AuthoringField.of(task, draft)
    val program = fields.collectFirst { case field: AuthoringField.Program => field }.get
    assertEquals(program.program.map(_._1), Some(Python))
    val changed = WorkbookEdits.update(draft, program.set(Python, "print(42)\n").ok).ok
    val again = changed.workbook.allChildrenFullSubtree.collectFirst { case exercise: ProgrammingExercise => exercise }.get
    assertEquals(AuthoringField.of(again, changed).collectFirst { case field: AuthoringField.Program => field.program }.flatten,
      Some(Python -> "print(42)"))
  }

  test("a choice's answers are added, moved and removed with their rules; a text's accepted answers set its check") {
    val (draft, _, box, _) = built
    val (withChoice, choiceId) = WorkbookEdits.insert(draft, InsertionSlot(box, 0), template("Choice")).ok
    def choice(d: WorkbookDraft) = d.workbook.allChildrenFullSubtree.collectFirst { case c: WorkbookContentChoiceInteraction if c.elementId == choiceId => c }.get
    def options(d: WorkbookDraft) = AuthoringField.of(choice(d), d).collectFirst { case parts: AuthoringField.Parts => parts }.get
    def right(d: WorkbookDraft) = choice(d).expected
    def flag(d: WorkbookDraft, part: Int) = options(d).parts(part).collectFirst { case flag: AuthoringField.Flag => flag }.get
    def multipleFlag(d: WorkbookDraft) = AuthoringField.of(choice(d), d).collectFirst { case flag: AuthoringField.Flag if flag.key == "Multiple" => flag }.get
    def ungraded(d: WorkbookDraft) = AuthoringField.of(choice(d), d).contains(AuthoringField.Note("Ungraded"))
    assertEquals(right(withChoice), Some(Seq(0)))

    val (added, texts) = options(withChoice).add(withChoice).ok
    val three = WorkbookEdits.update(withChoice, added, texts).ok
    val newText = choice(three).options(2).content
    assert(WorkbookArchive.usedTextIds(three.workbook).map(WorkbookContent(_)).contains(newText), "the new answer's text is saved with the workbook")
    val moved = WorkbookEdits.update(three, options(three).move(2, -2).ok).ok
    assertEquals(choice(moved).options.head.content, newText)
    assertEquals(right(moved), Some(Seq(1)), "the right answer moves with its option")

    val switched = WorkbookEdits.update(moved, flag(moved, 0).set(true).ok).ok
    assertEquals(right(switched), Some(Seq(0)), "a single choice keeps one right answer")
    val none = WorkbookEdits.update(switched, flag(switched, 0).set(false).ok).ok
    assertEquals(right(none), None, "no right answer leaves the choice ungraded")
    assert(ungraded(none) && !ungraded(switched))
    assertEquals(right(WorkbookEdits.update(switched, options(switched).remove(0).ok).ok), None)

    val multiple = WorkbookEdits.update(switched, multipleFlag(switched).set(true).ok).ok
    assert(!multipleFlag(multiple).warning, "one right answer: nothing to drop")
    val two = WorkbookEdits.update(multiple, flag(multiple, 2).set(true).ok).ok
    assertEquals(right(two), Some(Seq(0, 2)))
    assert(multipleFlag(two).warning)
    val single = WorkbookEdits.update(two, multipleFlag(two).set(false).ok).ok
    assertEquals(right(single), Some(Seq(0)), "a choice made single keeps its first right answer")
    assertEquals(options(single).parts.size, 3)
    val alone = Iterator.iterate(single)(d => WorkbookEdits.update(d, options(d).remove(0).ok).ok).drop(2).next()
    assertEquals(options(alone).remove(0), Left(WorkbookEditProblem.NoOption))

    val (withAnswer, answerId) = WorkbookEdits.insert(draft, InsertionSlot(box, 0), template("TextAnswer")).ok
    def answer(d: WorkbookDraft) = d.workbook.allChildrenFullSubtree.collectFirst { case t: TextInteraction if t.elementId == answerId => t }.get
    def lines(d: WorkbookDraft) = AuthoringField.of(answer(d), d).collectFirst { case field: AuthoringField.Lines => field }.get
    val spelled = WorkbookEdits.update(withAnswer, lines(withAnswer).set(Seq(" Schleife ", "", "loop")).ok).ok
    assertEquals(answer(spelled).check.map(_.accepted), Some(AcceptedAnswer.spellings("Schleife", "loop")))
    val unchecked = WorkbookEdits.update(spelled, lines(spelled).set(Seq("  ")).ok).ok
    assertEquals(answer(unchecked).check, None, "no accepted answer leaves the text unchecked")
  }
}
