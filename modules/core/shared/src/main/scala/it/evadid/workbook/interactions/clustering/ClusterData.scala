package it.evadid.workbook.interactions.clustering

import it.evadid.core.datastructures.geometry.Point
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.core.datastructures.language.LanguageMapContentId

import scala.util.Random

/** A two-dimensional data set: its points and the names of its axes. */
final case class ClusterData(points: Seq[Point[Double]], xLabel: String, yLabel: String) {
  def withPoint(point: Point[Double]): ClusterData = copy(points = points :+ point)

  def withoutPoint(point: Point[Double]): ClusterData = copy(points = points.filterNot(_ == point))

  /** The data set as text: a header with the axes' names, then one point per line, separated by `;`. */
  def csv: String = (s"$xLabel;$yLabel" +: points.map(p => s"${p.x};${p.y}")).mkString("\n")
}

object ClusterData {
  val maxPoints = 2000

  val empty: ClusterData = ClusterData(Nil, "x", "y")

  /** The smallest and the largest coordinates of `points`; none without points. */
  def bounds(points: Seq[Point[Double]]): Option[(Point[Double], Point[Double])] = Option.when(points.nonEmpty)(
    (Point(points.map(_.x).min, points.map(_.y).min), Point(points.map(_.x).max, points.map(_.y).max)))

  def isValid(data: ClusterData): Boolean =
    data.points.size <= maxPoints && data.points.forall(p => p.x.isFinite && p.y.isFinite)

  /** The data set a text in the form of [[ClusterData.csv]] holds (the example files' form); why it holds none. Values
    * may also be separated by tabs or commas; with `;` or tabs a decimal comma is read as a point.
    */
  def fromCsv(text: String): Either[String, ClusterData] = {
    val lines = text.linesIterator.map(_.trim).filter(_.nonEmpty).toList
    def cells(line: String): List[String] =
      if line.contains(';') then line.split(';').toList.map(_.trim.replace(',', '.'))
      else if line.contains('\t') then line.split('\t').toList.map(_.trim.replace(',', '.'))
      else line.split(',').toList.map(_.trim)
    def point(line: String): Option[Point[Double]] = cells(line) match {
      case List(x, y) => for (px <- x.toDoubleOption.filter(_.isFinite); py <- y.toDoubleOption.filter(_.isFinite)) yield Point(px, py)
      case _ => None
    }
    lines match {
      case Nil => Left("The text holds no data set")
      case header :: rows =>
        val (labels, data) = point(header).fold((cells(header), rows))(_ => (List("x", "y"), lines))
        val points = data.map(line => line -> point(line))
        points.collectFirst { case (line, None) => line } match {
          case Some(line) => Left(s"Not a point with two numbers: $line")
          case None if points.size > maxPoints => Left(s"At most $maxPoints points")
          case None => labels match {
            case List(x, y) => Right(ClusterData(points.flatMap(_._2), x, y))
            case _ => Left(s"Not two axis names: $header")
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
