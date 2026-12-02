package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.conversion.neutral.NeutralType
import it.evadid.vm.conversion.pythoncode.PythonTypeHint.*

/** Python type hints as neutral types; common spellings of other languages (`double`, `string`, …) are read too. */
private[pythoncode] object PythonTypeLowering {
  def lowered(hint: PythonTypeHint): NeutralType = hint match {
    case Builtin.Integer => NeutralType.Integer
    case Builtin.Float => NeutralType.Numeric
    case Builtin.Boolean => NeutralType.Boolean
    case Builtin.Text => NeutralType.Text
    case Builtin.NoneType => NeutralType.Unit
    case Builtin.AnyValue => NeutralType.AnyValue
    case Union(left, right) => NeutralType.Union(Seq(lowered(left), lowered(right)))
    case ListOf(element) => NeutralType.ListOf(lowered(element))
    case ClassVar(element) => lowered(element)
    case Named(name) => name.toLowerCase match {
      case "number" | "double" => NeutralType.Numeric
      case "boolean" => NeutralType.Boolean
      case "string" => NeutralType.Text
      case "date" | "datetime" => NeutralType.Date
      case "void" | "unit" => NeutralType.Unit
      case "any" => NeutralType.AnyValue
      case _ => NeutralType.Named(name)
    }
    case SetOf(element) => NeutralType.SetOf(lowered(element))
    case DictOf(key, value) => NeutralType.DictOf(lowered(key), lowered(value))
    case _: ArrayOf => NeutralType.AnyValue
    // Hints the typed grammar does not read are unsupported before the lowering.
    case _: Other => NeutralType.AnyValue
  }
}
