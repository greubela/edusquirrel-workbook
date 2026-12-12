package it.evadid.workbook.interactions.programming.state

/** The files of `src/test/resources/gdp-deployed` of the shared tests, read on the JVM. */
private[workbook] object GdpDeployedFixtures {
  def read(path: String): String = {
    val source = scala.io.Source.fromFile(s"modules/core/shared/src/test/resources/gdp-deployed/$path")(using scala.io.Codec.UTF8)
    try source.mkString finally source.close()
  }
}
