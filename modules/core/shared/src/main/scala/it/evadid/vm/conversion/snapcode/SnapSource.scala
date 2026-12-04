package it.evadid.vm.conversion.snapcode

import it.evadid.vm.code.errors.ProgrammingConversionException
import it.evadid.vm.conversion.turtlestitchexpression.{TurtleStitchModelMapper, TurtleStitchProgramModel}
import it.evadid.vm.conversion.SourceSteps
import it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel
import scala.util.Try

/** Snap's steps ([[SourceParsing.snap]]): lexical tokens, the XML document and the TurtleStitch project. A Snap state or
  * module reaches the shared tree only through Snap's frontend ([[SnapFrontend.parse]]).
  */
private[vm] final class SnapSource private[snapcode] (val source: String) {
  lazy val structured: SnapSourceStructured = SourceSteps.snapStructure(source).toOption
    .getOrElse(throw IllegalStateException("Reading the Snap XML structure failed."))

  private lazy val nodes: Either[SyntaxFailure, Vector[SnapScalaModel.Node]] =
    if source.length > SnapSource.maxCharacters then Left(SyntaxFailure("Snap XML exceeds the 64 MiB input limit.", 0, 1, 1))
    else SourceSteps.snapDocument(structured).toOption.getOrElse(Left(SyntaxFailure("Reading the Snap XML failed.", 0, 1, 1)))

  /** The document; it requires exactly one root element. */
  lazy val syntax: Either[SyntaxFailure, SnapScalaModel.Document] = nodes.flatMap(values =>
    Try(SnapScalaModel.Document(values)).toEither.left.map(error =>
      SyntaxFailure(Option(error.getMessage).getOrElse("Invalid Snap document."), 0, 1, 1)))

  // Snap copies a sequence of blocks without a script wrapper.
  private lazy val documentForProject: Either[SyntaxFailure, SnapScalaModel.Document] = {
    val text = source.trim
    if (text.startsWith("<block") && !text.startsWith("<blocks")) || text.startsWith("<custom-block") then
      nodes.map(values => SnapScalaModel.Document(Vector(
        SnapScalaModel.classify(SnapScalaModel.Element("script", children = values)))))
    else syntax
  }

  private lazy val readable: Either[ProgrammingConversionException, Option[SnapScalaModel.Document]] =
    if source.trim.isEmpty then Right(None) else documentForProject.map(Some(_)).left.map(_.unparsable())

  lazy val project: Either[ProgrammingConversionException, TurtleStitchProgramModel.Project] =
    readable.map(_.fold(TurtleStitchModelMapper.EmptyProject)(TurtleStitchModelMapper.toProject))

  /** Blocks without a shared (Python) form, which Snap's adjusting step rejects ([[SnapFrontend.adjust]]). */
  lazy val unsupportedSelectors: Either[ProgrammingConversionException, List[String]] =
    for { document <- readable; loaded <- project } yield document.fold(Nil)(document => SnapUnsupported.selectors(loaded, Some(document)))
}

private[vm] object SnapSource {
  private val maxCharacters = 64 * 1024 * 1024
}
