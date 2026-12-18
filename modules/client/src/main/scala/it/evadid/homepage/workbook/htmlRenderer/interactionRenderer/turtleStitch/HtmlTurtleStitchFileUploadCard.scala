package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch


import it.evadid.homepage.control.model.FullInfo

import it.evadid.workbook.abstractions.InteractionFormat.TurtleProjectFormat

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.{FileChoice, HtmlButtonElement}
import it.evadid.workbook.abstractions.WorkbookInteractionElement
import it.evadid.core.datastructures.language.AppLanguage.SnapLanguage
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.project.{RawProgram, SourceKind}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleStitchRecreateShapeInteractionLegacy
import it.evadid.workbook.sync.UpdateImportance
import org.scalajs.dom.File

import java.time.Instant
import scala.concurrent.{ExecutionContext, Future}
import scala.util.{Failure, Success}


private[turtleStitch] case class HtmlTurtleStitchFileUploadCard(fullInfo: FullInfo, workbookInteraction: WorkbookInteractionElement[TurtleProjectFormat.type], label: LanguageMapContentId) extends HtmlAppElement {

  private val acceptedTypes: Seq[String] = List("text/turtle", "text/xml")

  private lazy val choice = FileChoice(acceptedTypes.mkString(","), multiple = false, files => onNewFileSelected(files.head), hidden = true)
  private lazy val buttonElement: Element = HtmlButtonElement.withTextLabel(fullInfo, label, _ => choice.open()).getDomElement()

  /** The uploaded project's XML converted by the convert pipeline to a Snap state, which becomes the answer; a file
    * that does not read as a Snap project changes nothing.
    */
  private def onFileReadSuccessfully(bytes: Array[Byte]): Unit = {
    val upload = RawProgram.single(new String(bytes, "UTF-8"), SourceKind.SnapProject)
    Future(ProgrammingStateConverter.convert(upload, SnapLanguage, TurtleStitchRecreateShapeInteractionLegacy.dependencies).toEither)(using ExecutionContext.global)
      .foreach {
        case Right(converted) => fullInfo.interactions.setStateFromUserInteraction(workbookInteraction, converted.state, UpdateImportance.MAJOR, Instant.now())
        case Left(error) => println("[WARN] the uploaded TurtleStitch project does not read: " + error.getMessage)
      }(using ExecutionContext.global)
  }

  private def onNewFileSelected(file: File): Unit = {
    fullInfo.contentControl.fileFactory.fromFile(file).loadData().onComplete {
      case Success(data) => onFileReadSuccessfully(data.data)
      case Failure(error) => println("[WARN] could not load file, ignoring content: " + error.getMessage)
    }(using ExecutionContext.global)

  }

  def getDomElement(): Element = div(choice.input, buttonElement)

}
