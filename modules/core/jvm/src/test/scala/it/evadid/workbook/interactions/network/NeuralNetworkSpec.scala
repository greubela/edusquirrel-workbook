package it.evadid.workbook.interactions.network

import it.evadid.core.datastructures.color.RGBColor
import it.evadid.core.datastructures.geometry.Point
import it.evadid.core.util.io.JsonText
import it.evadid.core.util.io.image.PngImage
import it.evadid.core.util.io.zip.ZipArchive
import it.evadid.distribution.clients.ExecutionClient
import it.evadid.workbook.abstractions.{ElementId, ExecutionContextInformation}
import it.evadid.workbook.abstractions.grading.Verdict
import it.evadid.workbook.content.wip.CreateImageRecognitionWorkbook
import munit.FunSuite

import java.awt.image.BufferedImage
import java.io.{ByteArrayInputStream, ByteArrayOutputStream}
import java.nio.file.{Files, Path}
import java.util.zip.ZipInputStream
import javax.imageio.ImageIO
import scala.concurrent.duration.DurationInt
import scala.concurrent.{Await, ExecutionContext}

class NeuralNetworkSpec extends FunSuite {
  private val folder = Path.of(sys.props("user.dir"), "resources", "workbookresources", "networkTraining")

  private given ExecutionContext = ExecutionContext.global

  private def images(dataset: NetworkDataset): NetworkImages =
    Await.result(NetworkImages.load(Files.readAllBytes(folder.resolve(dataset.file))), 30.seconds).fold(fail(_), identity)

  private def fromInt(rgb: Int): RGBColor = RGBColor((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255)

  /** `bytes` decoded by the JVM's own PNG reader, to compare with [[PngImage]]. */
  private def imageIo(bytes: Array[Byte]): PngImage = {
    val image = ImageIO.read(ByteArrayInputStream(bytes))
    // getRGB converts grey from linear to sRGB; a PNG's grey value is the colour's channels as stored.
    def rgb(x: Int, y: Int) =
      if image.getType == BufferedImage.TYPE_BYTE_GRAY then image.getRaster.getSample(x, y, 0) * 0x010101 else image.getRGB(x, y) & 0xFFFFFF
    PngImage(image.getWidth, image.getHeight, (for (y <- 0 until image.getHeight; x <- 0 until image.getWidth) yield fromInt(rgb(x, y))).toVector)
  }

  private def decoded(bytes: Array[Byte]): Either[String, PngImage] = Await.result(PngImage.decode(bytes, 4096), 10.seconds)

  test("PNGs decode as the JVM decodes them: the data sets' images and images of every colour type") {
    val zip = ZipInputStream(Files.newInputStream(folder.resolve(NetworkDataset.Flags6x6Noise.file)))
    Iterator.continually(zip.getNextEntry).takeWhile(_ != null).filter(_.getName.endsWith(".png")).take(200).foreach { entry =>
      val bytes = zip.readAllBytes()
      assertEquals(decoded(bytes), Right(imageIo(bytes)), entry.getName)
    }
    val random = scala.util.Random(7)
    for (kind <- Seq(BufferedImage.TYPE_INT_RGB, BufferedImage.TYPE_INT_ARGB, BufferedImage.TYPE_BYTE_GRAY, BufferedImage.TYPE_BYTE_INDEXED)) {
      val image = BufferedImage(23, 17, kind)
      for (y <- 0 until 17; x <- 0 until 23) image.setRGB(x, y, if random.nextBoolean() then random.nextInt() else (x * 11 << 16) | (y * 15 << 8) | 0xFF000000)
      val out = ByteArrayOutputStream()
      ImageIO.write(image, "png", out)
      assertEquals(decoded(out.toByteArray), Right(imageIo(out.toByteArray)), s"type $kind")
    }
    assert(decoded(Array[Byte](1, 2, 3)).isLeft)
  }

  private def netVisard(name: String, dataset: NetworkDataset): NeuralNetwork =
    NetVisardFormat.read(String(getClass.getResourceAsStream(s"/netvisard/$name.txt").readAllBytes(), "UTF-8"), Some(images(dataset).pixels)).fold(fail(_), _.network)

  test("The data sets hold NetVisard's images and classes, as many as each names") {
    for (dataset <- NetworkDataset.values) {
      val loaded = images(dataset)
      assertEquals((dataset.pixels, dataset.classes), (loaded.pixels, loaded.labels.size), dataset.file)
    }
    val gray = images(NetworkDataset.Grayscale2x2)
    assertEquals((gray.width, gray.height, gray.labels, gray.training.size, gray.test.size), (2, 2, Seq("dunkel", "grau", "hell"), 519, 99))
    assertEquals(images(NetworkDataset.Flags6x6Noise).labels, Seq("h", "v"))
  }

  test("NetVisard's trained networks classify the test images as well as their names say") {
    for ((name, dataset, atLeast) <- Seq(("2x2-tanh-96", NetworkDataset.Grayscale2x2, 95), ("2x2-log-95", NetworkDataset.Grayscale2x2, 94),
        ("3x3-relu-99", NetworkDataset.Flags3x3, 98), ("3x3-tanh-94", NetworkDataset.Flags3x3, 94),
        ("6x6-99", NetworkDataset.Flags6x6, 98), ("6x6-noise", NetworkDataset.Flags6x6Noise, 90))) {
      val network = netVisard(name, dataset)
      assert(network.weights.tail.forall(_.last.forall(_ == 0)), s"$name has no hidden biases")
      val accuracy = NetworkRuns.test(network, images(dataset)).fold(fail(s"$name does not fit"))(_.percent)
      assert(accuracy >= atLeast, s"$name: $accuracy")
    }
  }

  test("A network saved as a NetVisard file reads back the same, hidden biases in extra lines") {
    val network = NeuralNetwork.random(Seq(4, 3, 2), Activation.Logistic, seed = 5)
    val answer = NetworkAnswer(network, 300)
    val text = NetVisardFormat.write(answer)
    assertEquals(text.linesIterator.toSeq.take(3), Seq("2", "0.1", "5;3;2;"))
    assertEquals(text.linesIterator.toSeq.last, "300")
    assertEquals(text.linesIterator.size, 7)
    assertEquals(NetVisardFormat.read(text), Right(answer))
    assertEquals(NetVisardFormat.read(text, Some(4)), Right(answer))
    assert(NetVisardFormat.read(text, Some(9)).isLeft)
    assertEquals(JsonText.read[NetworkAnswer](JsonText.write(answer)), answer)
  }

  test("A NetVisard file without an input bias gets one with weights 0") {
    val answer = NetVisardFormat.read("1\n0.1\n2;1;\n0.5;-0.5;\n", Some(2)).fold(fail(_), identity)
    assertEquals(answer.network.weights, Seq(Seq(Seq(0.5), Seq(-0.5), Seq(0.0))))
    assertEquals(answer.trainedImages, 0)
  }

  test("A text that is no NetVisard file says why") {
    for (layers <- Seq("5;0;3;", "5;x;3;", "-5;-3;", "3;", ""))
      assert(NetVisardFormat.read(s"0\n0.1\n$layers\n\n\n0").isLeft, layers)
  }

  test("A training step follows the gradient of the quadratic error") {
    for (activation <- Activation.values.filter(_.trainable)) {
      val network = NeuralNetwork.random(Seq(3, 4, 2), activation, seed = 11)
      val (input, target) = (Seq(0.2, 0.9, 0.5), Seq(1.0, activation.low))
      def error(n: NeuralNetwork) = n.output(input).zip(target).map((y, t) => (y - t) * (y - t) / 2).sum
      val rate = 1e-6
      val stepped = network.trainedOn(input, target, rate)
      for (k <- network.weights.indices; i <- network.weights(k).indices; j <- network.weights(k)(i).indices) {
        val h = 1e-6
        val w = network.weights(k)(i)(j)
        val numeric = (error(network.withWeight(NeuralNetwork.Connection(k, i, j), w + h)) - error(network.withWeight(NeuralNetwork.Connection(k, i, j), w - h))) / (2 * h)
        val step = (w - stepped.weights(k)(i)(j)) / rate
        assertEqualsDouble(step, numeric, 1e-4, s"$activation weight $k/$i/$j")
      }
    }
  }

  test("Training a new network on the grayscale images raises its test accuracy, reproducibly") {
    val data = images(NetworkDataset.Grayscale2x2)
    val start = NeuralNetwork.random(Seq(4, 8, 3), Activation.Tanh, seed = 1)
    val step = NetworkRuns.train(start, data, 2000, 0.1, seed = 2)
    assertEquals(step.images, 2000)
    assertEquals(NetworkRuns.train(start, data, 2000, 0.1, seed = 2), step)
    val before = NetworkRuns.test(start, data).map(_.percent).getOrElse(0)
    val after = NetworkRuns.test(step.network, data).map(_.percent).getOrElse(0)
    assert(after >= 80 && after > before, s"$before → $after")
  }

  test("The accuracy grader judges the test images of its data set, and fails without them") {
    val context = new ExecutionContextInformation {
      def executor: ExecutionClient = ExecutionClient(Nil)
      def futureExecutionContext: ExecutionContext = ExecutionContext.global
      override def networkImages(dataset: NetworkDataset) = scala.concurrent.Future.successful(images(dataset))
    }
    val answer = NetworkAnswer(netVisard("2x2-tanh-96", NetworkDataset.Grayscale2x2), 0)
    def verdict(grader: NetworkAccuracyGrader) = Await.result(grader.gradeStateSafe(answer, context), 30.seconds).verdict
    assertEquals(verdict(NetworkAccuracyGrader(NetworkDataset.Grayscale2x2, 90)), Verdict.Correct)
    assertEquals(verdict(NetworkAccuracyGrader(NetworkDataset.Grayscale2x2, 99)), Verdict.Incorrect)
    assertEquals(verdict(NetworkAccuracyGrader(NetworkDataset.Flags3x3, 10)), Verdict.Incorrect)
    assert(Await.ready(NetworkAccuracyGrader(NetworkDataset.Grayscale2x2, 90).gradeStateSafe(answer, ExecutionContextInformation.default), 30.seconds)
      .value.exists(_.isFailure))
  }

  test("A network that does not fit the data set is neither trained nor tested") {
    val data = images(NetworkDataset.Flags3x3)
    val network = NeuralNetwork.random(Seq(4, 3), Activation.ReLU, seed = 3)
    assertEquals(NetworkRuns.train(network, data, 10, 0.1, 1).network, network)
    assertEquals(NetworkRuns.test(network, data), None)
  }

  test("Files that name no image of the data set are left out before they are read") {
    val image = ByteArrayOutputStream()
    ImageIO.write(BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", image)
    val zip = ZipArchive.write(Seq("1_Train_a.png" -> image.toByteArray, "2_Test_b.png" -> image.toByteArray,
      "__MACOSX/._1_Train_a.png" -> Array[Byte](1, 2), "preview.png" -> Array[Byte](3)), java.time.Instant.EPOCH).fold(error => fail(error.toString), identity)
    assertEquals(Await.result(NetworkImages.load(zip), 10.seconds).map(_.labels), Right(Seq("a", "b")))
  }

  test("Image files that make no data set say why") {
    assert(NetworkImages.of(Nil).isLeft)
    assert(NetworkImages.of(Seq("1_Train_a.png" -> PngImage(1, 1, Vector(RGBColor.black)), "2_Test_b.png" -> PngImage(2, 1, Vector(RGBColor.black, RGBColor.black)))).isLeft)
    assertEquals(NetworkImages.of(Seq("x/1_Train_a.png" -> PngImage(1, 1, Vector(RGBColor.black)), "2_Test_b.png" -> PngImage(1, 1, Vector(RGBColor.white))))
      .map(_.labels), Right(Seq("a", "b")))
  }

  test("The digits' data set holds the image recognition workbook's digits, read as its pixels") {
    val digits = images(NetworkDataset.Digits3x5)
    assertEquals((digits.width, digits.height, digits.test.map(_.label)), (NetworkDataset.Digits3x5.width, NetworkDataset.Digits3x5.height, digits.labels.indices.toSeq))
    val expected = CreateImageRecognitionWorkbook.digitImages.map(_.pixels.map(on => if on then 1.0 else 0.0))
    for ((image, pixels) <- digits.test.zip(expected); (value, pixel) <- image.input.zip(pixels)) assertEqualsDouble(value, pixel, 1e-9)
  }

  /** The digits' network as the task gives it, with the left, right and bottom detectors and the outputs of 8, 7, 4 and 1. */
  private def solved(task: NetworkTrainingInteraction): NeuralNetwork = {
    def set(network: NeuralNetwork, layer: Int, to: Int, weights: Seq[Double], threshold: Double) =
      weights.zipWithIndex.map((weight, from) => NeuralNetwork.Connection(layer - 1, from, to) -> weight)
        .foldLeft(network.withThreshold(layer, to, threshold)) { case (changed, (connection, weight)) => changed.withWeight(connection, weight) }
    def pixels(on: (Int, Int) => Boolean) = for (row <- 0 until 5; column <- 0 until 3) yield if on(row, column) then 1.0 else 0.0
    val detectors = Seq(pixels((_, column) => column == 0) -> 5.0, pixels((_, column) => column == 2) -> 5.0, pixels((row, _) => row == 4) -> 3.0)
      .zipWithIndex.foldLeft(task.defaultValue.network) { case (network, ((weights, threshold), i)) => set(network, 1, 2 + i, weights, threshold) }
    // Top, middle, left, right, bottom.
    Seq(8 -> (Seq(1.0, 1, 1, 1, 1), 5.0), 7 -> (Seq(1.0, -1, -1, 1, -1), 2.0), 4 -> (Seq(-1.0, 1, -1, 1, -1), 2.0), 1 -> (Seq(-1.0, -1, -1, -1, -1), 0.0))
      .foldLeft(detectors) { case (network, (digit, (weights, threshold))) => set(network, 2, digit, weights, threshold) }
  }

  private lazy val digitTask: NetworkTrainingInteraction =
    CreateImageRecognitionWorkbook().createWorkbook.allInteractionsInThisInstance.collect { case task: NetworkTrainingInteraction => task } match {
      case Seq(task) => task
      case tasks => fail(s"${tasks.size} networks")
    }

  test("A network of thresholds recognizes a digit where one output alone is active") {
    val digits = images(NetworkDataset.Digits3x5)
    assertEquals(NetworkRuns.test(digitTask.defaultValue.network, digits).map(_.correct), Some(0))
    assertEquals(NetworkRuns.test(solved(digitTask), digits).map(_.chosen), Some(Seq.tabulate(10)(digit => Option.when(Seq(1, 4, 7, 8).contains(digit))(digit))))
    assertEquals(Seq(Seq(1.0, 0, 1), Seq(Double.NaN, 1), Seq(1.0, Double.NaN), Nil, Seq(0.5, 2)).map(NeuralNetwork.highest), Seq(None, None, None, None, Some(1)))
  }

  test("Training that grows beyond all numbers ends without an error") {
    val start = NeuralNetwork(Seq(4, 2, 3), Activation.ReLU, Seq(Seq.fill(5, 2)(1e200), Seq.fill(3, 3)(1e200)))
    assert(NetworkRuns.train(start, images(NetworkDataset.Grayscale2x2), 50, 0.1, seed = 2).diverged)
  }

  test("A task of thresholds takes only such networks for its images, and cannot be trained; others take none") {
    val network = solved(digitTask)
    val text = NetVisardFormat.write(NetworkAnswer(network, 0))
    assertEquals(NetVisardFormat.read(text, Some(15)).map(_.network), Right(network))
    assert(digitTask.accepts(network))
    assert(!digitTask.accepts(network.withWeight(NeuralNetwork.Connection(0, 0, 0), 0.5)))
    assert(!digitTask.accepts(network.copy(activation = Activation.Tanh)))
    assert(!NetworkTrainingInteraction(ElementId("free")).accepts(network))
    intercept[IllegalArgumentException](digitTask.copy(modes = NetworkTrainerMode.values.toSeq))
  }

  test("the layout of thresholds drops a choice the network lacks") {
    val layout = ThresholdNetworkLayout(Seq(15, 10), 3, 5)
    assertEquals(Seq(NetworkChoice.Neuron(1, 9), NetworkChoice.Neuron(1, 10), NetworkChoice.Neuron(2, 0), NetworkChoice.Neuron(0, 0)).flatMap(layout.chosen), Seq(NetworkChoice.Neuron(1, 9)))
  }

  test("the layout of thresholds keeps cards, pixels and fields inside and apart") {
    val layout = ThresholdNetworkLayout(Seq(15, 5, 4, 10), 3, 5)
    assertEquals((layout.image.size, layout.cardPixels(0).size), (15, 15))
    assert((0 until 5).map(layout.card).sliding(2).forall(pair => pair(0).endY < pair(1).startY))
    for (layer <- layout.neuronLayers; neuron <- 0 until layout.layers(layer)) {
      val fields = layout.connections(layer).filter(_.to == neuron).map(connection => layout.field(connection) -> layout.start(connection))
      assert(fields.map(_._1.y).sliding(2).forall(pair => pair(1) - pair(0) >= 29))
      assert(fields.forall((field, start) => field.x - start.x >= ThresholdNetworkLayout.fieldWidth / 2))
      assert(layout.threshold(layer, neuron).x + ThresholdNetworkLayout.fieldWidth <= layout.width)
    }
  }

  test("The layout finds the connection under the pointer, but none on a neuron") {
    val layout = NetworkLayout(Seq(4, 8, 3))
    val connection = NeuralNetwork.Connection(1, 8, 2)
    val middle = layout.start(connection).between(layout.end(connection), 0.4)
    assertEquals(layout.connectionNear(middle, 1).map(found => Point.distanceToSegment(middle, layout.start(found), layout.end(found)) < 1e-6), Some(true))
    assertEquals(layout.connectionNear(layout.position(1, 3), 5), None)
    assertEquals(layout.connections(1).size, 27)
  }

  test("a layout with field room keeps the fields of every neuron apart, and is no larger than usual for a small network") {
    for (layers <- Seq(Seq(4, 3), Seq(4, 8, 3), Seq(36, 8, 2), Seq(100, 32, 32, 32, 32, 100))) {
      val layout = NetworkLayout.withFieldRoom(layers)
      for (layer <- layers.indices.tail; neuron <- 0 until layers(layer)) {
        val chosen = layout.chosen(NetworkChoice.Neuron(layer, neuron))
        val fields = layout.fieldColumn(chosen)
        assertEquals(fields.map(_._1), chosen)
        assertEquals(chosen, (0 to layers(layer - 1)).map(NeuralNetwork.Connection(layer - 1, _, neuron)))
        assert(fields.map(_._2.y).sliding(2).forall(pair => pair(1) - pair(0) >= 29))
        assert(fields.forall((connection, field) => field.x - layout.start(connection).x >= 83))
      }
    }
    assertEquals(NetworkLayout.withFieldRoom(Seq(4, 8, 3)), NetworkLayout(Seq(4, 8, 3)))
  }

  test("a choice the network lacks names no connection") {
    val layout = NetworkLayout(Seq(4, 3))
    val lacking = Seq(NetworkChoice.Neuron(0, 1), NetworkChoice.Neuron(2, 0), NetworkChoice.Neuron(1, 3),
      NetworkChoice.Weight(NeuralNetwork.Connection(1, 0, 0)), NetworkChoice.Weight(NeuralNetwork.Connection(-1, 0, 0)))
    assertEquals(lacking.flatMap(layout.chosen), Nil)
    assertEquals(layout.chosen(NetworkChoice.Weight(NeuralNetwork.Connection(0, 4, 2))), Seq(NeuralNetwork.Connection(0, 4, 2)))
  }
}
