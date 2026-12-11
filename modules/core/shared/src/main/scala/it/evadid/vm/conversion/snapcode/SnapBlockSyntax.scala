package it.evadid.vm.conversion.snapcode

import it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchProgramModel.*

/** Recognized native spellings shared by support checking and translation. */
private[conversion] object SnapBlockSyntax {
  private def monadic(input: InputValue, name: String): Option[InputValue] = input match {
    case NestedBlock(PrimitiveBlock(Some("reportMonadic"), _, Vector(Literal(`name`), operand), _)) => Some(operand)
    case _ => None
  }

  /** `sign of x × (abs of x mod abs of y)`: the remainder `math.fmod(x, y)` as Snap shows it. */
  object SignedRemainder {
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

  /** `floor of (x / y)`: the floor division `x // y` as Snap shows it. */
  object FloorDivision {
    def unapply(block: BlockLike): Option[(InputValue, InputValue)] = block match {
      case PrimitiveBlock(Some("reportMonadic"), _, Vector(Literal(function),
            NestedBlock(PrimitiveBlock(Some("reportQuotient"), _, Vector(left, right), _))), _) if function.trim == "floor" =>
        Some(left -> right)
      case _ => None
    }
  }

  /** `script variables a b …`: the names it declares, as written. */
  object ScriptVariables {
    def unapply(block: BlockLike): Option[Vector[String]] = block match {
      case PrimitiveBlock(Some("doDeclareVariables"), _, inputs, _) =>
        Some(inputs.collect { case ListLiteral(items) => items.collect { case Literal(name) => name } }.flatten)
      case _ => None
    }

    /** The names the script variables blocks among `blocks` declare, nested blocks included, in order. */
    def in(blocks: Seq[BlockLike]): Vector[String] = blocks.toVector.flatMap(_.withNested).flatMap(unapply(_).getOrElse(Vector.empty))
  }

  /** The functions of Snap's `… of` reporter with a shared form; `floor` has one only as a [[FloorDivision]]. */
  val MonadicFunctions: Set[String] = Set("sqrt", "abs", "neg", "id")

  /** `sign of x × floor of (abs of x)`: the truncation `int(x)` as Snap shows it. */
  object Truncation {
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
