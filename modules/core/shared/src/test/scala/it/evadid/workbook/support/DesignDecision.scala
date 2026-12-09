package it.evadid.workbook.support

/** Tags a test that pins a product rule (where an editor opens, which language wins) rather than correctness. Change
  * such a test deliberately together with the rule; `testOnly -- --exclude-tags=DesignDecision` runs the others.
  */
val DesignDecision: munit.Tag = new munit.Tag("DesignDecision")
