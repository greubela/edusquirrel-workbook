package it.evadid.vm.conversion.snapexpression

import it.evadid.workbook.interactions.programming.state.snap.{SnapNodes, SnapScalaModel}

import it.evadid.core.datastructures.color.{RGBColor, WebColor}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.usage.{BeFunctionCall, BeUseValue}
import it.evadid.vm.types.{BeDataValueLiteral, BeUseValueReference}
import it.evadid.workbook.interactions.programming.state.snap.SnapTurtleCatalog.SnapInputKind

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
    else parseSnapRgba(value).orElse(parseWebColor(value))
  }

  def parseSnapRgba(value: String): Option[RGBColor] = {
    val parts = value.split(",").map(_.trim).filter(_.nonEmpty)
    if parts.length < 3 then None
    else
      val nums = parts.take(4).flatMap(part => scala.util.Try(part.toDouble).toOption)
      if nums.length < 3 then None
      else
        val red = nums(0).round.toInt
        val green = nums(1).round.toInt
        val blue = nums(2).round.toInt
        val alpha =
          if nums.length > 3 then
            val rawAlpha = nums(3)
            if rawAlpha <= 1.0 then math.round(rawAlpha * 255.0).toInt else rawAlpha.round.toInt
          else 255
        if inByte(red) && inByte(green) && inByte(blue) && inByte(alpha) then Some(RGBColor(red, green, blue, alpha))
        else None
  }

  def parseWebColor(value: String): Option[RGBColor] =
    scala.util.Try(WebColor(value).toRGB).toOption

  def pythonQuotedColor(color: RGBColor): String = {
    val hex = color.toHex("#").toLowerCase
    val named = WebColor.reverseNameMap.get(hex)
    it.evadid.vm.types.StringLiteral.quote(named.getOrElse(s"rgb(${color.red}, ${color.green}, ${color.blue})"))
  }

  def pythonQuotedColorFromRaw(raw: String): Option[String] =
    parseColor(raw).map(pythonQuotedColor)

  def snapRgbaString(color: RGBColor): String = {
    val alpha =
      if color.alpha >= 255 then "1"
      else if color.alpha <= 0 then "0"
      else BigDecimal(color.alpha / 255.0).bigDecimal.stripTrailingZeros.toPlainString
    s"${color.red},${color.green},${color.blue},$alpha"
  }

  /** A color slot's value: `<color>r,g,b,a</color>`. */
  def colorNode(color: RGBColor): SnapScalaModel.SnapElement = SnapNodes.element("color")(SnapNodes.text(snapRgbaString(color))*)

  /** A literal in a slot of `kind`: a color in color slots, Snap's `true`/`false` in truth value slots, else text. */
  def literal(kind: SnapInputKind, value: String): SnapScalaModel.SnapElement = {
    def plain(text: String) = SnapNodes.element("l")(SnapNodes.text(text)*)
    kind match
      case SnapInputKind.Color => parseColor(value).map(colorNode).getOrElse(plain(stripQuotes(value)))
      case SnapInputKind.Bool =>
        plain(if value.equalsIgnoreCase("true") then "true" else if value.equalsIgnoreCase("false") then "false" else value)
      case _ => plain(it.evadid.vm.types.StringLiteral.content(value))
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
