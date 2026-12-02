package it.evadid.vm.conversion.snapcode

import it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchProgramModel.*

/** Recognized native spellings shared by support checking and translation. */
private[snapcode] object SnapBlockSyntax {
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
