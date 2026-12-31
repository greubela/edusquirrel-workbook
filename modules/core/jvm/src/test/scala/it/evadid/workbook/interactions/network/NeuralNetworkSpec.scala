package it.evadid.workbook.interactions.network

import it.evadid.core.util.io.JsonText
import munit.FunSuite

import java.io.ByteArrayInputStream
import java.nio.file.{Files, Path}
import java.util.zip.ZipInputStream
import javax.imageio.ImageIO

class NeuralNetworkSpec extends FunSuite {
  private val folder = Path.of(sys.props("user.dir"), "resources", "workbookresources", "networkTraining")

  /** A data set's ZIP decoded as the browser decodes it. */
  private def images(dataset: NetworkDataset): NetworkImages = {
    val zip = ZipInputStream(Files.newInputStream(folder.resolve(dataset.file)))
    val files = Iterator.continually(zip.getNextEntry).takeWhile(_ != null).filter(_.getName.endsWith(".png")).map { entry =>
      val image = ImageIO.read(ByteArrayInputStream(zip.readAllBytes()))
      DecodedImage(entry.getName, image.getWidth, image.getHeight,
        for (y <- 0 until image.getHeight; x <- 0 until image.getWidth) yield image.getRGB(x, y) & 0xFFFFFF)
    }.toVector
    NetworkImages.of(files).fold(fail(_), identity)
  }

  private def netVisard(name: String, dataset: NetworkDataset): NeuralNetwork =
    NetVisardFormat.read(Files.readString(folder.resolve("networks").resolve(s"$name.txt")), Some(images(dataset).pixels)).fold(fail(_), _.network)

  test("The data sets hold NetVisard's images and classes") {
    val gray = images(NetworkDataset.Grayscale2x2)
    assertEquals((gray.width, gray.height, gray.labels, gray.training.size, gray.test.size), (2, 2, Seq("dunkel", "grau", "hell"), 519, 99))
    assertEquals(images(NetworkDataset.Flags6x6Noise).labels, Seq("h", "v"))
  }

  test("NetVisard's trained networks classify the test images as well as their names say") {
    for ((name, dataset, atLeast) <- Seq(("2x2-tanh-96", NetworkDataset.Grayscale2x2, 0.95), ("2x2-log-95", NetworkDataset.Grayscale2x2, 0.94),
        ("3x3-relu-99", NetworkDataset.Flags3x3, 0.98), ("3x3-tanh-94", NetworkDataset.Flags3x3, 0.94),
        ("6x6-99", NetworkDataset.Flags6x6, 0.98), ("6x6-noise", NetworkDataset.Flags6x6Noise, 0.9))) {
      val network = netVisard(name, dataset)
      assert(network.weights.tail.forall(_.last.forall(_ == 0)), s"$name has no hidden biases")
      val accuracy = NetworkRuns.test(network, images(dataset)).fold(fail(s"$name does not fit"))(_.accuracy)
      assert(accuracy >= atLeast, s"$name: $accuracy")
    }
  }

  test("A network saved as a NetVisard file reads back the same, hidden biases in extra lines") {
    val network = NeuralNetwork.random(Seq(4, 3, 2), Activation.Logistic, seed = 5)
    val answer = NetworkAnswer(network, 0.02, 300)
    val text = NetVisardFormat.write(answer)
    assertEquals(text.linesIterator.toSeq.take(3), Seq("2", "0.02", "5;3;2;"))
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

  test("A training step follows the gradient of the quadratic error") {
    for (activation <- Activation.values) {
      val network = NeuralNetwork.random(Seq(3, 4, 2), activation, seed = 11)
      val (input, target) = (Seq(0.2, 0.9, 0.5), Seq(1.0, activation.low))
      def error(n: NeuralNetwork) = n.output(input).zip(target).map((y, t) => (y - t) * (y - t) / 2).sum
      val rate = 1e-6
      val stepped = network.trainedOn(input, target, rate)
      for (k <- network.weights.indices; i <- network.weights(k).indices; j <- network.weights(k)(i).indices) {
        val h = 1e-6
        val w = network.weights(k)(i)(j)
        val numeric = (error(network.withWeight(k, i, j, w + h)) - error(network.withWeight(k, i, j, w - h))) / (2 * h)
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
    val before = NetworkRuns.test(start, data).map(_.accuracy).getOrElse(0.0)
    val after = NetworkRuns.test(step.network, data).map(_.accuracy).getOrElse(0.0)
    assert(after >= 0.8 && after > before, s"$before → $after")
  }

  test("A network that does not fit the data set is neither trained nor tested") {
    val data = images(NetworkDataset.Flags3x3)
    val network = NeuralNetwork.random(Seq(4, 3), Activation.ReLU, seed = 3)
    assertEquals(NetworkRuns.train(network, data, 10, 0.1, 1).network, network)
    assertEquals(NetworkRuns.test(network, data), None)
  }

  test("Image files that make no data set say why") {
    assert(NetworkImages.of(Nil).isLeft)
    assert(NetworkImages.of(Seq(DecodedImage("1_Train_a.png", 1, 1, Seq(0)), DecodedImage("2_Test_b.png", 2, 1, Seq(0, 0)))).isLeft)
    assertEquals(NetworkImages.of(Seq(DecodedImage("x/1_Train_a.png", 1, 1, Seq(0)), DecodedImage("2_Test_b.png", 1, 1, Seq(0xFFFFFF))))
      .map(_.labels), Right(Seq("a", "b")))
  }

  test("Seeded permutations hold every index once") {
    val order = Seeded(42).permutation(50)
    assertEquals(order.sorted, (0 until 50).toVector)
    assertNotEquals(order, (0 until 50).toVector)
  }
}
