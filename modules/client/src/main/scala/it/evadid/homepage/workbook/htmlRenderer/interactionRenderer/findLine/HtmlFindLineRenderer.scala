package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.findLine

import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.vm.conversion.{LanguageProfile, ProgramView}
import it.evadid.workbook.elements.{ContentView, DrawingSource, WorkbookContent}

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{ProgrammingLanguage, SnapLanguage}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.codemirror.StatementPicking
import it.evadid.homepage.webElements.editor.code.eva.CodeView
import it.evadid.homepage.webElements.editor.code.snap.{BlockPicking, SnapCodeEditorConfig}
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.{AtomarLineRendering, ElementCard}
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.{DerivedContentView, WorkbookContentPreview}
import it.evadid.homepage.webElements.editor.EditorShell
import it.evadid.homepage.webElements.editor.abstractions.Editor
import it.evadid.homepage.workbook.htmlRenderer.workbookEditors.{TaskEditorShell, TaskSidePanel}
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.interactions.programming.findLine.{ChosenStatement, FindLineAnswer, FindLineProgrammingExercise, WrittenStatements}
import it.evadid.vm.state.snap.SnapBlockMarks
import it.evadid.workbook.sync.UpdateImportance

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** The drawing with its highlighted line beside the read-only program ([[CodeView]], in the line previewed at most the
  * preview height like every program there) whose
  * statements are chosen by clicking their lines, or in Snap their blocks: the statement under the pointer is marked, a
  * click saves it as the answer, and the check button grades it
  * ([[it.evadid.workbook.interactions.programming.findLine.FindLineGrader]]).
  * The program shows in the workbook's programming language, chosen in its navigation, where the exercise offers it; written statements come from
  * [[WrittenStatements]], the same that grading reads. The program card also opens the program in a fullscreen editor
  * ([[TaskEditorShell]]), whose side panel holds the drawing and below it the check, in one tab ([[TaskSidePanel.Checks.InTask]]).
  */
object HtmlFindLineRenderer extends LineBasedRenderingFactory[FindLineProgrammingExercise] {

  override protected def createRendering(fullInfo: FullInfo, e: FindLineProgrammingExercise): AtomarLineRendering = {
    val answer = fullInfo.interactions.boundVar(e, UpdateImportance.MAJOR)
    val choice = fullInfo.homepage.programmingLanguage

    def label(id: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(id)

    // Written off the rendering path, once per shown language; the previous language stays until the next is ready.
    val written: Signal[Option[WrittenStatements]] = choice.signal
      .map(language => if e.languages.contains(language) then language else e.languages.head).distinct
      .flatMapSwitch(language => EventStream.fromFuture(Future(WrittenStatements.of(e.program, language).toOption)))
      .toSignal(None)

    def chosenIn(language: ProgrammingLanguage): Signal[Option[Int]] = answer.signal.map(_.chosen.filter(_.language == language).map(_.place))

    def choose(language: ProgrammingLanguage)(place: Int): Unit = answer.set(FindLineAnswer(Some(ChosenStatement(language, place))))

    def picking(language: ProgrammingLanguage): Option[StatementPicking] = Some(StatementPicking(
      written.map(found => (line: Int) => found.collect { case source: WrittenStatements.Source if source.language == language => source }
        .flatMap(_.statementOn(line))),
      chosenIn(language), choose(language)))

    val blockPicking = BlockPicking(SnapBlockMarks.numberIn, SnapBlockMarks.withoutMark, chosenIn(SnapLanguage), choose(SnapLanguage))

    val shown = written.map(_.map {
      case source: WrittenStatements.Source => CodeView.Shown.Source(source.language, source.text, e.program.availableDependencies)
      case blocks: WrittenStatements.Blocks => CodeView.Shown.Blocks(blocks.project)
    })

    def code(): Element = CodeView(shown, fullInfo.signals.currentLanguage, fullInfo.signals.flowchartShown, SnapCodeEditorConfig(),
      picking, Some(blockPicking))

    // Built anew for the overview line and for the fullscreen editor, which show it at the same time. The line previews it
    // as every program in an overview line ([[WorkbookContentPreview.program]]): at most the preview height, whole when
    // enlarged or in the editor.
    def program(inEditor: Boolean): Element = div(cls := "find-line-program",
      if inEditor then code() else WorkbookContentPreview.program(fullInfo, label(InteractionEditorLabel.FindLineEditor("Program")), code),
      p(cls := "find-line-choice", aria.live := "polite",
        text <-- answer.signal.map(_.chosen).combineWith(label(InteractionEditorLabel.FindLineEditor("Chosen")),
          label(InteractionEditorLabel.FindLineEditor("ChosenBlock")), label(InteractionEditorLabel.FindLineEditor("NoChoice"))).map {
          case (Some(chosen), _, block, _) if LanguageProfile.view(chosen.language) == ProgramView.SnapBlocks => block.filledIn(Seq(chosen.language.name))
          case (Some(chosen), line, _, _) => line.filledIn(Seq(chosen.place.toString, chosen.language.name))
          case (None, _, _, none) => none
        }),
      Option.unless(inEditor)(AtomarLineRendering.editorActions(fullInfo, e, () => editor())))

    // The drawing is a view, shown once the program's run is known; choosing the statement in the program is the interaction.
    def drawingCard(): ElementCard = {
      val heading = InteractionEditorLabel.FindLineEditor("Drawing")
      val view = e.drawing(fullInfo.workbookContextInformation).map(graphic => ContentView.Drawing(DrawingSource.Fixed(graphic), Some(e.lineIndex)))
      ElementCard.preview(fullInfo, WorkbookContent(heading), div(child.maybe <-- EventStream.fromFuture(view)
        .map(shown => Some(DerivedContentView(DerivedContentView.Sources(fullInfo), shown, label(heading)))).toSignal(None)))
    }

    /** The program over the whole screen beside the side panel: the drawing and the check below it. */
    def editor(): EditorShell = TaskEditorShell(FindLineEditor(answer, () => program(inEditor = true)),
      TaskSidePanel(fullInfo, e, None, fullInfo.reporters.reportersFor(e).grading, Seq(drawingCard()),
        DerivedContentView.Sources(fullInfo), TaskSidePanel.Checks.InTask))

    AtomarLineRendering.cardLine(fullInfo, e, Seq(drawingCard(),
      ElementCard(fullInfo, WorkbookContent(InteractionEditorLabel.FindLineEditor("Program")), program(inEditor = false))))
  }

  /** The program to choose the statement in, over the whole screen; `program` draws it bound to `answer`. */
  private final case class FindLineEditor(answer: Var[FindLineAnswer], program: () => Element) extends Editor[FindLineAnswer] {
    override def getDomElement(): Element = div(cls := "find-line-editor", program())
  }
}
