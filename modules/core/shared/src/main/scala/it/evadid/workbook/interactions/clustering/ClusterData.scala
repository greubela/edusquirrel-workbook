package it.evadid.workbook.interactions.clustering

import it.evadid.core.datastructures.geometry.Point
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.core.datastructures.language.LanguageMapContentId

import scala.util.Random

/** A two-dimensional data set: its points and the names of its axes. */
final case class ClusterData(points: Seq[Point[Double]], xLabel: String, yLabel: String) {
  /** After a click at `at` ([[ClusterData.toggled]]). */
  def toggled(at: Point[Double], reach: Double): ClusterData = copy(points = ClusterData.toggled(points, at, reach, ClusterData.maxPoints))

  /** With other axis names; `;`, which separates the names in [[csv]], becomes a comma. Unchanged where both would be
    * numbers, as they would then be read as a point.
    */
  def withNames(x: String = xLabel, y: String = yLabel): ClusterData = {
    val named = copy(xLabel = x.replace(';', ',').trim, yLabel = y.replace(';', ',').trim)
    if Seq(named.xLabel, named.yLabel).forall(ClusterData.coordinate(_).nonEmpty) then this else named
  }

  /** The data set as text: a header with the axes' names, then one point per line, separated by `;`. */
  def csv: String = (s"$xLabel;$yLabel" +: points.map(p => s"${p.x};${p.y}")).mkString("\n")
}

object ClusterData {
  val maxPoints = 2000

  /** The largest coordinate, which leaves room to compute with its square. */
  val maxCoordinate = 1e9

  val empty: ClusterData = ClusterData(Nil, "x", "y")

  /** `points` without the one nearest to `at` within `reach`, or with a new one at `at` where there is none; unchanged
    * where they would be more than `most`.
    */
  def toggled(points: Seq[Point[Double]], at: Point[Double], reach: Double, most: Int): Seq[Point[Double]] =
    nearest(points, at, reach) match {
      case Some(hit) => points.patch(hit, Nil, 1)
      case None if points.size < most => points :+ at
      case None => points
    }

  /** The index of the point nearest to `at` within `reach`. */
  def nearest(points: Seq[Point[Double]], at: Point[Double], reach: Double): Option[Int] =
    points.indices.filter(points(_).distanceTo(at) <= reach).minByOption(points(_).distanceTo(at))

  private def coordinate(cell: String): Option[Double] = cell.replace(',', '.').toDoubleOption.filter(_.abs <= maxCoordinate)

  /** The data set a text in the form of [[ClusterData.csv]] holds (the example files' form); why it holds none. Values
    * may also be separated by tabs or commas; with `;` or tabs a decimal comma is read as a point. A first line
    * with two numbers is a point, any other the header. A byte order mark before it, as
    * spreadsheets write it, is skipped.
    */
  def fromCsv(text: String): Either[ClusterDataProblem, ClusterData] = {
    val lines = text.stripPrefix("\uFEFF").linesIterator.map(_.trim).filter(_.nonEmpty).toList
    def cells(line: String): List[String] =
      line.split(Seq(";", "\t").find(line.contains(_)).getOrElse(","), -1).toList.map(_.trim)
    def point(line: String): Option[Point[Double]] = cells(line) match {
      case List(x, y) => for (px <- coordinate(x); py <- coordinate(y)) yield Point(px, py)
      case _ => None
    }
    lines match {
      case Nil => Left(ClusterDataProblem.Empty)
      case header :: rows =>
        val (labels, data) = point(header).fold((cells(header), rows))(_ => (List("x", "y"), lines))
        val points = data.map(line => line -> point(line))
        points.collectFirst { case (line, None) => line } match {
          case Some(line) => Left(ClusterDataProblem.NotAPoint(line))
          case None if points.size > maxPoints => Left(ClusterDataProblem.TooManyPoints)
          case None => labels match {
            case List(x, y) => Right(ClusterData(points.flatMap(_._2), x, y))
            case _ => Left(ClusterDataProblem.NotTwoNames(header))
          }
        }
    }
  }

  /** `groups` clearly separated groups of points, each scattered around its own middle; the area grows with their
    * number, so that there is always room for all.
    */
  def separatedGroups(groups: Int, random: Random): ClusterData = {
    val reach = 8.0 * math.sqrt(groups / 6.0).max(1)
    val middles = Iterator.continually(Point(random.between(-reach, reach), random.between(-reach, reach)))
      .scanLeft(List.empty[Point[Double]])((chosen, next) => if chosen.forall(_.distanceTo(next) > 5) then next :: chosen else chosen)
      .find(_.size == groups).getOrElse(Nil)
    ClusterData(middles.flatMap(middle => Seq.fill(40)(Point(middle.x + random.nextGaussian(), middle.y + random.nextGaussian()))), "x", "y")
  }

  /** `count` points scattered evenly over the square from -10 to 10. */
  def scattered(count: Int, random: Random): ClusterData =
    ClusterData(Seq.fill(count)(Point(random.between(-10.0, 10.0), random.between(-10.0, 10.0))), "x", "y")
}

/** The example data sets of the cluster lab, as the files `resources/workbookresources/clustering/<file>.csv`. */
enum ClusterExample(val file: String, val label: LanguageMapContentId) {
  case Flower extends ClusterExample("blume", InteractionEditorLabel.ClusterLab("ExampleFlower"))
  case One extends ClusterExample("eins", InteractionEditorLabel.ClusterLab("ExampleOne"))
  case Iris extends ClusterExample("iris", InteractionEditorLabel.ClusterLab("ExampleIris"))
  case Phones extends ClusterExample("geraete", InteractionEditorLabel.ClusterLab("ExamplePhones"))
  case Ai extends ClusterExample("ki", InteractionEditorLabel.ClusterLab("ExampleAi"))
  case Cloverleaf extends ClusterExample("kleeblatt", InteractionEditorLabel.ClusterLab("ExampleCloverleaf"))
  case Ovals extends ClusterExample("ovale", InteractionEditorLabel.ClusterLab("ExampleOvals"))
  case Mushrooms extends ClusterExample("pilze", InteractionEditorLabel.ClusterLab("ExampleMushrooms"))
  case Smiley extends ClusterExample("smiley", InteractionEditorLabel.ClusterLab("ExampleSmiley"))
  case TwoCircles extends ClusterExample("zweiKreise", InteractionEditorLabel.ClusterLab("ExampleTwoCircles"))
  case TwoMoons extends ClusterExample("zweiMonde", InteractionEditorLabel.ClusterLab("ExampleTwoMoons"))

  /** The file's path in the site's `resources` folder. */
  def resource: String = s"workbookresources/clustering/$file.csv"
}

/** Where an experiment's points come from: an unchanged example, whose file is loaded when it is shown, or a data set of
  * its own, which every change of the points makes of it.
  */
enum ClusterDataset {
  case Example(example: ClusterExample)
  case Own(data: ClusterData)
}
