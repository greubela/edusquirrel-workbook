package it.evadid.workbook.elements

import it.evadid.vm.execution.ProgramEntry
import it.evadid.workbook.elements.WorkbookContent.DerivedContent

/** What a test shows of the answer it checks, beside its result, as derived content of the answer: `visualisations`,
  * such as the answer's drawing against the target, and `outputs` of the run it checks, such as its console or its
  * drawing step by step. Both follow the current answer, so they show before and while it is checked. `entry` is where
  * the test runs the program, for a test that runs it.
  */
final case class TestViews(visualisations: Seq[DerivedContent], outputs: Seq[DerivedContent], entry: Option[ProgramEntry] = None)

object TestViews {
  val none: TestViews = TestViews(Nil, Nil)
}
