package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.findLine

import it.evadid.workbook.interactions.programming.forms.ShownCode
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.vm.conversion.{LanguageProfile, ProgramView}
import it.evadid.workbook.elements.{ContentView, DrawingMark, DrawingSource, WorkbookContent}

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{ProgrammingLanguage, SnapLanguage}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.codemirror.StatementPicking
import it.evadid.homepage.webElements.editor.code.eva.CodeView
import it.evadid.homepage.webElements.editor.code.snap.{BlockPicking, SnapCodeEditorConfig}
import it.evadid.homepage.workbook.htmlRenderer.{AnswerBinding, AnswerView}
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.{AtomarLineRendering, ElementCard}
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.{DerivedContentView, WorkbookContentPreview}
import it.evadid.homepage.webElements.editor.abstractions.Editor
import it.evadid.homepage.workbook.htmlRenderer.workbookEditors.TaskSidePanel
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.abstractions.InteractionFormat.FindLineInteractionFormat
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.interactions.programming.findLine.{ChosenStatement, FindLineAnswer, FindLineProgrammingExercise, WrittenStatements}
import it.evadid.vm.state.snap.SnapBlockMarks

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** The drawing with its highlighted line beside the read-only program ([[CodeView]], in the line previewed at most the
  * preview height like every program there) whose
  * statements are chosen by clicking their lines, or in Snap their blocks: the statement under the pointer is marked, a
  * click saves it as the answer, and the check button grades it
  * ([[it.evadid.workbook.interactions.programming.findLine.FindLineGrader]]).
  * The program shows in the workbook's programming language, chosen in its navigation, where the exercise offers it; written statements come from
  * [[WrittenStatements]], the same that grading reads. The program card also opens the program in a fullscreen editor,
  * whose side panel holds the drawing and below it the check, in one tab ([[TaskSidePanel.Checks.InTask]]). A reviewer
  * sees another person's choice in the language it was made in ([[overview]]).
  */
object HtmlFindLineRenderer extends AnswerView.Factory[FindLineInteractionFormat.type, FindLineProgrammingExercise] {

  override def answerView(fullInfo: FullInfo, e: FindLineProgrammingExercise, answer: AnswerBinding[FindLineAnswer]): AnswerView = {
    val program = ProgramToPick(fullInfo, e, answer.answer.signal, workbookLanguage(fullInfo, e),
      Some(chosen => answer.answer.set(FindLineAnswer(Some(chosen)))))
    val preview = WorkbookContentPreview.unframedProgram(program.code)
    AnswerView.Card(Heading, AnswerView.Preview.Operated(_ => program.content(preview.content)),
      () => FindLineEditor(answer.answer, () => program.content(program.code())), () => Seq(drawingCard(fullInfo, e)), TaskSidePanel.Checks.InTask, preview.clipped)
  }

  /** The program alone, in the language of the last choice (without one, the workbook's) and around the chosen statement, which cannot be changed
    * there: the drawing is the same for everyone.
    */
  override def overview(fullInfo: FullInfo, e: FindLineProgrammingExercise,
      history: InteractionHistory[FindLineInteractionFormat.type]): Option[Element] = {
    val answer = history.latestAnswer.fold(FindLineAnswer.empty)(_.value)
    val program = ProgramToPick(fullInfo, e, Val(answer), answer.chosen.fold(workbookLanguage(fullInfo, e))(chosen => Val(chosen.language)), None)
    val preview = WorkbookContentPreview.unframedProgram(program.code, CodeView.chosenMark)
    Some(AtomarLineRendering.cardLineContent(e, Seq(ElementCard.preview(fullInfo, WorkbookContent(Heading),
      program.content(preview.content), preview.clipped))))
  }

  /** The workbook's programming language where `e` offers it, else the first `e` offers. */
  private def workbookLanguage(fullInfo: FullInfo, e: FindLineProgrammingExercise): Signal[ProgrammingLanguage] =
    CodeView.shownLanguage(fullInfo.homepage.programmingLanguage.signal, Val(e.languages))

  private val Heading = InteractionEditorLabel.FindLineEditor("Program")

  // The drawing is a view, shown once the program's run is known; choosing the statement in the program is the interaction.
  private def drawingCard(fullInfo: FullInfo, e: FindLineProgrammingExercise): ElementCard = {
    val heading = InteractionEditorLabel.FindLineEditor("Drawing")
    val view = e.drawing(fullInfo.workbookContextInformation).map(graphic => ContentView.Drawing(DrawingSource.Fixed(graphic), Some(DrawingMark.Line(e.lineIndex))))
    ElementCard.preview(fullInfo, WorkbookContent(heading), div(child.maybe <-- EventStream.fromFuture(view)
      .map(shown => Some(DerivedContentView(DerivedContentView.Sources(fullInfo), shown, fullInfo.signals.textSignal(heading)))).toSignal(None)))
  }

  /** `e`'s program written in `language`, with the statement chosen in `answer` marked; a click passes the statement
    * under the pointer to `choose`, without which the choice is only shown.
    */
  private final class ProgramToPick(fullInfo: FullInfo, e: FindLineProgrammingExercise, answer: Signal[FindLineAnswer],
      language: Signal[ProgrammingLanguage], choose: Option[ChosenStatement => Unit]) {
    // Written off the rendering path, once per shown language; the previous language stays until the next is ready.
    private val written: Signal[Option[WrittenStatements]] = language
      .flatMapSwitch(shown => EventStream.fromFuture(Future(WrittenStatements.of(e.program, shown).toOption)))
      .toSignal(None)

    private val shown = written.map(_.map {
      case source: WrittenStatements.Source => ShownCode.Source(source.language, source.text, e.program.availableDependencies)
      case blocks: WrittenStatements.Blocks => ShownCode.Blocks(Some(blocks.project.projectXml))
    })

    private def label(id: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(id)

    private def chosenIn(language: ProgrammingLanguage): Signal[Option[Int]] =
      answer.map(_.chosen.filter(_.language == language).map(_.place))

    private def choosing(language: ProgrammingLanguage): Option[Int => Unit] =
      choose.map(chosen => place => chosen(ChosenStatement(language, place)))

    private def picking(language: ProgrammingLanguage): Option[StatementPicking] = Some(StatementPicking(
      written.map(found => (line: Int) => found.collect { case source: WrittenStatements.Source if source.language == language => source }
        .flatMap(_.statementOn(line))),
      chosenIn(language), choosing(language)))

    /** The program, built anew for each place that shows it: the line and the fullscreen editor do so at the same time. */
    def code(): Element = CodeView(shown, fullInfo.signals.currentLanguage, fullInfo.signals.flowchartShown, SnapCodeEditorConfig(),
      picking, Some(BlockPicking(SnapBlockMarks.numberIn, SnapBlockMarks.withoutMark, chosenIn(SnapLanguage), choosing(SnapLanguage))))

    /** `program` with the choice in words below it. */
    def content(program: Element): HtmlElement = div(cls := "find-line-program", program,
      p(cls := "find-line-choice", aria.live := "polite",
        text <-- answer.map(_.chosen).combineWith(label(InteractionEditorLabel.FindLineEditor("Chosen")),
          label(InteractionEditorLabel.FindLineEditor("ChosenBlock")), label(InteractionEditorLabel.FindLineEditor("NoChoice"))).map {
          case (Some(chosen), _, block, _) if LanguageProfile.view(chosen.language) == ProgramView.SnapBlocks => block.filledIn(Seq(chosen.language.name))
          case (Some(chosen), line, _, _) => line.filledIn(Seq(chosen.place.toString, chosen.language.name))
          case (None, _, _, none) => none
        }))
  }

  /** The program to choose the statement in, over the whole screen; `program` draws it bound to `answer`. */
  private final case class FindLineEditor(answer: Var[FindLineAnswer], program: () => Element) extends Editor[FindLineAnswer] {
    override def getDomElement(): Element = div(cls := "find-line-editor", program())
  }
}
