package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported, BeSourcePlaceholder}
import it.evadid.vm.types.BeDataType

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
    s"class EvaNotSupported(Exception):\n    pass\n\n\ndef $notSupported(code):\n    raise EvaNotSupported(code)\n\n\n"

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

  private def foreign(source: BeSourcePlaceholder): Boolean = !source.parsedFromLanguage.contains(Python)

  private def call(source: BeSourcePlaceholder): String =
    s"$notSupported(${ujson.Str(source.originalSource.trim.linesIterator.nextOption().getOrElse("")).render()})"
}
