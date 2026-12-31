package it.evadid.core.util.io.binary

import munit.FunSuite

import scala.util.Random

class ByteCompressionSpec extends FunSuite {
  private val samples = List(Array.emptyByteArray, Array[Byte](0), Array[Byte](-1), Array[Byte](0, -128, 127, -1, 1, 3),
    (0 until 256).map(_.toByte).toArray, Array.fill[Byte](600)(-42), Array.tabulate[Byte](97)(i => (i % 12).toByte),
    Array.fill[Byte](333)(new Random(3).nextInt(4).toByte))

  test("every payload survives compression") {
    samples.foreach(bytes => assertEquals(ByteCompression.convertToI(ByteCompression.convertToO(bytes)).toList, bytes.toList))
  }
  test("runs are split at 255 bytes and ties go to the earlier pipeline") {
    // Byte planes of step 2, then run lengths: as short as run lengths alone, and listed first.
    assertEquals(ByteCompression.convertToO(Array.fill[Byte](256)(7)).toList, List[Byte](10, -1, 7, 1, 7))
    assertEquals(ByteCompression.convertToO(Array.emptyByteArray).toList, List[Byte](0))
  }
  test("byte planes turn a matrix's repeating columns into runs") {
    assertEquals(ByteCompression.convertToO(Array.tabulate[Byte](48)(i => (i % 4).toByte)).toList, List[Byte](12, 12, 0, 12, 1, 12, 2, 12, 3))
  }
  test("unknown pipelines and broken run lengths are rejected") {
    intercept[IllegalArgumentException](ByteCompression.convertToI(Array.emptyByteArray))
    intercept[IllegalArgumentException](ByteCompression.convertToI(Array[Byte](99)))
    intercept[IllegalArgumentException](ByteCompression.convertToI(Array[Byte](1, 2)))
    assert(ByteCompression.tryConvertToI(Array[Byte](99)).isLeft)
  }
}
