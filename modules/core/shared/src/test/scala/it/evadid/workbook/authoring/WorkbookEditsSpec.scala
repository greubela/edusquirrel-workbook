package it.evadid.workbook.authoring

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement}
import it.evadid.core.datastructures.language.serialization.abstractions.LanguageMapEntry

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

  test("an answer's explanation and an element's hint cards are added with placeholders, moved and removed") {
    val (draft, _, box, _) = built
    val (withChoice, choiceId) = WorkbookEdits.insert(draft, InsertionSlot(box, 0), template("Choice")).ok
    def choice(d: WorkbookDraft) = d.workbook.allChildrenFullSubtree.collectFirst { case c: WorkbookContentChoiceInteraction if c.elementId == choiceId => c }.get
    def fields(d: WorkbookDraft) = AuthoringField.of(choice(d), d)
    def explanation(d: WorkbookDraft, part: Int) = fields(d).collectFirst { case parts: AuthoringField.Parts if parts.key == "Options" => parts }.get
      .parts(part).collectFirst { case field: AuthoringField.OptionalText if field.key == "RightFeedback" => field }.get
    def hints(d: WorkbookDraft) = fields(d).collectFirst { case parts: AuthoringField.Parts if parts.key == "HintCards" => parts }.get
    def added(d: WorkbookDraft, result: Either[WorkbookEditProblem, (WorkbookElement, Set[LanguageMapEntry])]) =
      WorkbookEdits.update(d, result.ok._1, result.ok._2).ok

    assertEquals(explanation(withChoice, 1).id, None)
    val explained = added(withChoice, explanation(withChoice, 1).add(withChoice))
    val id = choice(explained).options(1).feedback.explanation.get
    assert(explained.entries(id).nonEmpty, "the explanation starts with placeholder texts")
    assertEquals(explanation(explained, 1).id, Some(id))
    val moved = WorkbookEdits.update(explained, fields(explained).collectFirst { case parts: AuthoringField.Parts if parts.key == "Options" => parts }
      .get.move(1, -1).ok).ok
    assertEquals(choice(moved).options.head.feedback.explanation, Some(id), "an explanation moves with its answer")
    val unexplained = WorkbookEdits.update(moved, explanation(moved, 0).remove.ok).ok
    assertEquals(choice(unexplained).options.map(_.feedback.explanation), Seq(None, None))
    val wrongFeedback = fields(withChoice).collectFirst { case parts: AuthoringField.Parts if parts.key == "Options" => parts }.get
      .parts(1).collectFirst { case field: AuthoringField.OptionalText if field.key == "WrongFeedback" => field }.get
    assert(choice(added(withChoice, wrongFeedback.add(withChoice))).options(1).feedback.wrongFeedback.nonEmpty, "an answer's feedback when chosen wrongly is its own text")

    val one = added(withChoice, hints(withChoice).add(withChoice))
    val two = added(one, hints(one).add(one))
    val cards = choice(two).hintCards
    assertEquals(cards.size, 2)
    assertEquals(choice(WorkbookEdits.update(two, hints(two).move(1, -1).ok).ok).hintCards, cards.reverse)
    assertEquals(choice(WorkbookEdits.update(two, hints(two).remove(0).ok).ok).hintCards, cards.drop(1))

    val (withAnswer, answerId) = WorkbookEdits.insert(draft, InsertionSlot(box, 0), template("TextAnswer")).ok
    def answer(d: WorkbookDraft) = d.workbook.allChildrenFullSubtree.collectFirst { case t: TextInteraction if t.elementId == answerId => t }.get
    def answerExplanation(d: WorkbookDraft) = AuthoringField.of(answer(d), d).collectFirst { case field: AuthoringField.OptionalText => field }
    val withExplanation = added(withAnswer, answerExplanation(withAnswer).get.add(withAnswer))
    assert(answer(withExplanation).check.flatMap(_.explanation).nonEmpty, "a checked text answer's explanation can be added")
    assertEquals(answerExplanation(withAnswer).map(_.id), Some(None))
    val unchecked = WorkbookEdits.update(withAnswer, answer(withAnswer).copy(check = None)).ok
    assertEquals(answerExplanation(unchecked), None, "an explanation belongs to the check")
  }
}
