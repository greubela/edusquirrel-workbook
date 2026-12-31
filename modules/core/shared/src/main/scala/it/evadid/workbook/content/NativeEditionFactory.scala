package it.evadid.workbook.content

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement}
import it.evadid.workbook.elements.structure.WorkbookSection
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.elements.display.ContentDisplay
import it.evadid.workbook.elements.display.LabeledWorkbookElement.{LabelType, TeacherLabel, TermLabel}
import it.evadid.workbook.interactions.assignment.{AssignmentInteraction, AssignmentItem, AssignmentLayout}
import it.evadid.core.datastructures.number.NumberMode
import it.evadid.workbook.interactions.basic.{NumberInteraction, TextInteraction}
import it.evadid.workbook.interactions.basic.TextInteraction.{LlmHelp, TextCheck}
import it.evadid.workbook.interactions.table.{AnswerTableCell, AnswerTableInteraction, EditableTableCell}

/** A native edition of a printed workbook, transcribed box by box: its texts are the entries of the language map
  * `group`, and its element IDs are `<idPrefix>-<scope>-<name>`, the scope naming the section or module (`s1`, `w3`, …),
  * boxes ending in `-box`; answers taken over from an older workbook keep their IDs ([[keptId]]). The building blocks
  * every such edition writes its boxes, tables and answers with.
  */
trait NativeEditionFactory extends WorkbookFactory {

  /** The language map group holding the edition's texts. */
  protected def group: String

  protected def idPrefix: String

  protected def id(key: String): LanguageMapContentId = LanguageMapContentId(s"$group/$key")

  /** `<idPrefix>-<scope>-<name>`, without repeating the scope that most keys start with; the scope as its section's ID
    * writes it.
    */
  protected def eid(scope: String, name: String): ElementId = {
    val segment = nameFromKey(scope)
    ElementId(s"$idPrefix-$segment-${nameFromKey(name).stripPrefix(s"$segment-")}")
  }

  /** `<idPrefix>-<name>` as written, for an answer whose ID does not follow this scheme: saved answers are found by
    * their element's ID, so an edition that takes over an older workbook keeps the IDs of its answers.
    */
  protected def keptId(name: String): ElementId = ElementId(s"$idPrefix-$name")

  protected def text(scope: String, key: String): ContentDisplay = textAs(scope, key, key)

  /** The text `key` under the name `name`, for a text or figure shown more than once in a scope. */
  protected def textAs(scope: String, name: String, key: String): ContentDisplay = contentDisplay(eid(scope, name), group + "/" + key)

  protected def box(scope: String, name: String, title: String, elements: WorkbookElement*): WorkbookElement =
    container(eid(scope, s"$name-box"), group + "/" + title, elements)

  /** An information box of the original: the text `key` under the heading `title`, coloured by `label`. */
  protected def info(scope: String, name: String, title: String, key: String, label: LabelType = TermLabel): WorkbookElement =
    labeledInstruction(eid(scope, s"$name-box"), group + "/" + title, group + "/" + key, label)

  /** The teacher edition's solution sketch `<name>Solution` of the task `name`, which only teachers see. */
  protected def solution(scope: String, name: String): WorkbookElement =
    info(scope, s"$name-solution", "solutionTitle", s"${name}Solution", TeacherLabel)

  /** A task box under the heading `title`: its parts, then the teacher edition's solution sketch ([[solution]]). */
  protected def solvedTask(scope: String, name: String, title: String, elements: WorkbookElement*): WorkbookElement =
    box(scope, name, title, (elements :+ solution(scope, name))*)

  /** A term box of the original (a term, concept or example): its title `<key>Title` above the text `key`. */
  protected def term(scope: String, key: String): WorkbookElement = info(scope, key, s"${key}Title", key)

  /** A box of several parts, e.g. an information box whose text has pictures, tables or columns between its parts:
    * `parts` in order under `title`, coloured by `label`.
    */
  protected def infoOf(scope: String, name: String, title: String, label: LabelType, parts: WorkbookElement*): WorkbookElement =
    labeledGroup(eid(scope, s"$name-box"), group + "/" + title, parts, label)

  /** The section `<idPrefix>-<scope>` under the heading `<scope>Title`. */
  protected def section(scope: String, elements: WorkbookElement*): WorkbookSection =
    section(ElementId(s"$idPrefix-${nameFromKey(scope)}"), group + "/" + s"${scope}Title", elements)

  /** A free text answer with the original's help cards `hints`, checked by `check` or graded by `llm` where given. */
  protected def answer(scope: String, name: String, check: Option[TextCheck] = None, hints: Seq[String] = Nil,
      llm: Option[LlmHelp] = None): WorkbookElement =
    TextInteraction(eid(scope, s"$name-answer"), check, llm, hints.map(id))

  /** A number answer read in `mode` and checked by `check`, with the original's help cards `hints`. */
  protected def numberAnswer(scope: String, name: String, mode: NumberMode, check: TextCheck, hints: Seq[String] = Nil): WorkbookElement =
    NumberInteraction(eid(scope, s"$name-answer"), mode, Some(check), hintCards = hints.map(id))

  /** A task box: a short title `<name>Title` over the task's text `name`, after the texts `lead` the original puts
    * before it.
    */
  protected def task(scope: String, name: String, lead: Seq[String], elements: WorkbookElement*): WorkbookElement =
    box(scope, name, s"${name}Title", (lead.map(text(scope, _)) ++ (text(scope, name) +: elements))*)

  /** A task answered in free text. */
  protected def written(scope: String, name: String, lead: String*): WorkbookElement =
    task(scope, name, lead, answer(scope, name))

  /** A free text answer that keeps the ID `<idPrefix>-<name>` ([[keptId]]). */
  protected def keptAnswer(name: String): WorkbookElement = createTextInput(keptId(name))

  /** The prompt `key` followed by its [[keptAnswer]] `name`. */
  protected def keptQuestion(scope: String, key: String, name: String): List[WorkbookElement] =
    List(text(scope, key), keptAnswer(name))

  /** The question `prompt` answered by ticking among `options`; `expected` is the right option's index, where the
    * original has a single clear answer.
    */
  protected def tick(scope: String, name: String, prompt: String, options: Seq[String], expected: Option[Int] = None,
      allowMultiple: Boolean = false): WorkbookElement =
    contentChoice(eid(scope, s"$name-choice"), id(prompt), options.map(id), allowMultiple, expected.map(List(_)))

  /** The prompt `key` followed by its answer. */
  protected def question(scope: String, key: String, check: Option[TextCheck] = None, hints: Seq[String] = Nil): List[WorkbookElement] =
    List(text(scope, key), answer(scope, key, check, hints))

  /** A table captioned by its box's title; without `rowHeader`, the row labels' column has the default heading. */
  protected def table(scope: String, name: String, rowHeader: Option[String], rows: Seq[String], columns: Seq[String],
      cells: Seq[Seq[AnswerTableCell]] = Nil): AnswerTableInteraction =
    AnswerTableInteraction(eid(scope, s"$name-table"), id(s"${name}Title"), rows.map(id), columns.map(id),
      if cells.isEmpty then rows.map(_ => columns.map(_ => EditableTableCell())) else cells, rowHeader.map(id))

  /** Each statement rated on the same categories, graded where `expected` is given. */
  protected def scale(scope: String, name: String, statements: Seq[String], categories: Seq[String],
      expected: Option[Seq[Int]]): AssignmentInteraction =
    AssignmentInteraction(eid(scope, s"$name-scale"), None, statements.map(key => AssignmentItem(WorkbookContent(id(key)))),
      categories.map(key => WorkbookContent(id(key))), expected, layout = AssignmentLayout.Scale)

  /** Terms connected with descriptions by lines; `expected` names each term's description. */
  protected def matching(scope: String, name: String, items: Seq[String], categories: Seq[String],
      expected: Seq[Int]): AssignmentInteraction =
    AssignmentInteraction.matching(eid(scope, s"$name-matching"), None, items.map(key => WorkbookContent(id(key))),
      categories.map(key => WorkbookContent(id(key))), Some(expected))

  /** The row labels `row1` … `row<count>` of a numbered table. */
  protected def numbers(count: Int): Seq[String] = (1 to count).map(i => s"row$i")

  /** A choice among `options` in a table cell, right where `expected` is given. */
  protected def choice(options: Seq[String], expected: Option[String] = None): EditableTableCell =
    EditableTableCell.choice(options.map(id), expected.map(id))

  protected def yesNo(expected: Option[Boolean] = None): EditableTableCell =
    choice(List("yes", "no"), expected.map(yes => if yes then "yes" else "no"))

  /** A tick box of the original: ticked or not, right where `expected` is given. */
  protected def mark(expected: Option[Boolean] = None): EditableTableCell =
    choice(List("checkMark", "crossMark"), expected.map(ticked => if ticked then "checkMark" else "crossMark"))
}
