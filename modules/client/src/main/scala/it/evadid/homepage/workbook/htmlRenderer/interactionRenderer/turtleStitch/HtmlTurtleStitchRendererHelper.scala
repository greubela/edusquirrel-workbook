package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch

import it.evadid.workbook.abstractions.InteractionEditorLabel

import it.evadid.homepage.webElements.editor.code.EvaEditor.CodeView
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.workbook.abstractions.InteractionFormat.TurtleProjectFormat

import it.evadid.workbook.interactions.programming.state.ProgrammingState
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.file
import it.evadid.core.datastructures.file.FileDescription
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.state.StateHelper.{RichObservableValue, RichSignal}
import it.evadid.core.datastructures.state.async.AsyncData
import it.evadid.core.util.InfoUtil
import it.evadid.homepage.webElements.basic.{HtmlButtonElement, HtmlImageElement}
import it.evadid.homepage.webElements.editor.code.EvaEditor.EvaEditor
import it.evadid.homepage.webElements.editor.code.SnapEditor.SnapPreviewEditor
import it.evadid.homepage.webElements.editor.code.SnapEditor.SnapCodeEditorConfig
import it.evadid.homepage.workbook.htmlRenderer.LaminarRenderHelper
import it.evadid.workbook.abstractions.WorkbookInteractionElement
import it.evadid.homepage.webElements.basic.FullImage

import scala.concurrent.ExecutionContext
import scala.util.{Failure, Success}

object HtmlTurtleStitchRendererHelper {

  private def laminarHelper(fullInfo: FullInfo): LaminarRenderHelper = LaminarRenderHelper(fullInfo)

  /*
   * Basic Elements
   */
  def renderProjectEmpty(fullInfo: FullInfo): Element = {
    div(text <-- fullInfo.signals.textSignal(InteractionEditorLabel.TurtleStitch("MissingUpload")))
  }

  /*
  * Reusable Card Elements
   */
  def renderDownloadButton(fullInfo: FullInfo, label: LanguageMapContentId, projectRelativeToResources: String): Element = {
    val projectFromFile: file.FileDescription = fullInfo.contentControl.fileFactory.relativeToTechnicalResources(projectRelativeToResources)
    val desiredFilename: String = InfoUtil.downloadName("TurtleStitch " + projectFromFile.structure.filenameWithoutExtension) + projectFromFile.structure.extensionWithPointOrEmpty
    HtmlButtonElement.withTextLabel(fullInfo, label, event =>
      projectFromFile.loadData().onComplete {
        case Success(projectData) => fullInfo.contentControl.downloadToDisc.downloadFile(desiredFilename, projectData.data)
        case Failure(err) => println("HtmlExploreTurtleStitchExploreProjectRenderer::downloadButton error: " + err.getMessage)
      }(using ExecutionContext.global), HtmlButtonElement.stdConfig).getDomElement()
  }

  /** Downloads the uploaded project as Snap XML; nothing before an upload. */
  def renderDownloadButton(fullInfo: FullInfo, label: LanguageMapContentId, workbookInteraction: WorkbookInteractionElement[TurtleProjectFormat.type]): Element = {
    val desiredFilename: String = InfoUtil.downloadName("TurtleStitch " + workbookInteraction.elementId) + ".xml"
    HtmlButtonElement.withTextLabel(fullInfo, label, event =>
      uploaded(fullInfo.interactions.currentValue(workbookInteraction), workbookInteraction).foreach(project =>
        fullInfo.contentControl.downloadToDisc.downloadFile(desiredFilename, project.toSnapXml)), HtmlButtonElement.stdConfig).getDomElement()
  }

  /** The uploaded project of `answer`, as readers read it ([[ProgrammingState.readable]]); none before an upload. */
  private def uploaded(answer: ProgrammingState, workbookInteraction: WorkbookInteractionElement[TurtleProjectFormat.type]): Option[ProgrammingState] =
    Option.when(answer != workbookInteraction.defaultValue)(ProgrammingState.readable(answer))

  def cardHeadline(fullInfo: FullInfo, label: LanguageMapContentId): Element = h3(
    text <-- fullInfo.signals.textSignal(label)
  )

  def renderUploadButton(fullInfo: FullInfo, workbookInteraction: WorkbookInteractionElement[TurtleProjectFormat.type], label: LanguageMapContentId = InteractionEditorLabel.TurtleStitch("UploadButton")): Element = {
    HtmlTurtleStitchFileUploadCard(fullInfo, workbookInteraction, label).getDomElement()
  }

  /*
  Project Preview
   */

  def renderProjectPreviewImage(fullInfo: FullInfo, workbookInteraction: WorkbookInteractionElement[TurtleProjectFormat.type]): Element = {
    // Before an upload, there is no preview.
    renderProjectCodePreview(fullInfo, fullInfo.interactions.answerSignal(workbookInteraction).map(uploaded(_, workbookInteraction)))
  }

  def renderProjectPreviewImage(fullInfo: FullInfo, filenameRelToResources: String): Element = {
    val fileDescription: FileDescription = fullInfo.contentControl.fileFactory.relativeToTechnicalResources(filenameRelToResources)
    val xmlAsync: AsyncData[Nothing, String] = AsyncData.forFuture(fileDescription.loadData()).map(_.fileDataAsUtf8String)
    // A provided project is fixed content, read by converter 1.
    renderProjectCodePreview(fullInfo, xmlAsync.observeLoadedValues.toEventStream()
      .map(xml => Some(ProgrammingState.fromRaw(xml, SnapLanguage, KnownDependencies.libraries))))

  }

  /*
  Project Preview Helper
   */

  private def renderProjectCodePreview(fullInfo: FullInfo, project: Observable[Option[ProgrammingState]]): Element = {

    // Workbooks without programming languages keep their Snap! projects as blocks. The projects draw: they are read as
    // programs depending on every library an exercise can give.
    val offered = fullInfo.signals.availableProgrammingLanguages.map(languages => if languages.isEmpty then Seq(SnapLanguage) else languages)
    div(
      cls := "preview-card",
      div(
        cls := "preview-content",
        child <-- project.map(_.fold(emptyNode)(program => CodeView.selectedProgram(Val(program),
          fullInfo.homepage.programmingLanguage, offered,
          fullInfo.signals.textSignal(CodeView.tabsLabel), fullInfo.signals.currentLanguage, SnapCodeEditorConfig.Testing)))
      )
    )

  }

}
