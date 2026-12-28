package it.evadid.evacuation.core.io.instances.binary

import it.evadid.evacuation.core.datastructures.seqs.BitSequence
import munit.FunSuite
import scala.util.Random

class BinaryConvertersSpec extends FunSuite {
  private val samples = List(Array.emptyByteArray, Array[Byte](0), Array[Byte](-1),
    Array[Byte](0, -128, 127, -1, 1, 3), (0 until 256).map(_.toByte).toArray,
    Array.fill[Byte](600)(-42))
  test("run-length coding preserves every byte and splits runs at 255") {
    val codec = new RunLengthConverter
    samples.foreach(v => assertEquals(codec.reconstruct(codec.convert(v)).toList, v.toList))
    assertEquals(codec.convert(Array.fill[Byte](256)(7)).toList, List[Byte](-1, 7, 1, 7))
    intercept[AssertionError](codec.reconstruct(Array[Byte](2)))
  }
  test("byte-plane coding preserves remainder groups and steps larger than the input") {
    for (step <- List(1, 2, 3, 4, 12); bytes <- samples) {
      val codec = BytePlaneConverter(step)
      assertEquals(codec.reconstruct(codec.convert(bytes)).toList, bytes.toList)
    }
    intercept[IllegalArgumentException](BytePlaneConverter(0))
  }
  test("the minimum encoder preserves payloads through every registered pipeline") {
    val codec = new MinimalEncoder
    for ((id, pipeline) <- codec.encodingShemes; input <- samples) {
      val encoded = pipeline.foldLeft(input)((v, c) => c.convert(v))
      assertEquals(codec.reconstruct(Array(id.toByte) ++ encoded).toList, input.toList, s"scheme $id")
    }
    samples.foreach(v => assertEquals(codec.reconstruct(codec.convert(v)).toList, v.toList))
  }
}
