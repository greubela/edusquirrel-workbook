package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.code.defining.{BeFunctionSignature, BeIntrinsic, SharedFunction}
import it.evadid.vm.conversion.neutral.{NeutralExpression, NeutralOperator}
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.execution.behaviour.Behaviour
import it.evadid.vm.types.BeDataType

/** Everything about one operation the languages share, in one entry, composed of parts that know nothing of each other:
  * what a program calls (`signature`), how each language writes it (`notations`; none for a language that cannot) and what
  * the shared runtime does (`behaviour`). The shared tree holds only which `function` a call means; the entry is found by it
  * ([[SharedOperations.of]]). Intrinsics and operators are operations alike.
  */
private[vm] final case class SharedOperation(function: SharedFunction, signature: OperationSignature,
    notations: Map[ProgrammingLanguage, Notation], behaviour: Behaviour) {

  /** How `language` writes the operation. */
  def written(language: ProgrammingLanguage): Option[SourceForm] = notations.get(language).map(_.written)

  /** Every form `language` has for the operation. */
  def forms(language: ProgrammingLanguage): Seq[SourceForm] = notations.get(language).toSeq.flatMap(_.forms)

  /** The method names `language` reads the operation as, the written one first if it is a method. */
  def methods(language: ProgrammingLanguage): Seq[String] = forms(language).collect { case SourceForm.Method(name) => name }

  /** The functions `language` calls with the operation's operands by a plain name (`len`, `index_of`). */
  def functions(language: ProgrammingLanguage): Seq[String] = forms(language).collect { case SourceForm.Call(Seq(name), Nil) => name }

  /** The neutral layer's call of the operation with `operands`, where its name alone tells which operation it is; one a type
    * decides is the binder's ([[TypedResolution]]).
    */
  def called(operands: Seq[NeutralExpression]): Option[NeutralExpression] = (function, signature) match {
    case (SharedFunction.Operator(symbol), _) => NeutralOperator.bySymbol(symbol).zip(Option.when(operands.size == 2)(operands)).map {
      case (operator, both) => E.Binary(operator, both.head, both(1))
    }
    case (_, OperationSignature.Fixed(_) | OperationSignature.Variadic(_)) => definitions.headOption.map(definition =>
      E.Call(definition.owner.map(_.name.universalInterpretation()).toSeq :+ definition.universalName, operands))
    case _ => None
  }

  /** The signatures that are the same for every call. */
  def definitions: Seq[BeFunctionSignature] = signature match {
    case OperationSignature.Fixed(signatures) => signatures
    case OperationSignature.Variadic(one) => Seq(one)
    case _ => Nil
  }

  /** The signature of the operation as a method of a value of type `receiver`, without that value, if it is one there. */
  def methodOf(receiver: BeDataType): Option[BeFunctionSignature] = signature match {
    case OperationSignature.OfReceiver(of) => of.lift(receiver)
    case OperationSignature.Fixed(Seq(function)) if function.inputs.headOption.exists(_.variableType == receiver) => Some(function.copy(inputs = function.inputs.tail))
    case _ => None
  }

  /** How many operands the operation takes, where every call takes as many. */
  def arity: Option[Int] = signature match {
    case OperationSignature.Fixed(signatures) => Some(signatures.map(_.inputs.size).distinct).collect { case Seq(single) => single }
    case _ => None
  }
}

/** What a call of an operation is typed by. */
private[vm] enum OperationSignature {
  /** The same for every call; an operator has one for each types of its operands. */
  case Fixed(signatures: Seq[BeFunctionSignature])

  /** A method of a collection, by the type of the value it is called on. */
  case OfReceiver(of: PartialFunction[BeDataType, BeFunctionSignature])

  /** The construction of a collection, made for each call from its items. */
  case OfItems

  /** A function of any number of values (console output); `one` is its signature for one. */
  case Variadic(one: BeFunctionSignature)
}

private[vm] object SharedOperation {
  private def builtIn(signature: BeFunctionSignature): SharedFunction =
    SharedFunction.of(signature).getOrElse(throw IllegalArgumentException(s"${signature.universalName} is no shared function."))

  /** The operation a call of `signature` is, the same for every call. */
  def fixed(signature: BeFunctionSignature)(notations: (ProgrammingLanguage, Notation)*)(behaviour: Behaviour): SharedOperation =
    SharedOperation(builtIn(signature), OperationSignature.Fixed(Seq(signature)), notations.toMap, behaviour)

  /** The operator `symbol` on operands of the types of `signatures`. */
  def operator(symbol: String, signatures: BeFunctionSignature*)(notations: (ProgrammingLanguage, Notation)*)(behaviour: Behaviour): SharedOperation =
    SharedOperation(SharedFunction.Operator(symbol), OperationSignature.Fixed(signatures), notations.toMap, behaviour)

  /** The operation `intrinsic` on a collection, typed by what it is called on. */
  def onCollection(intrinsic: BeIntrinsic)(signature: PartialFunction[BeDataType, BeFunctionSignature])(
      notations: (ProgrammingLanguage, Notation)*)(behaviour: Behaviour): SharedOperation =
    SharedOperation(SharedFunction.BuiltIn(intrinsic), OperationSignature.OfReceiver(signature), notations.toMap, behaviour)

  /** The construction `intrinsic` of a collection. */
  def construction(intrinsic: BeIntrinsic)(notations: (ProgrammingLanguage, Notation)*)(behaviour: Behaviour): SharedOperation =
    SharedOperation(SharedFunction.BuiltIn(intrinsic), OperationSignature.OfItems, notations.toMap, behaviour)
}
