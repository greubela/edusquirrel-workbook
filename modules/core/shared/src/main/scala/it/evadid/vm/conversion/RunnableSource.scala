package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{English, Python}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported, BeSourcePlaceholder}
import it.evadid.vm.types.BeDataType
import it.evadid.vm.conversion.layer.SyncPipeline
import it.evadid.vm.conversion.pythoncode.PythonModuleWriter
import it.evadid.vm.state.ProgrammingStateBeExpression

/** A program made runnable as far as it goes ([messages](../../../../../../../../../docs/architecture/messages.md#running-past-errors-d7)):
  * each part kept as source of another language than Python, which Python cannot run, becomes Python that raises
  * `EvaNotSupported` with that source's first line where a run reaches it: a statement or value as a call of
  * [[notSupported]], a class as a class whose construction raises. Everything before it runs.
  */
private[conversion] object RunnableSource {
  /** The function the raising parts call. */
  val notSupported = "_eva_not_supported"

  /** The definition of [[notSupported]] and its exception, which a module calling it leads with. */
  val definition: String =
    s"class EvaNotSupported(BaseException):\n    pass\n\n\ndef $notSupported(code):\n    raise EvaNotSupported(code)\n\n\n"

  /** `expression` with each part of another language than Python raising where it is reached. */
  def raising(expression: BeExpression): BeExpression = BeExpression.rewritten(expression) {
    case source@BeExpressionUnsupported.OfClass(name) if foreign(source) =>
      val spelled = BeDataType.ClassType(name).formatTypeForDisplay.getInLanguage(Python)
      source.copy(originalSource = s"class $spelled:\n    def __init__(self, *args, **kwargs):\n        ${call(source)}",
        parsedFromLanguage = Some(Python))
    case source: BeExpressionUnsupported if foreign(source) => source.copy(originalSource = call(source), parsedFromLanguage = Some(Python))
    case source: BeExpressionUnparsable if foreign(source) => source.copy(originalSource = call(source), parsedFromLanguage = Some(Python))
  }

  /** `module`, led by [[definition]] where it calls [[notSupported]]. */
  def withDefinition(module: String): String = if module.contains(notSupported + "(") then definition + module else module

  /** `program` prepared to run as far as it can: each part of another language raising where a run reaches it. */
  def prepared(program: ProgrammingStateBeExpression): ProgrammingStateBeExpression = program.copy(expression = raising(program.expression))

  /** A [[prepared]] program as one Python module written by `writer`, led by [[definition]] where needed: the one way a
    * program becomes runnable Python, as students see it ([[ProgrammingStateConverter.runnableModule]], by
    * [[pythoncode.PythonWriter]]) and as it runs ([[ExecutionRecording.converted]], by the recording writer), which differ
    * only in where turtle calls go. Unit tests print a program apart ([[UnitTestModule]]): they run only the subset that
    * has no part to raise, in a layout of their own.
    */
  def module(writer: PythonModuleWriter): SyncPipeline[ProgrammingStateBeExpression, String] =
    writer.written(English).map(written => withDefinition(writer.whole(written)))

  private def foreign(source: BeSourcePlaceholder): Boolean = !source.parsedFromLanguage.contains(Python)

  private def call(source: BeSourcePlaceholder): String =
    s"$notSupported(${ujson.Str(source.originalSource.trim.linesIterator.nextOption().getOrElse("")).render()})"
}
