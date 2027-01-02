package it.evadid.workbook.reports

import it.evadid.core.datastructures.language.{LanguageMapContentId, LanguageTexts, MessageArg, MessageText}
import it.evadid.workbook.abstractions.{FeedbackEntity, InteractionEditorLabel, WorkbookLabel}
import it.evadid.workbook.abstractions.grading.Verdict
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.interactions.assignment.AssignmentGrader
import it.evadid.workbook.interactions.blockchain.{HashCollisionGrader, HashPreimageGrader, MinedChainGrader, Sha256PrefixGrader}
import it.evadid.workbook.interactions.compression.CompressionChallengeGrader
import it.evadid.workbook.interactions.mailbox.{MailLinkCheckGrader, MailSortingGrader, MailboxGradingInfo}
import it.evadid.workbook.interactions.clustering.{PointGroupsAnswer, PointGroupsGrader}
import it.evadid.workbook.interactions.imageMarks.{ImageMarksAnswer, ImageMarksGrader}
import it.evadid.workbook.interactions.pixel.{PixelGuessingGrader, PixelTargetGrader}
import it.evadid.workbook.interactions.network.NetworkAccuracyGrader
import it.evadid.workbook.interactions.programming.{ProgrammingPermissionsGrader, ProgrammingTestGrader, ProtectedFunctionsGrader}
import it.evadid.workbook.interactions.programming.findLine.FindLineGrader
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.{ProgramDataTestGrader, ProgrammingUnitTestGrader}
import it.evadid.workbook.interactions.programming.programmingExerciseRobot.RecreateWorldGrader
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{CommandUsageMeasure, ProgramStructureGrader, RecreateShapeGrader, TurtleCommandUsageGrader, ShapeTarget}
import it.evadid.vm.state.ProgrammingState

import scala.util.Try

/** A text of a grading entry: texts core names ([[MessageText]]), shown one after another, or the feedback a grader
  * wrote ([[WorkbookContent]]).
  */
enum GradingText {
  case Named(texts: Seq[MessageText])
  case Written(content: WorkbookContent)

  /** The text in words in the language of `texts`. */
  def in(texts: LanguageTexts): String = this match {
    case Named(named) => named.map(texts.message).mkString(" ")
    case Written(content) => content.text(texts)
  }
}

object GradingText {
  def named(text: MessageText): GradingText = Named(Seq(text))
}

/** What a grading entry says about its test: its title and its feedback. The one place both are named, for the
  * feedback panels and for the LLM's chat ([[it.evadid.workbook.interactions.gpt.chat.TaskChat]]). Hidden tests reveal
  * only their status: their description and feedback stay private.
  */
object GradingTexts {
  private def entry(id: LanguageMapContentId, args: MessageArg*): MessageText = MessageText.Entry(id, args.toVector)

  /** The entry's title within `summary`: the hidden-test label for a hidden test, else its description. */
  def title(summary: GradingSummary, entry: GradingSummary.Entry): MessageText =
    if entry.hidden then GradingTexts.entry(WorkbookLabel.FeedbackPanel("HiddenTest")) else description(summary, entry)

  /** What the entry's test checks. LLM criteria are numbered only when there are several: their instructions are not
    * public descriptions.
    */
  def description(summary: GradingSummary, entry: GradingSummary.Entry): MessageText = entry.grader match {
    case grader: ProgramStructureGrader => GradingTexts.entry(grader.publicDescription)
    case grader: ProgramDataTestGrader => GradingTexts.entry(grader.publicDescription, grader.descriptionValues.map(MessageArg.Code(_)) *)
    case grader: ProgrammingUnitTestGrader => grader.publicDescription.fold(MessageText.Untranslated(grader.testId))(GradingTexts.entry(_))
    case grader: RecreateShapeGrader => GradingTexts.entry(
      if !grader.target.hasDrawing then InteractionEditorLabel.ProgrammingEditor("DrawingGraderDescription")
      else InteractionEditorLabel.ProgrammingEditor("ShapeGraderDescription"))
    case _: RecreateWorldGrader => GradingTexts.entry(InteractionEditorLabel.RobotWorld("GraderDescription"))
    case _: AssignmentGrader => GradingTexts.entry(InteractionEditorLabel.MatchingEditor("GraderDescription"))
    case _: ImageMarksGrader => GradingTexts.entry(InteractionEditorLabel.ImageMarks("GraderDescription"))
    case _: PointGroupsGrader => GradingTexts.entry(InteractionEditorLabel.PointGroups("GraderDescription"))
    case _: FindLineGrader => GradingTexts.entry(InteractionEditorLabel.FindLineEditor("GraderDescription"))
    case grader: Sha256PrefixGrader => GradingTexts.entry(LanguageMapContentId("blockchainWorkbook/shaPrefixGrader"), MessageArg.Number(grader.zeros))
    case _: HashCollisionGrader => GradingTexts.entry(LanguageMapContentId("blockchainWorkbook/collisionGrader"))
    case grader: HashPreimageGrader => GradingTexts.entry(LanguageMapContentId("blockchainWorkbook/preimageGrader"), MessageArg.Code(grader.target))
    case grader: MinedChainGrader => GradingTexts.entry(LanguageMapContentId("blockchainWorkbook/minedChainGrader"), MessageArg.Number(grader.filledBlocks))
    case grader: CompressionChallengeGrader => GradingTexts.entry(grader.challenge.description)
    case _: PixelGuessingGrader => GradingTexts.entry(InteractionEditorLabel.PixelGuessing("GraderDescription"))
    case _: PixelTargetGrader => GradingTexts.entry(InteractionEditorLabel.PixelEditor("TargetGraderDescription"))
    case grader: NetworkAccuracyGrader => GradingTexts.entry(InteractionEditorLabel.NetworkEditor("AccuracyGraderDescription"),
      MessageArg.Number(grader.minimum))
    case _: MailSortingGrader => GradingTexts.entry(InteractionEditorLabel.MailEditor("SortingGraderDescription"))
    case _: MailLinkCheckGrader => GradingTexts.entry(InteractionEditorLabel.MailEditor("LinkCheckGraderDescription"))
    case grader: TurtleCommandUsageGrader =>
      GradingTexts.entry(if grader.measure == CommandUsageMeasure.OccurrencesInCode then InteractionEditorLabel.ProgrammingEditor("UsageInCodeGraderDescription")
      else InteractionEditorLabel.ProgrammingEditor("UsageInExecutionGraderDescription"),
        MessageArg.Code(grader.command.universalInterpretation()), MessageArg.Number(grader.maximum))
    case _: ProgrammingPermissionsGrader => GradingTexts.entry(ProgrammingPermissionsGrader.description)
    case _: ProtectedFunctionsGrader => GradingTexts.entry(ProtectedFunctionsGrader.description)
    case grader: ProgrammingTestGrader => MessageText.Untranslated(grader.testId)
    case grader if grader.gradingEntity == FeedbackEntity.LlmEntity =>
      if summary.entries.count(_.grader.gradingEntity == FeedbackEntity.LlmEntity) <= 1 then GradingTexts.entry(WorkbookLabel.FeedbackPanel("AiAssessment"))
      else GradingTexts.entry(WorkbookLabel.FeedbackPanel("AiCriterion"), MessageArg.Number(entry.index))
    case _ => GradingTexts.entry(WorkbookLabel.FeedbackPanel("TestNumber"), MessageArg.Number(entry.index))
  }

  /** The feedback of the entry's result; none for a hidden test or a result without feedback. */
  def feedback(entry: GradingSummary.Entry): Option[GradingText] =
    if entry.hidden then None
    else (entry.grader, entry.result.flatMap(_.additionalData)) match {
      // The text names the number of correct connections, the renderer marks the wrong ones; a correct answer with
      // explanations shows them instead (AssignmentGrader), as all connections are correct then.
      case (grader: AssignmentGrader, Some(correct: Int)) =>
        entry.result.flatMap(_.feedbackInformation).map(GradingText.Written(_)).orElse(Some(GradingText.named(
          GradingTexts.entry(InteractionEditorLabel.MatchingEditor("GraderCount"), MessageArg.Number(correct), MessageArg.Number(grader.expected.size)))))
      // The areas found, and how many marks lie beside all of them, which the renderer marks.
      case (grader: ImageMarksGrader, Some(found: Int)) =>
        val beside = entry.result.map(_.gradedState).collect { case answer: ImageMarksAnswer => ImageMarksGrader.wrongMarks(grader.areas, answer).size }.filter(_ > 0)
        Some(GradingText.Named(GradingTexts.entry(InteractionEditorLabel.ImageMarks("GraderCount"), MessageArg.Number(found), MessageArg.Number(grader.areas.size)) +:
          beside.map(count => GradingTexts.entry(InteractionEditorLabel.ImageMarks("GraderBeside"), MessageArg.Number(count))).toSeq))
      // How far the answer got, not which points are wrong.
      case (_: PointGroupsGrader, _) =>
        entry.result.map(_.gradedState).collect { case answer: PointGroupsAnswer => GradingText.named(GradingTexts.entry(InteractionEditorLabel.PointGroups("GraderCount"),
          MessageArg.Number(answer.members.count(_.nonEmpty)), MessageArg.Number(answer.count), MessageArg.Number(answer.withoutGroup)))
        }
      case (_: MailSortingGrader, Some(MailboxGradingInfo.Sorting(sorting))) =>
        Some(GradingText.named(if sorting.completed then GradingTexts.entry(InteractionEditorLabel.MailEditor("SortingGraderCount"), MessageArg.Number(sorting.correct), MessageArg.Number(sorting.total))
        else GradingTexts.entry(InteractionEditorLabel.MailEditor("SortingGraderIncomplete"), MessageArg.Number(sorting.sorted), MessageArg.Number(sorting.total))))
      case (_: MailLinkCheckGrader, Some(MailboxGradingInfo.UncheckedLinks(unchecked))) =>
        Some(GradingText.named(GradingTexts.entry(if unchecked == 0 then InteractionEditorLabel.MailEditor("LinkCheckGraderPassed")
        else InteractionEditorLabel.MailEditor("LinkCheckGraderFailed"), MessageArg.Number(unchecked))))
      // The elements the graded program uses but may not, listed by their labels or as written in code.
      case (grader: ProgrammingPermissionsGrader, _) if entry.result.exists(_.verdict.contains(Verdict.Incorrect)) =>
        val found = graded(entry).map(state => Try(grader.violations(state)).getOrElse(Nil)).getOrElse(Nil)
        Some(GradingText.named(notPermitted(found)))
      // The locked functions and dependencies the graded program changed and the given functions it lost, as written in code.
      case (grader: ProtectedFunctionsGrader, _) if entry.result.exists(_.verdict.contains(Verdict.Incorrect)) =>
        def listed(found: ProgrammingState => Seq[String], id: LanguageMapContentId) =
          graded(entry).map(state => Try(found(state)).getOrElse(Nil)).filter(_.nonEmpty)
            .map(functions => GradingTexts.entry(id, MessageArg.Code(functions.mkString(", "))))

        val parts = (listed(grader.changed, ProtectedFunctionsGrader.failed).toSeq ++ listed(grader.missing, ProtectedFunctionsGrader.missingFunctions).toSeq).toVector
        Some(if parts.isEmpty then GradingText.named(GradingTexts.entry(ProtectedFunctionsGrader.failed, MessageArg.Code("")))
        else GradingText.Named(parts))
      case _ => entry.result.flatMap(_.feedbackInformation).map(GradingText.Written(_))
    }

  /** The permission check's feedback: the elements `found` by their labels or as written in code. */
  def notPermitted(found: Seq[ProgrammingPermissionsGrader.Violation]): MessageText =
    entry(ProgrammingPermissionsGrader.failed, MessageArg.Texts(found.map(_.label.fold(entry(_), MessageText.Untranslated(_))).toVector, ", "))

  private def graded(entry: GradingSummary.Entry): Option[ProgrammingState] =
    entry.result.map(_.gradedState).collect { case state: ProgrammingState => state }
}
