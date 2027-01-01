package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{ProgrammingLanguage, Python}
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

  /** The name the neutral layer calls the operation by, none for an operator and where a type decides which operation a
    * call is ([[TypedResolution]]): `abs`, and for a library's function its class or Python module, too (`turtle.pen_up`,
    * `math.sqrt`), so that no name of a program's own (`sqrt`) is taken for it.
    */
  def path: Option[Seq[String]] = (function, signature) match {
    case (SharedFunction.Operator(_), _) => None
    case (_, OperationSignature.Fixed(_) | OperationSignature.Variadic(_)) => definitions.headOption.map(definition =>
      definition.owner.map(_.name.universalInterpretation()).orElse(module).toSeq :+ definition.universalName)
    case _ => None
  }

  /** The library module Python has the operation in, if it writes it as one of its functions or values. */
  private def module: Option[String] = written(Python).flatMap(_.path).collect { case Seq(module, _) => module }

  /** The neutral layer's call of the operation with `operands`, by its [[path]]. */
  def called(operands: Seq[NeutralExpression]): Option[NeutralExpression] = function match {
    case SharedFunction.Operator(symbol) => NeutralOperator.bySymbol(symbol).zip(Option.when(operands.size == 2)(operands)).map {
      case (operator, both) => E.Binary(operator, both.head, both(1))
    }
    case _ => path.map(E.Call(_, operands))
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

  /** Whether a call can give the operation `count` operands. */
  def takes(count: Int): Boolean = signature match {
    case OperationSignature.Fixed(signatures) => signatures.exists(_.inputs.size == count)
    case _ => true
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

  /** The operation a call of any of `signatures`, of several numbers of arguments, is. */
  def overloaded(signatures: Seq[BeFunctionSignature])(notations: (ProgrammingLanguage, Notation)*)(behaviour: Behaviour): SharedOperation =
    SharedOperation(builtIn(signatures.head), OperationSignature.Fixed(signatures), notations.toMap, behaviour)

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
