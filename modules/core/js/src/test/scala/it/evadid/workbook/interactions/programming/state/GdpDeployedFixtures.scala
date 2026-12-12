package it.evadid.workbook.interactions.programming.state

import scala.scalajs.js

/** The files of `src/test/resources/gdp-deployed` of the shared tests, read by the Node test runner. */
private[workbook] object GdpDeployedFixtures {
  private val fs = js.Dynamic.global.require("fs")

  def read(path: String): String =
    fs.readFileSync(s"modules/core/shared/src/test/resources/gdp-deployed/$path", "utf8").asInstanceOf[String]
}
