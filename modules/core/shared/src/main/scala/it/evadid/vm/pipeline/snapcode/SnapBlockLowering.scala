package it.evadid.vm.pipeline.snapcode

import it.evadid.vm.code.errors.ProgrammingConversionException
import it.evadid.vm.conversion.snapexpression.{SnapControlFlow, SnapInputCodec}
import it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchProgramModel.*
import it.evadid.vm.pipeline.neutral.NeutralCollectionOperation
import it.evadid.vm.pipeline.neutral.{NeutralCountDirection, NeutralExpression, NeutralListOperation, NeutralOperator, NeutralStatement}
import it.evadid.vm.pipeline.neutral.NeutralExpression as E
import it.evadid.vm.pipeline.neutral.NeutralStatement as S
import it.evadid.vm.types.{BeDataType, StringLiteral}
import it.evadid.workbook.interactions.programming.state.snap.SnapTurtleCatalog

/** A custom block as its calls need it: its function's name (or a module function's path) and which slots take
  * numbers, so an empty number slot is 0 as in Snap.
  */
final case class SnapBlockSignature(path: Seq[String], numericSlots: Seq[Boolean])

/** Snap's blocks as neutral statements and values. Variables are names; Snap's operators, lists and library blocks
  * become their shared meaning: `+` of numbers, `join` of texts, `item (i) of` with its position counted from 0, and
  * Snap's spellings of `int(x)` and `math.fmod`. `signatures` knows the custom blocks by name and slot count; `types`
  * gives `join` the texts it need not convert.
  */
final class SnapBlockLowering(signatures: Map[(String, Int), SnapBlockSignature], types: SnapValueTypes) {
  import SnapBlockLowering.*

  def withTypes(updated: SnapValueTypes): SnapBlockLowering = SnapBlockLowering(signatures, updated)

  /** A script's commands; values standing alone (a variable or a literal) are no commands, and hats only start scripts. */
  def statements(blocks: Seq[BlockLike]): Seq[NeutralStatement] = blocks.filterNot(selector(_).contains("receiveGo")).flatMap(block =>
    lowered(block) match {
      case Left(statement) => Seq(statement)
      case Right(_: E.Name | _: E.Literal) => Nil
      case Right(value) => Seq(S.Evaluate(value))
    })

  private def body(script: Option[Script]): Seq[NeutralStatement] = script.fold(Nil)(value => statements(value.blocks))

  private def firstBody(inputs: List[InputValue]): Seq[NeutralStatement] = body(inputs.collectFirst { case NestedScript(script) => script })

  private def value(block: BlockLike): NeutralExpression = lowered(block) match {
    case Right(expression) => expression
    case Left(_) => E.Unsupported(selector(block).getOrElse("block"), reason = "A command has no value.")
  }

  private def lowered(block: BlockLike): Either[NeutralStatement, NeutralExpression] = block match {
    case Truncation(operand) =>
      val number = input(operand, numeric = false)
      if !passive(number) then throw ProgrammingConversionException.unsupported("A truncation needs a repeatable number.")
      Right(E.Call(Seq("int"), Seq(number)))
    case SignedRemainder(left, right) =>
      val dividend = input(left, numeric = false)
      if !passive(dividend) then throw ProgrammingConversionException.unsupported("A signed remainder needs a repeatable dividend.")
      Right(E.Binary(NeutralOperator.Fmod, dividend, input(right, numeric = false)))
    case PrimitiveBlock(None, Some(name), _, _) => Right(E.Name(variableName(name)))
    case PrimitiveBlock(Some("reportGetVar"), variable, inputs, _) => Right(E.Name(reportedVariable(variable, inputs)))
    case _ => selector(block).fold[Either[NeutralStatement, NeutralExpression]](Right(E.Unsupported("block", reason = "A block needs a selector."))) {
      case "doRepeat" =>
        val inputs = block.inputs.toList
        // An empty count repeats zero times, as in Snap.
        Left(S.Repeat(firstValue(inputs.take(1)).getOrElse(E.Literal("0")), firstBody(inputs)))
      case "doFor" =>
        val inputs = block.inputs.toList
        val rest = withoutName(inputs)
        Left(S.For(literalName(inputs).getOrElse("i"), firstValue(rest).getOrElse(E.Literal("1")),
          firstValue(rest.drop(1)).getOrElse(E.Literal("1")), firstBody(inputs), NeutralCountDirection.Either))
      // `for each item in list`: its variable, then the list.
      case "doForEach" =>
        val inputs = block.inputs.toList
        Left(S.ForEach(literalName(inputs).getOrElse("item"), firstValue(withoutName(inputs)).getOrElse(E.ListOf(Nil)), firstBody(inputs)))
      case "doIfElse" =>
        val inputs = block.inputs.toList
        val scripts = inputs.collect { case NestedScript(script) => script }
        Left(S.If(condition(inputs), body(scripts.headOption), body(scripts.drop(1).headOption)))
      case "doIf" =>
        val inputs = block.inputs.toList
        Left(guardedLoop(condition(inputs), firstBody(inputs)))
      case "doUntil" =>
        val inputs = block.inputs.toList
        Left(S.While(inverted(condition(inputs)), firstBody(inputs)))
      case "doSetVar" =>
        val (name, rest) = assignment(block.inputs.toList)
        Left(S.Assign(name, None, firstValue(rest).getOrElse(E.Literal("0"))))
      case "doChangeVar" =>
        val (name, rest) = assignment(block.inputs.toList)
        Left(S.Assign(name, None, E.Binary(NeutralOperator.Plus, E.Name(name), firstValue(rest).getOrElse(E.Literal("1")))))
      case "doDeclareVariables" => throw ProgrammingConversionException.unsupported("Script variables can be converted at the start of a custom block.")
      case "doStopThis" => block.inputs.toList match {
        case List(Literal("this block")) => Left(S.Return(None))
        case _ => throw ProgrammingConversionException.unsupported("Only stop this block can be converted to a function return.")
      }
      case "doReport" => Left(S.Return(block.inputs.headOption.map(input(_, numeric = false))))
      // `say/think … for … secs` print like `say/think`; the bubble's duration has no counterpart in text output.
      case "doSayFor" => call(block, "bubble", block.inputs.take(1))
      case "doThinkFor" => call(block, "doThink", block.inputs.take(1))
      case "reportMonadic" => block.inputs.toList match {
        case Literal(function) :: operand if function.trim == "sqrt" => Right(E.Call(Seq("sqrt"), expanded(operand)))
        case Literal(function) :: _ => throw ProgrammingConversionException.unsupported(
          s"Snap's '${function.trim} of' has no translation; only 'sqrt of' has.")
        case _ => throw ProgrammingConversionException.unsupported("Snap's function reporter needs a chosen function.")
      }
      case "reportRandom" => block.inputs.toList match {
        case List(Literal(low), Literal(high)) if low.trim.toDoubleOption.contains(0.0) && high.trim == SnapControlFlow.RandomUpperBound =>
          Right(E.Call(Seq("random"), Nil))
        case List(start, end) => Right(E.Call(Seq("randint"), Seq(input(start, numeric = true), input(end, numeric = true))))
        case _ => throw ProgrammingConversionException.unsupported("Snap random needs two bounds.")
      }
      case "reportRound" => Right(E.Call(Seq("round_half_up"), expanded(block.inputs.toList)))
      case "reportTextAttribute" => block.inputs.toList match {
        case Literal(attribute) :: receiver :: Nil =>
          val name = attribute.trim match {
            case "length" => "text_length"
            case "upper case" => "text_upper"
            case "lower case" => "text_lower"
            case other => throw ProgrammingConversionException.unsupported(s"Text attribute $other has no shared form.")
          }
          Right(E.Call(Seq(name), Seq(input(receiver, numeric = false))))
        case _ => throw ProgrammingConversionException.unsupported("A text attribute needs a name and a text.")
      }
      case "reportLetter" =>
        val arguments = expanded(block.inputs.toList)
        Right(E.Call(Seq("text_letter"), Seq(arguments(1), E.Binary(NeutralOperator.Minus, arguments.head, E.Literal("1")))))
      case "reportTextSplit" => Right(E.Call(Seq("text_split"), expanded(block.inputs.toList)))
      case "reportListContainsItem" =>
        val arguments = expanded(block.inputs.toList)
        Right(E.CollectionOperation(NeutralCollectionOperation.Contains, arguments.head, arguments.tail))
      case "reportListIndex" =>
        val arguments = expanded(block.inputs.toList)
        Right(E.Binary(NeutralOperator.Plus, E.ListOperation(NeutralListOperation.IndexOf, arguments(1), Seq(arguments.head)), E.Literal("1")))
      case "doDeleteFromList" =>
        val arguments = expanded(block.inputs.toList)
        Left(S.Evaluate(E.ListOperation(NeutralListOperation.RemoveAt, arguments(1), Seq(E.Binary(NeutralOperator.Minus, arguments.head, E.Literal("1"))))))
      case "doInsertInList" =>
        val arguments = expanded(block.inputs.toList)
        Left(S.Evaluate(E.ListOperation(NeutralListOperation.Insert, arguments(2), Seq(E.Binary(NeutralOperator.Minus, arguments(1), E.Literal("1")), arguments.head))))
      case "reportJoinWords" => Right(joined(expanded(block.inputs.toList)))
      case selector if ListBlocks(selector) => listBlock(selector, expanded(block.inputs.toList))
      case selector if ValueReporters(selector) => Right(reporter(selector, expanded(block.inputs.toList)))
      case selector => block match {
        case custom: CustomBlockCall => customCall(custom)
        case _ => call(block, selector, block.inputs)
      }
    }
  }

  /** A primitive library block: a turtle command, printing or a library reporter, by its shared name. */
  private def call(block: BlockLike, selector: String, inputs: Vector[InputValue]): Either[NeutralStatement, NeutralExpression] = {
    val kinds = SnapTurtleCatalog.inputKindsForSelector(selector)
    val arguments = inputs.zipWithIndex.map { (value, index) =>
      input(value, numeric = kinds.lift(index).contains(SnapTurtleCatalog.SnapInputKind.Numeric))
    }
    Right(E.Call(Seq(SnapTurtleCatalog.canonicalPythonName(selector)), arguments))
  }

  /** A custom block's call: the program's own block of that spec. */
  private def customCall(block: CustomBlockCall): Either[NeutralStatement, NeutralExpression] = {
    val name = SnapTurtleCatalog.pythonNameFromCustomSpec(block.semanticSpec)
    val signature = signatures.getOrElse((name, block.inputs.size), SnapBlockSignature(Seq(name), block.inputs.map(_ => false)))
    // A missing input is an empty slot; extra inputs have no parameter.
    val arguments = signature.numericSlots.zipWithIndex.map { (numeric, index) => input(block.inputs.lift(index).getOrElse(Literal("")), numeric) }
    if name == "list_remove_at" && arguments.size == 2 then Right(E.ListOperation(NeutralListOperation.RemoveAt, arguments.head, arguments.tail))
    else Right(E.Call(signature.path, arguments))
  }

  /** A block's input as a value: slot text is text, unless it is a number or an empty number slot (0). */
  private def input(value: InputValue, numeric: Boolean): NeutralExpression = value match {
    case Literal(text) => slotLiteral(text, numeric)
    case BoolLiteral(truth) => E.Literal(boolean(truth))
    case ColorLiteral(color) => E.Literal(colorLiteral(color))
    case ListLiteral(items) => E.Literal(items.map {
      case Literal(text) => text
      case BoolLiteral(truth) => boolean(truth)
      case _ => "item"
    }.mkString("[", ",", "]"))
    case NestedScript(_) => E.Unsupported("script", reason = "A script is no value.")
    case NestedBlock(nested) => this.value(nested)
  }

  /** The inputs of an operator or a reporter, variadic ones' lists expanded. */
  private def expanded(inputs: List[InputValue]): List[NeutralExpression] = inputs.flatMap {
    case Literal(text) => List(slotLiteral(text, numeric = true))
    case ListLiteral(items) => expanded(items.toList)
    case other => List(input(other, numeric = false))
  }

  /** The value of the first input of a command such as `set` or `repeat`. */
  private def firstValue(inputs: List[InputValue]): Option[NeutralExpression] = inputs.headOption.map {
    case ListLiteral(items) => firstValue(items.toList).getOrElse(E.Literal("0"))
    case other => input(other, numeric = false)
  }

  /** A condition slot: a predicate, a truth value, or empty, which Snap treats as false. */
  private def condition(inputs: List[InputValue]): NeutralExpression = inputs.headOption match {
    case Some(NestedBlock(nested)) => value(nested)
    case Some(BoolLiteral(truth)) => E.Literal(boolean(truth))
    case _ => E.Literal("False")
  }

  private def inverted(condition: NeutralExpression): NeutralExpression = condition match {
    case E.Literal("True") => E.Literal("False")
    case E.Literal("False") => E.Literal("True")
    case E.Unary(NeutralOperator.Not, operand) => operand
    case other => E.Unary(NeutralOperator.Not, other)
  }

  /** The one-way loop that Snap's writer guards (`if start <= end` around `for` over the same bounds, as Snap's `for`
    * also counts down), read back as that loop rather than as a branch; otherwise every pass would add a guard.
    */
  private def guardedLoop(condition: NeutralExpression, body: Seq[NeutralStatement]): NeutralStatement = (condition, body) match {
    case (E.Binary(comparison, start, end), Seq(loop: S.For))
        if loop.direction == NeutralCountDirection.Either && loop.start == start && loop.endInclusive == end &&
          (comparison == NeutralOperator.LessEqual || comparison == NeutralOperator.GreaterEqual) =>
      loop.copy(direction = if comparison == NeutralOperator.LessEqual then NeutralCountDirection.Up else NeutralCountDirection.Down)
    case _ => S.If(condition, body, Nil)
  }

  /** Snap's operators; variadic ones apply from left to right. */
  private def reporter(selector: String, arguments: List[NeutralExpression]): NeutralExpression = selector match {
    case "reportTrue" => E.Literal("True")
    case "reportFalse" => E.Literal("False")
    case "reportBoolean" => arguments.headOption match {
      case Some(E.Literal(raw)) if raw.equalsIgnoreCase("false") => E.Literal("False")
      case _ => E.Literal("True")
    }
    case "reportNot" => E.Unary(NeutralOperator.Not, arguments.headOption.getOrElse(E.Literal("False")))
    case other => arguments match {
      case first :: rest => rest.foldLeft(first)(E.Binary(Reporters(other), _, _))
      case Nil => E.Unsupported(other, reason = s"Snap's $other block needs its inputs.")
    }
  }

  /** Snap's `join` as text concatenation: `+` of its items, values that are not text converted with `str`. */
  private def joined(items: List[NeutralExpression]): NeutralExpression =
    items.map(item => if types.static(item) == BeDataType.String then item else E.Call(Seq("str"), Seq(item))) match {
      case Nil => E.Literal("\"\"")
      case first :: rest => rest.foldLeft(first)(E.Binary(NeutralOperator.Plus, _, _))
    }

  /** Snap's list blocks, read as the shared list operations; Snap's positions count from 1. */
  private def listBlock(selector: String, inputs: List[NeutralExpression]): Either[NeutralStatement, NeutralExpression] = {
    def index(position: NeutralExpression) = position match {
      case E.Literal(raw) if raw.trim.toIntOption.nonEmpty => E.Literal((raw.trim.toInt - 1).toString)
      case E.Literal(raw) => throw ProgrammingConversionException.unsupported(s"Snap's list position '${raw.trim}' has no translation; only numbers have.")
      case E.Binary(NeutralOperator.Plus, base, E.Literal(raw)) if raw.trim == "1" => base
      case other => E.Binary(NeutralOperator.Minus, other, E.Literal("1"))
    }
    (selector, inputs) match {
      case ("reportNewList", items) => Right(E.ListOf(items))
      case ("reportReshape", List(item, length)) => Right(E.ListFilled(length, item))
      case ("reportListItem", List(position, list)) => Right(E.ListOperation(NeutralListOperation.Get, list, Seq(index(position))))
      case ("doReplaceInList", List(position, list, item)) =>
        Left(S.Evaluate(E.ListOperation(NeutralListOperation.Set, list, Seq(index(position), item))))
      case ("doAddToList", List(item, list)) => Left(S.Evaluate(E.ListOperation(NeutralListOperation.Append, list, Seq(item))))
      case ("reportListAttribute", List(E.Literal(attribute), list)) if StringLiteral.content(attribute).trim == "length" =>
        Right(E.ListOperation(NeutralListOperation.Length, list, Nil))
      case ("reportListAttribute", _) => throw ProgrammingConversionException.unsupported("Of Snap's list attributes only 'length' has a translation.")
      case ("reportReshape", _) => throw ProgrammingConversionException.unsupported("Snap's reshape translates only to one dimension.")
      case _ => throw ProgrammingConversionException.unsupported(s"Snap's $selector block needs all its inputs.")
    }
  }

  /** The variable of `set` and `change`: its first slot, either `<l>name</l>` or `<block var="name"/>`. */
  private def assignment(inputs: List[InputValue]): (String, List[InputValue]) = inputs match {
    case Literal(text) :: rest if text.trim.nonEmpty => (text.trim, rest)
    case NestedBlock(PrimitiveBlock(None, Some(name), _, _)) :: rest if name.nonEmpty => (variableName(name), rest)
    case NestedBlock(PrimitiveBlock(Some("reportGetVar"), variable, values, _)) :: rest => (reportedVariable(variable, values), rest)
    case other => (literalName(other).getOrElse("x"), withoutName(other))
  }

  private def literalName(inputs: List[InputValue]): Option[String] = inputs.collectFirst { case Literal(text) if text.trim.nonEmpty => text.trim }

  private def withoutName(inputs: List[InputValue]): List[InputValue] = inputs match {
    case Literal(_) :: rest => rest
    case other => other
  }
}

object SnapBlockLowering {
  /** Snap's list blocks: new list, reshape (a list of n copies), item of, replace item, add and length of. */
  private val ListBlocks: Set[String] = Set("reportNewList", "reportReshape", "reportListItem", "doReplaceInList", "doAddToList", "reportListAttribute")

  /** Snap's operator blocks and the shared operators they report. */
  private val Reporters: Map[String, NeutralOperator] = Map(
    "reportVariadicLessThan" -> NeutralOperator.Less, "reportVariadicGreaterThan" -> NeutralOperator.Greater,
    "reportIsIdentical" -> NeutralOperator.Is, "reportVariadicEquals" -> NeutralOperator.Equal, "reportVariadicLessThanOrEquals" -> NeutralOperator.LessEqual,
    "reportVariadicGreaterThanOrEquals" -> NeutralOperator.GreaterEqual, "reportVariadicNotEquals" -> NeutralOperator.NotEqual,
    "reportVariadicAnd" -> NeutralOperator.And, "reportVariadicOr" -> NeutralOperator.Or, "reportNot" -> NeutralOperator.Not,
    "reportVariadicSum" -> NeutralOperator.Plus, "reportDifference" -> NeutralOperator.Minus,
    "reportVariadicProduct" -> NeutralOperator.Times, "reportQuotient" -> NeutralOperator.Divide,
    "reportModulus" -> NeutralOperator.Remainder, "reportPower" -> NeutralOperator.Power)

  /** The blocks reporting an operator's value or a truth value. */
  private val ValueReporters: Set[String] = Reporters.keySet ++ Set("reportTrue", "reportFalse", "reportBoolean")

  /** Operators Snap writes as one block each, whose operands can be repeated without changing the program. */
  private val Repeatable: Set[NeutralOperator] = Set(NeutralOperator.Less, NeutralOperator.Greater, NeutralOperator.Equal,
    NeutralOperator.LessEqual, NeutralOperator.GreaterEqual, NeutralOperator.NotEqual, NeutralOperator.And, NeutralOperator.Or,
    NeutralOperator.Plus, NeutralOperator.Minus, NeutralOperator.Times, NeutralOperator.Divide, NeutralOperator.Remainder,
    NeutralOperator.Power)

  /** A value Snap may compute twice: literals, variables and operators of such values. */
  private def passive(value: NeutralExpression): Boolean = value match {
    case _: E.Literal | _: E.Name => true
    case E.Binary(operator, left, right) => Repeatable(operator) && passive(left) && passive(right)
    case E.Unary(NeutralOperator.Not, operand) => passive(operand)
    case _ => false
  }

  private def selector(block: BlockLike): Option[String] = block match {
    case PrimitiveBlock(selector, _, _, _) => selector
    case CustomBlockCall(spec, _, _, _, _) => Some(spec)
  }

  /** Snap names may contain spaces (`my size`); an empty one is `x`. */
  private def variableName(name: String): String = if name.trim.isEmpty then "x" else name.trim

  private def reportedVariable(variable: Option[String], inputs: Vector[InputValue]): String =
    variable.filter(_.trim.nonEmpty).orElse(inputs.collectFirst { case Literal(text) if text.trim.nonEmpty => text.trim }).getOrElse("x")

  /** Slot text is text: numbers stay numbers, other text is a text literal, and an empty number slot is 0, as in Snap. */
  private def slotLiteral(text: String, numeric: Boolean): NeutralExpression =
    if text.trim.toDoubleOption.nonEmpty then E.Literal(text.trim)
    else if text.isEmpty && numeric then E.Literal("0")
    else E.Literal(StringLiteral.quote(text))

  private def boolean(truth: Boolean): String = if truth then "True" else "False"

  private def colorLiteral(color: Rgba): String = {
    val raw = s"${color.r},${color.g},${color.b},${color.a}"
    SnapInputCodec.pythonQuotedColorFromRaw(raw).getOrElse(StringLiteral.quote(raw))
  }

  private def monadic(input: InputValue, name: String): Option[InputValue] = input match {
    case NestedBlock(PrimitiveBlock(Some("reportMonadic"), _, Vector(Literal(`name`), operand), _)) => Some(operand)
    case _ => None
  }

  /** `sign of x × (abs of x mod abs of y)`: the remainder `math.fmod(x, y)` as Snap shows it. */
  private object SignedRemainder {
    def unapply(block: BlockLike): Option[(InputValue, InputValue)] = block match {
      case PrimitiveBlock(Some("reportVariadicProduct"), _, Vector(ListLiteral(Vector(sign,
            NestedBlock(PrimitiveBlock(Some("reportModulus"), _, Vector(left, right), _))))), _) =>
        for {
          dividend <- monadic(sign, "sign")
          same <- monadic(left, "abs") if same == dividend
          divisor <- monadic(right, "abs")
        } yield dividend -> divisor
      case _ => None
    }
  }

  /** `sign of x × floor of (abs of x)`: the truncation `int(x)` as Snap shows it. */
  private object Truncation {
    def unapply(block: BlockLike): Option[InputValue] = block match {
      case PrimitiveBlock(Some("reportVariadicProduct"), _, Vector(ListLiteral(Vector(sign, floor))), _) =>
        for {
          value <- monadic(sign, "sign")
          magnitude <- monadic(floor, "floor")
          same <- monadic(magnitude, "abs") if same == value
        } yield value
      case _ => None
    }
  }
}
