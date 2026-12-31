package it.evadid.homepage.webElements.editor.code.eva.debug

import it.evadid.homepage.webElements.editor.code.eva.program.RequestedAnnotation
import it.evadid.vm.execution.{ExecutionLimits, ProgramRunRecord, ProgramRecording, ProgramRunRequest, ProgramEngine}

/** The stepped runs of an answer that the debugger shows: `annotation` is the answer's run annotation, which the
  * debugger requests for `request`, a run from the program's start that records up to `maxSteps` steps
  * and the calls of the program's own functions.
  */
final case class SteppedRuns(annotation: RequestedAnnotation[ProgramRunRecord], maxSteps: Int = ExecutionLimits.defaultRecordedSteps) {
  val request: ProgramRunRequest = ProgramRunRequest(limits = ExecutionLimits(maxRecordedSteps = maxSteps), recording = ProgramRecording.Steps, recordCalls = true,
    engine = ProgramEngine.Pyodide)
}
