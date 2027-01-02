package it.evadid.workbook.interactions.network

import it.evadid.core.datastructures.color.RGBColor
import it.evadid.core.util.io.image.PngImage
import it.evadid.core.util.io.zip.ZipArchive
import upickle.default.ReadWriter
import upickle.implicits.key

import scala.concurrent.{ExecutionContext, Future}
import scala.util.control.NonFatal

/** The built-in data sets, each a ZIP file of images below `resources/workbookresources/networkTraining/`
  * ([[NetworkImages.load]]), with the size of its images and its number of classes, which a network for it reads and
  * names. The flags and the grayscale images are NetVisard's (Daniela Andres, Universität Würzburg, CC BY-NC-SA 4.0), the
  * digits the image recognition workbook's, one test image each, whose dark pixels are stored white, so that they read as 1.
  */
enum NetworkDataset(val file: String, val width: Int, val height: Int, val classes: Int) derives ReadWriter {
  @key("grayscale-2x2") case Grayscale2x2 extends NetworkDataset("Graustufen2x2.zip", 2, 2, 3)
  @key("flags-3x3") case Flags3x3 extends NetworkDataset("Flaggen3x3.zip", 3, 3, 2)
  @key("flags-6x6") case Flags6x6 extends NetworkDataset("Flaggen6x6.zip", 6, 6, 2)
  @key("flags-6x6-noise") case Flags6x6Noise extends NetworkDataset("Flaggen6x6Rauschen.zip", 6, 6, 2)
  @key("digits-3x5") case Digits3x5 extends NetworkDataset("Ziffern3x5.zip", 3, 5, 10)

  def pixels: Int = width * height

  /** Whether it has images to train with: the digits are for networks built by hand. */
  def trains: Boolean = this != Digits3x5

  /** The ZIP file's path below the site's `resources` folder. */
  def resourcePath: String = s"workbookresources/networkTraining/$file"

  /** Whether `network` reads these images and names their classes. */
  def fits(network: NeuralNetwork): Boolean = network.fits(pixels, classes)

  /** An untrained network for these images: one hidden layer of 8 neurons, tanh, the same random weights every time. */
  def newNetwork: NeuralNetwork = NeuralNetwork.random(Seq(pixels, 8, classes), Activation.Tanh, seed = 1)
}

/** One image of a data set: the index of its class among the data set's labels and its pixels row by row. */
final case class NetworkImage(label: Int, colors: Seq[RGBColor]) {
  /** What the network reads: each pixel's brightness from 0 to 1, weighted as NetVisard (and the eye) weighs colours. */
  def input: Seq[Double] =
    colors.map(color => (0.2126 * color.red + 0.7152 * color.green + 0.0722 * color.blue) / 255)

  /** Which pixels a drawing in two colours shows as on. */
  def on: Seq[Boolean] = input.map(NetworkImage.isOn)
}

object NetworkImage {
  /** Whether a pixel the network reads as `value` is on rather than off. */
  def isOn(value: Double): Boolean = value >= 0.5
}

/** A data set's images: their size, the class names (`labels`, an output neuron each, in this order) and the images to
  * train with and those to test with.
  */
final case class NetworkImages(width: Int, height: Int, labels: Seq[String], training: Seq[NetworkImage], test: Seq[NetworkImage]) {
  def pixels: Int = width * height

  /** What training aims for on `image`: 1 for its class, the activation's low value for the others (NetVisard). */
  def target(image: NetworkImage, activation: Activation): Seq[Double] =
    labels.indices.map(i => if i == image.label then 1.0 else activation.low)

  /** Whether `network` reads these images and names their classes. */
  def fits(network: NeuralNetwork): Boolean = network.fits(pixels, labels.size)
}

object NetworkImages {
  val maxImages = 5000

  /** What a data set's ZIP may hold: its images, a few other files, a few MB. */
  private val limits = ZipArchive.Limits(maxFileBytes = 1024 * 1024, maxArchiveBytes = 32 * 1024 * 1024, maxEntries = maxImages + 16)

  /** The part of the data set (`Train` or `Test`) and the class an image file's name says; none for any other file. */
  private def named(file: String): Option[(String, String)] =
    file.split('/').last.split('.').headOption.toSeq.flatMap(_.split('_').toSeq.takeRight(2)) match {
      case Seq(part @ ("Train" | "Test"), label) if label.nonEmpty => Some((part, label))
      case _ => None
    }

  /** The data set a NetVisard ZIP holds ([[of]]): its PNG files named as such decoded, other files left out. Why it holds none. */
  def load(zip: Array[Byte])(using ExecutionContext): Future[Either[String, NetworkImages]] =
    ZipArchive.files(zip, limits).flatMap { files =>
      Future.traverse(files.filter((name, _) => name.toLowerCase.endsWith(".png") && named(name).isDefined)) { (name, bytes) =>
        PngImage.decode(bytes, NeuralNetwork.maxOuterNeurons).map(_.left.map(reason => s"$name: $reason").map(name -> _))
      }
    }.map(decoded => decoded.collectFirst { case Left(reason) => reason }.toLeft(decoded.collect { case Right(file) => file }).flatMap(of))
      .recover { case NonFatal(error) => Left(Option(error.getMessage).getOrElse("The file is no ZIP archive")) }

  /** The data set NetVisard's image files make: each named `<anything>_<Train|Test>_<label>.<extension>`, all of one size;
    * the labels sorted as NetVisard sorts them. Why the files make none.
    */
  def of(files: Seq[(String, PngImage)]): Either[String, NetworkImages] = {
    val images = files.flatMap((name, file) => named(name).map((part, label) => (part, label, file)))
    val sizes = images.map((_, _, file) => (file.width, file.height)).distinct
    sizes match {
      case Seq((width, height)) if images.size <= maxImages && width * height <= NeuralNetwork.maxOuterNeurons &&
          images.forall((_, _, file) => file.colors.size == width * height) =>
        val labels = images.map(_._2).distinct.sorted
        def part(kind: String) = images.collect { case (`kind`, label, file) => NetworkImage(labels.indexOf(label), file.colors) }
        Either.cond(labels.size >= 2 && labels.size <= NeuralNetwork.maxOuterNeurons,
          NetworkImages(width, height, labels, part("Train"), part("Test")), s"The images do not name 2 to ${NeuralNetwork.maxOuterNeurons} classes")
      case Seq() => Left("No file is named <number>_<Train|Test>_<class>.png")
      case Seq(_) => Left(s"A data set holds at most $maxImages images of at most ${NeuralNetwork.maxOuterNeurons} pixels")
      case _ => Left("The images are not all of one size")
    }
  }
}
