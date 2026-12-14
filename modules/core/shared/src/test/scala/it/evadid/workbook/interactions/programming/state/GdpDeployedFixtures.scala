package it.evadid.workbook.interactions.programming.state

import it.evadid.core.util.io.TestFiles

/** The samples of data the version deployed for the GdP course wrote. */
private[workbook] object GdpDeployedFixtures {
  def read(path: String): String = TestFiles.read(s"modules/core/shared/src/test/resources/gdp-deployed/$path")
}
