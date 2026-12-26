package it.evadid.vm.execution.unittest

import it.evadid.vm.execution.ExecutionOutcome
import upickle.default.ReadWriter
import upickle.implicits.key

/** The verdict of a unit test: it passed, or it failed and why. A run that reached no verdict (no Python, an invalid
  * test) is no verdict but a failed run ([[ProgrammingTestRunner.execute]]).
  */
enum BeTestResult derives ReadWriter {
  @key("Passed") case Passed
  @key("Failed") case Failed(why: TestFailure)
}

/** Why a test failed: an assertion of the test, or the program's own outcome, as a console run shows it (it cannot be
  * read or started, raised an error, or exceeded its limits); an endless loop is a fault of the program.
  */
enum TestFailure derives ReadWriter {
  @key("Assertion") case Assertion
  @key("Program") case Program(outcome: ExecutionOutcome)
}
