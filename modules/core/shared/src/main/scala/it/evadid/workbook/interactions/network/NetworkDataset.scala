package it.evadid.workbook.interactions.network

import upickle.default.ReadWriter
import upickle.implicits.key

/** The example data sets of NetVisard (Daniela Andres, Universität Würzburg, CC BY-NC-SA 4.0), each NetVisard's own ZIP
  * file of images below `resources/workbookresources/networkTraining/` ([[NetworkImages.of]]).
  */
enum NetworkDataset(val file: String) derives ReadWriter {
  @key("grayscale-2x2") case Grayscale2x2 extends NetworkDataset("Graustufen2x2.zip")
  @key("flags-3x3") case Flags3x3 extends NetworkDataset("Flaggen3x3.zip")
  @key("flags-6x6") case Flags6x6 extends NetworkDataset("Flaggen6x6.zip")
  @key("flags-6x6-noise") case Flags6x6Noise extends NetworkDataset("Flaggen6x6Rauschen.zip")

  /** The ZIP file's path below the site's `resources` folder. */
  def resourcePath: String = s"workbookresources/networkTraining/$file"
}

/** One image of a data set: the index of its class among the data set's labels and its pixels row by row, each colour
  * as `0xRRGGBB`.
  */
final case class NetworkImage(label: Int, colors: Seq[Int]) {
  /** What the network reads: each pixel's brightness from 0 to 1, weighted as NetVisard (and the eye) weighs colours. */
  def input: Seq[Double] =
    colors.map(rgb => (0.2126 * ((rgb >> 16) & 0xFF) + 0.7152 * ((rgb >> 8) & 0xFF) + 0.0722 * (rgb & 0xFF)) / 255)
}

/** A data set's images: their size, the class names (`labels`, an output neuron each, in this order) and the images to
  * train with and those to test with.
  */
final case class NetworkImages(width: Int, height: Int, labels: Seq[String], training: Seq[NetworkImage], test: Seq[NetworkImage]) {
  def pixels: Int = width * height

  /** What training aims for on `image`: 1 for its class, the activation's low value for the others (NetVisard). */
  def target(image: NetworkImage, activation: Activation): Seq[Double] =
    labels.indices.map(i => if i == image.label then 1.0 else activation.low)

  /** Whether `network` reads these images and names their classes: one input per pixel, one output per class. */
  def fits(network: NeuralNetwork): Boolean = network.inputs == pixels && network.outputs == labels.size
}

/** An image file of a data set as the browser decoded it: its name, size and colours row by row (`0xRRGGBB`). */
final case class DecodedImage(name: String, width: Int, height: Int, colors: Seq[Int])

object NetworkImages {
  val maxImages = 5000
  val maxPixels = 1024

  /** The data set NetVisard's image files make: each named `<anything>_<Train|Test>_<label>.<extension>`, all of one size;
    * the labels sorted as NetVisard sorts them. Why the files make none.
    */
  def of(files: Seq[DecodedImage]): Either[String, NetworkImages] = {
    val named = files.flatMap(file => file.name.split('/').last.split('.').head.split('_').toSeq.takeRight(2) match {
      case Seq(kind @ ("Train" | "Test"), label) if label.nonEmpty => Some((kind, label, file))
      case _ => None
    })
    val sizes = named.map((_, _, file) => (file.width, file.height)).distinct
    sizes match {
      case Seq((width, height)) if named.size <= maxImages && width * height <= maxPixels &&
          named.forall((_, _, file) => file.colors.size == width * height) =>
        val labels = named.map(_._2).distinct.sorted
        def part(kind: String) = named.collect { case (`kind`, label, file) => NetworkImage(labels.indexOf(label), file.colors) }
        Either.cond(labels.size >= 2, NetworkImages(width, height, labels, part("Train"), part("Test")), "The images name fewer than two classes")
      case Seq() => Left("No file is named <number>_<Train|Test>_<class>.png")
      case Seq(_) => Left(s"A data set holds at most $maxImages images of at most $maxPixels pixels")
      case _ => Left("The images are not all of one size")
    }
  }
}
