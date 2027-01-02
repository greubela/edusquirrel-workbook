package it.evadid.workbook.interactions.sketch

import it.evadid.core.datastructures.color.RGBColor
import it.evadid.core.datastructures.geometry.Point
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.util.error.SerializedException
import it.evadid.workbook.abstractions.InteractionFormat.LineSketchInteractionFormat
import it.evadid.workbook.abstractions.scaffolding.HintCardScaffolder
import it.evadid.workbook.abstractions.{ElementId, InteractionEditorLabel, WorkbookInteractionElement}
import it.evadid.workbook.interactions.pixel.PixelPosition
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}

/** Sketching with straight coloured lines between the points of a grid of `columns` × `rows`, as the drawing of a turtle
  * program consists of them. It is ungraded: a sketch says what the learner expects, and they compare it themselves.
  * The task may set the `colors` to choose from, else they are the [[LineSketchInteraction.defaultColors]]; `hintCards` are the author's hints ([[HintCardScaffolder]]).
  */
case class LineSketchInteraction(elementId: ElementId, columns: Int = 13, rows: Int = 13,
    colors: Option[Seq[RGBColor]] = None, hintCards: Seq[LanguageMapContentId] = Nil)
  extends WorkbookInteractionElement[LineSketchInteractionFormat.type] {

  require(Seq(columns, rows).forall(size => size >= 2 && size <= 40), "A sketch has 2 to 40 points in each direction")
  require(colors.forall(own => own.nonEmpty && own.distinct == own), "A sketch needs colours, each once")

  /** The colours to choose from, in their order, each with its name if it is one of the default colours. */
  def palette: Seq[(RGBColor, Option[LanguageMapContentId])] =
    colors.getOrElse(LineSketchInteraction.defaultColors.map(_._1)).map(color => color -> LineSketchInteraction.defaultColors.toMap.get(color))

  override lazy val childrenOfThisElement = Nil
  override val defaultValue: SketchAnswer = SketchAnswer()
  override val scaffoldingElements = Option.when(hintCards.nonEmpty)(HintCardScaffolder[SketchAnswer, Unit, Unit](hintCards)).toSeq
  override val associatedFactory = LineSketchInteraction.factory

  override def validateState(answer: SketchAnswer): Unit =
    require(answer.lines.flatMap(line => Seq(line.from, line.to)).forall(at => at == nearest(at.toPoint)), "Stored lines leave the grid")

  /** The grid point closest to `at`, which is given in steps of the grid. */
  def nearest(at: Point[Double]): PixelPosition =
    PixelPosition(at.y.round.toInt.max(0).min(rows - 1), at.x.round.toInt.max(0).min(columns - 1))
}

object LineSketchInteraction {
  /** The colours of a task that sets none, in the order offered, with their names. */
  val defaultColors: Seq[(RGBColor, LanguageMapContentId)] = Seq(
    RGBColor.red -> InteractionEditorLabel.LineSketch("Red"), RGBColor.blue -> InteractionEditorLabel.LineSketch("Blue"),
    RGBColor.green -> InteractionEditorLabel.LineSketch("Green"), RGBColor.yellow -> InteractionEditorLabel.LineSketch("Yellow"))

  val factory = new WorkbookElementFactory.SimpleWorkbookElementFactory[LineSketchInteraction] {
    override protected val constructorFieldOrder = List("elementId", "columns", "rows", "colors", "hintCards")

    override def finishSerialization(base: WorkbookElementSerializable, e: LineSketchInteraction): WorkbookElementSerializable =
      base.withElementAddedAs("columns", e.columns).withElementAddedAs("rows", e.rows)
        .withElementAddedAs("colors", e.colors).withElementAddedAs("hintCards", e.hintCards)

    override def finishDeserialization(e: WorkbookElementSerializable): Either[SerializedException, LineSketchInteraction] =
      for {
        columns <- e.getElementAs[Int]("columns")
        rows <- e.getElementAs[Int]("rows")
        colors <- e.getElementAs[Option[Seq[RGBColor]]]("colors")
        hintCards <- e.getElementAs[Seq[LanguageMapContentId]]("hintCards")
      } yield LineSketchInteraction(e.elementId, columns, rows, colors, hintCards)
  }
}
