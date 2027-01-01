package it.evadid.workbook.content

import it.evadid.workbook.elements.structure.LevelConfig
import it.evadid.core.datastructures.language.LanguageConfig

import it.evadid.workbook.session.{AllWorkbookInfo, WorkbookConfig}

import it.evadid.core.datastructures.language.*
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.workbook.session.user.User
import it.evadid.workbook.abstractions.*
import it.evadid.workbook.elements.structure.*
import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
import it.evadid.workbook.review.ReviewScheme
import it.evadid.vm.naming.NamingStyle

trait WorkbookFactory {

  def languages: LanguageConfig = LanguageConfig(List(German, English)) // todo remove default value

  def defaultSectionActiveNr: Int = 0

  def estimatedDurations: Map[String, Double] = Map() // todo remove default value

  def createEverything: AllWorkbookInfo = everythingOf(createWorkbook)

  /** What the page of the single exercise `exerciseId` opens ([[SingleExercise.find]]): [[createWorkbookFor]] it. */
  def createEverythingFor(exerciseId: ElementId): AllWorkbookInfo = everythingOf(createWorkbookFor(exerciseId))

  private def everythingOf(workbook: Workbook): AllWorkbookInfo = {
    val section: Option[WorkbookSection] = workbook.sections.lift(defaultSectionActiveNr)
    val config = WorkbookConfig(section)
    AllWorkbookInfo(workbook, config, estimatedDurations)
  }

  def createWorkbook: Workbook

  /** The workbook for the page of the single exercise `exerciseId`, which shows nothing else of it: the whole workbook,
    * unless a factory leaves out other exercises because building them all would delay the page.
    */
  def createWorkbookFor(exerciseId: ElementId): Workbook = createWorkbook

  def workbookId: WorkbookId

  /** The levels the workbook offers; none by default. */
  def levels: LevelConfig = LevelConfig.none

  /** How submissions of this workbook are graded on the review page (the client's `SubmissionReviewPage`). */
  def reviewScheme: Option[ReviewScheme] = None

  /** Whether the workbook draws with the turtle, so that its page preloads the turtle's editors (Snap, JSXGraph). */
  def preloadsTurtle: Boolean = false

  /*
  Element IDs: every element is named by hand after what it shows or asks, never after its position, so inserting an
  element leaves the others' stored answers in place. Interaction IDs start with their type (`text-`, `check-`,
  `number-`, `program-`, `choice-`, ...), so a changed type gets a fresh key instead of an unreadable history. The same
  exercise may keep its ID in several workbooks: answers are stored per workbook. IDs are kebab-case; one derived from a
  language-map key goes through [[nameFromKey]].
   */

  /** `key` (camelCase, dotted or both, such as `componentArduino` or `lossless.task1.title`) in kebab-case. */
  protected def nameFromKey(key: String): String =
    key.split('.').toList.flatMap(NamingStyle.fromAnyNotationToParts).mkString("-")

  /** The workbook titled `title` by `user`, of this factory's id, languages and levels. */
  protected def workbook(title: LanguageMapContentId, sections: Seq[WorkbookSection], user: User): Workbook =
    Workbook(workbookId, WorkbookMetadata(Set(user), Set(), title, languages, levels), sections)

}
