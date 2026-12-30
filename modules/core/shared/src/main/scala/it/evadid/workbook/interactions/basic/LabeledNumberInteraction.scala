package it.evadid.workbook.interactions.basic

import it.evadid.core.util.error.SerializedException

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.{ElementId, InteractionFormat, WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.interactions.basic.LabeledNumberInteraction.NumberType
import it.evadid.workbook.serialization.WorkbookElementFactory.SimpleWorkbookElementFactory
import it.evadid.workbook.serialization.WorkbookElementSerializable
import it.evadid.workbook.abstractions.InteractionFormat.TextInteractionFormat
import upickle.default.ReadWriter
import upickle.default.*
import upickle.implicits.key

object LabeledNumberInteraction {

  /**
    * Describes the kind of numeric value a [[LabeledNumberInteraction]] edits.
    *
    * The value is stored as text so renderers can preserve exact algebraic input
    * such as "sin(3) + 4" while still offering numeric spinner controls.
    */
  enum NumberType derives ReadWriter {
    @key("IntegerLike")
    case IntegerLike
    @key("FractionLike")
    case FractionLike
    @key("AlgebraicLike")
    case AlgebraicLike
  }

  case class NumberInteractionConfig(numberType: NumberType) derives ReadWriter

  private val TrailingNumberPattern = """^(.*?)([+-]?\s*)((?:\d+(?:\.\d*)?|\.\d+)(?:[eE][+-]?\d+)?)\s*$""".r

  /** `currentValue` changed by `rawDelta`: a trailing number is changed in place (keeping the text before it, such as
    * `sin(3) + 4`); other algebraic text gets `± delta` appended; anything else becomes the delta itself. Integer-like
    * values and deltas are rounded half up.
    */
  def step(currentValue: String, rawDelta: BigDecimal, numberType: NumberType): String = {
    val delta = normalizeDelta(rawDelta, numberType)
    currentValue match {
      case TrailingNumberPattern(prefix, operator, numericSuffix) =>
        incrementTrailingNumber(prefix, operator, numericSuffix, delta, numberType)
      case value if numberType == NumberType.AlgebraicLike && value.trim.nonEmpty =>
        s"(${value.trim}) ${operatorFor(delta)} ${formatNumber(delta.abs, numberType)}"
      case _ =>
        formatNumber(delta, numberType)
    }
  }

  private def incrementTrailingNumber(prefix: String, operator: String, numericSuffix: String, delta: BigDecimal, numberType: NumberType): String = {
    val magnitude = BigDecimal(numericSuffix)
    val trimmedOperator = operator.trim
    val signedMagnitude = if trimmedOperator == "-" then -magnitude else magnitude
    val next = normalizeValue(signedMagnitude + delta, numberType)

    if prefix.isEmpty && (trimmedOperator.isEmpty || trimmedOperator == "-" || trimmedOperator == "+") then
      formatNumber(next, numberType)
    else {
      val displayMagnitude = next.abs
      val displayOperator = if next < 0 then "-" else if trimmedOperator.isEmpty then "" else "+"
      val spacing = if operator.exists(_.isWhitespace) then " " else ""
      s"$prefix${displayOperator}${spacing}${formatNumber(displayMagnitude, numberType)}"
    }
  }

  private def normalizeDelta(delta: BigDecimal, numberType: NumberType): BigDecimal = numberType match {
    case NumberType.IntegerLike => normalizeValue(delta, numberType)
    case NumberType.FractionLike | NumberType.AlgebraicLike => delta
  }

  private def normalizeValue(value: BigDecimal, numberType: NumberType): BigDecimal = numberType match {
    case NumberType.IntegerLike => value.setScale(0, BigDecimal.RoundingMode.HALF_UP)
    case NumberType.FractionLike | NumberType.AlgebraicLike => value
  }

  private def operatorFor(delta: BigDecimal): String = if delta < 0 then "-" else "+"

  private def formatNumber(value: BigDecimal, numberType: NumberType): String = numberType match {
    case NumberType.IntegerLike => value.setScale(0, BigDecimal.RoundingMode.HALF_UP).toBigInt.toString
    case NumberType.FractionLike | NumberType.AlgebraicLike => value.bigDecimal.stripTrailingZeros.toPlainString
  }

  val factory: SimpleWorkbookElementFactory[LabeledNumberInteraction] = new SimpleWorkbookElementFactory[LabeledNumberInteraction]() {
    override protected val constructorFieldOrder = List("elementId", "numberLabel", "numberType", "defaultNumber", "diff")

    override def finishSerialization(baseElement: WorkbookElementSerializable, infoElement: LabeledNumberInteraction): WorkbookElementSerializable = {
      baseElement
        .withElementAddedAs("numberLabel", infoElement.numberLabel)
        .withElementAddedAs[NumberType]("numberType", infoElement.numberType)
        .withElementAdded("defaultNumber", infoElement.defaultValue)
        .withElementAddedAs("diff", infoElement.diff)
    }

    override def finishDeserialization(element: WorkbookElementSerializable): Either[SerializedException, LabeledNumberInteraction] =
      for {
        numberLabel <- element.getElementAs[LanguageMapContentId]("numberLabel")
        numberType <- element.getOptionalElementAs[NumberType]("numberType", NumberType.IntegerLike)
        defaultNumber <- element.getOptionalElementAs("defaultNumber", "0")
        diff <- element.getOptionalElementAs[BigDecimal]("diff", BigDecimal(1))
      } yield LabeledNumberInteraction(element.elementId, numberLabel, numberType, defaultNumber, diff)
  }
}

case class LabeledNumberInteraction(
    override val elementId: ElementId,
    numberLabel: LanguageMapContentId,
    numberType: NumberType,
    override val defaultValue: String = "0",
    diff: BigDecimal = BigDecimal(1),
) extends WorkbookInteractionElement[TextInteractionFormat.type] {

  override val associatedFactory = LabeledNumberInteraction.factory

  lazy val childrenOfThisElement: Seq[WorkbookElement] = List()

  /** `currentValue` one step (`diff`) up or down, as the spinner buttons change it. */
  def stepped(currentValue: String, up: Boolean): String =
    LabeledNumberInteraction.step(currentValue, if up then diff else -diff, numberType)

}
