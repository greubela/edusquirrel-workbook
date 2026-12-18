package it.evadid.vm.conversion.snapexpression

import it.evadid.vm.state.snap.{SnapColor, SnapNodes, SnapScalaModel}

import it.evadid.core.datastructures.color.{RGBColor, WebColor}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.usage.{BeFunctionCall, BeUseValue}
import it.evadid.vm.types.{BeDataValueLiteral, BeUseValueReference, StringLiteral}
import it.evadid.vm.state.snap.SnapTurtleCatalog.SnapInputKind
import scala.util.Try

/**
  * Snap-specific literal codec. Color slots stay here rather than becoming a VM value type:
  * Python stores quoted web-color strings, and Snap XML renders `<color>` only in color slots.
  */
object SnapInputCodec {

  def stripQuotes(value: String): String = {
    val trimmed = value.trim
    if trimmed.length >= 2 && (
      (trimmed.startsWith("\"") && trimmed.endsWith("\"")) ||
        (trimmed.startsWith("'") && trimmed.endsWith("'"))
      ) then trimmed.substring(1, trimmed.length - 1)
    else trimmed
  }

  def parseColor(raw: String): Option[RGBColor] = {
    val value = stripQuotes(raw).trim
    if value.isEmpty then None
    else SnapColor.parse(value).orElse(parseWebColor(value))
  }

  def parseWebColor(value: String): Option[RGBColor] =
    Try(WebColor(value).toRGB).toOption

  def pythonQuotedColor(color: RGBColor): String = {
    val hex = color.toHex("#").toLowerCase
    val named = WebColor.reverseNameMap.get(hex)
    StringLiteral.quote(named.getOrElse(s"rgb(${color.red}, ${color.green}, ${color.blue})"))
  }

  def pythonQuotedColorFromRaw(raw: String): Option[String] =
    parseColor(raw).map(pythonQuotedColor)

  /** A color slot's value: `<color>r,g,b,a</color>`. */
  def colorNode(color: RGBColor): SnapScalaModel.SnapElement = SnapNodes.element("color")(SnapNodes.text(SnapColor.format(color)) *)

  /** A literal in a slot of `kind`: a color in color slots, Snap's `true`/`false` in truth value slots, else text. */
  def literal(kind: SnapInputKind, value: String): SnapScalaModel.SnapElement = {
    def plain(text: String) = SnapNodes.element("l")(SnapNodes.text(text) *)

    kind match
      case SnapInputKind.Color => parseColor(value).map(colorNode).getOrElse(plain(stripQuotes(value)))
      case SnapInputKind.Bool =>
        plain(if value.equalsIgnoreCase("true") then "true" else if value.equalsIgnoreCase("false") then "false" else value)
      case _ => plain(StringLiteral.content(value))
  }

  def isValidForKind(kind: SnapInputKind, expression: BeExpression, userFunctions: Map[String, Int] = Map.empty): Boolean =
    kind match
      case SnapInputKind.Color =>
        expression match
          case BeUseValue(BeDataValueLiteral(value), _) => parseColor(value).isDefined
          case BeUseValue(BeUseValueReference(_), _) => true
          case _: BeFunctionCall => false
          case _ => false
      case SnapInputKind.Bool =>
        SnapControlFlow.isSupportedCondition(expression, userFunctions) || SnapControlFlow.isSupportedValue(expression, userFunctions)
      case SnapInputKind.Numeric | SnapInputKind.String =>
        SnapControlFlow.isSupportedValue(expression, userFunctions)

  private def inByte(value: Int): Boolean =
    value >= 0 && value <= 255
}
