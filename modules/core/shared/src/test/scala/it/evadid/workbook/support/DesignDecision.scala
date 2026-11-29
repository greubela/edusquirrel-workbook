package it.evadid.workbook.support

/** Tags a test that pins a design decision (a default, an order, a wording) rather than correctness. Change such a test
  * deliberately together with the decision; `testOnly -- --exclude-tags=DesignDecision` runs the others.
  */
val DesignDecision: munit.Tag = new munit.Tag("DesignDecision")
