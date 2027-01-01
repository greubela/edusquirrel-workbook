package it.evadid.workbook.interactions.programming.programmingExerciseTurtle

/** The files a turtle drawing is downloaded as: an image ([[TurtleSceneSvg.file]], which the browser turns into a PNG) or
  * an embroidery machine's file ([[it.evadid.vm.execution.turtle.EmbroideryFile]]). They are no project formats
  * ([[it.evadid.vm.conversion.project.ProgrammingProjectFormat]]): no program can be read from them.
  */
enum TurtleImageFormat(val fileExtension: String, val mediaType: String) {
  case Png extends TurtleImageFormat("png", "image/png")
  case Svg extends TurtleImageFormat("svg", "image/svg+xml")
  case Dst extends TurtleImageFormat("dst", "application/octet-stream")

  /** The format's name as students read it. */
  def displayName: String = fileExtension.toUpperCase
}
