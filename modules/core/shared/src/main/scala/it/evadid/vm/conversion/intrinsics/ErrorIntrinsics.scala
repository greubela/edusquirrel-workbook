package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python, Scala}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeIntrinsic, SharedFunction}
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.conversion.layer.{PatternInfo, PipelineSteps}
import it.evadid.vm.conversion.neutral.NeutralOperator
import it.evadid.vm.execution.behaviour.{Behaviour, RuntimeValue}
import it.evadid.vm.modules.{ErrorFunctionality, SystemFunctionality}
import it.evadid.vm.types.BeDataType
import it.evadid.vm.naming.{ErrorKind, ErrorNames}

/** Errors ([[ErrorFunctionality]]). Their classes' names are [[ErrorNames.nameIn]]'s, as a program writes them
  * also where it calls nothing (in a handler, as a type), so making one is syntax here. An error shown as text is its
  * message, as in Python, where `print(e)` and `str(e)` show it.
  */
private[vm] object ErrorIntrinsics extends IntrinsicTheme {
  import IntrinsicTheme.*

  override val operations: Seq[SharedOperation] = ErrorKind.values.toSeq.map(kind =>
    SharedOperation.fixed(ErrorFunctionality.constructor(kind))(Java -> syntax, Scala -> syntax, Python -> syntax)(
      Behaviour.Computed(operands => RuntimeValue.Error(kind, operands.allShown.mkString)))) :+
    SharedOperation(SharedFunction(BeIntrinsic.Error, ErrorFunctionality.message.universalName), OperationSignature.OfReceiver({
      case dataType if ErrorFunctionality.kindOf(dataType).nonEmpty => ErrorFunctionality.message
    }), Map(Java -> method("getMessage"), Scala -> method("getMessage"), Python -> syntax), Behaviour.Computed(operands => RuntimeValue.Text(operands.allShown.mkString)))

  /** Relevant: written back, `"…" + e` reads `"…" + e.getMessage()`. Java and Scala show an error with its class's name before
    * its message, Python and the shared tree without: reading shows the message alone and says so.
    */
  val shownByMessage: Map[ProgrammingLanguage, PatternInfo] = Seq(Java, Scala).map(language =>
    language -> PatternInfo(s"${PipelineSteps.languagePrefix(language)}-error-shown-by-message", relevant = true)).toMap

  /** `values` shown as text, each error as its message, with the pattern reporting that `language` shows it otherwise. */
  def shown(language: ProgrammingLanguage, values: List[BeExpression]): (List[BeExpression], Option[PatternInfo]) =
    if !shownByMessage.contains(language) || values.forall(ErrorFunctionality.kindOf(_).isEmpty) then (values, None)
    else (values.map(value => if ErrorFunctionality.kindOf(value).isEmpty then value else ErrorFunctionality.messageOf(value)), shownByMessage.get(language))

  override private[conversion] lazy val resolutions: Seq[TypedResolution] = Seq(
    TypedResolution.methods(this)((_, error, _) => Right(ErrorFunctionality.messageOf(error))),
    (language, use) => use match {
      // The conversion to text has one name in every language.
      case TypedUse.Function("str", List(error)) if ErrorFunctionality.kindOf(error).nonEmpty =>
        Some(Resolved.Bound(ErrorFunctionality.messageOf(error), shown(language, List(error))._2))
      case TypedUse.Function(name, values) => SharedOperations.named(name).flatMap(_.intrinsic).filter(SystemFunctionality.intrinsics)
        .flatMap(output => shownAs(language, values)(BeFunctionCall(SystemFunctionality.function(output, values.size), _)))
      case TypedUse.Operator(NeutralOperator.Plus, first, second)
        if Seq(first, second).exists(_.staticInformationExpression.staticType == BeDataType.String) =>
        SharedOperations.operator("+", ofText = true).flatMap(_.definitions.headOption).flatMap(joined =>
          shownAs(language, List(first, second))(BeFunctionCall(joined, _)))
      case _ => None
    })

  /** `values` as `use` shows them, if that is otherwise than `language` does. */
  private def shownAs(language: ProgrammingLanguage, values: List[BeExpression])(use: List[BeExpression] => BeExpression): Option[Resolved] =
    shown(language, values) match {
      case (_, None) => None
      case (messages, reported) => Some(Resolved.Bound(use(messages), reported))
    }
}
