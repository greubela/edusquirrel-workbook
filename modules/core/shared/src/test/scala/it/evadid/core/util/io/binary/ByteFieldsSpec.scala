package it.evadid.core.util.io.binary

import munit.FunSuite

class ByteFieldsSpec extends FunSuite {
  test("ints and indices preserve boundaries; ints keep 4 bytes, indices as few as they need") {
    for (v <- List(Int.MinValue, -1, 0, 1, 127, 128, 255, 256, 65535, 65536, Int.MaxValue)) {
      assertEquals(ByteFields.readIndex(ByteFields.writeIndex(v)), v)
      assertEquals(ByteFields.readInt(ByteFields.writeInt(v)), v)
      assertEquals(ByteFields.writeInt(v).length, 4)
    }
    assertEquals(ByteFields.writeIndex(0).toList, List[Byte](0))
    assertEquals(ByteFields.writeIndex(255).toList, List[Byte](-1))
    assertEquals(ByteFields.writeIndex(256).toList, List[Byte](1, 0))
    assertEquals(ByteFields.writeIndex(-1).length, 4)
    assertEquals(ByteFields.writeInt(0x12345678).toList, List[Byte](0x12, 0x34, 0x56, 0x78))
  }
  test("shorts preserve extreme signed values") {
    for (v <- List(Short.MinValue, Short.MaxValue, 0.toShort, (-1).toShort)) {
      assertEquals(ByteFields.readShort(ByteFields.writeShort(v)), v)
      assertEquals(ByteFields.writeShort(v).length, 2)
    }
  }
  test("flags keep their inverted byte values and reject malformed bytes") {
    assertEquals(ByteFields.writeBoolean(true).toList, List[Byte](0))
    assertEquals(ByteFields.writeBoolean(false).toList, List[Byte](1))
    List(true, false).foreach(v => assertEquals(ByteFields.readBoolean(ByteFields.writeBoolean(v)), v))
    List(Array.emptyByteArray, Array[Byte](2), Array[Byte](0, 1)).foreach(bytes => intercept[IllegalArgumentException](ByteFields.readBoolean(bytes)))
  }
  test("fixed fields and indices reject missing or extra bytes") {
    intercept[IllegalArgumentException](ByteFields.readInt(Array[Byte](1)))
    intercept[IllegalArgumentException](ByteFields.readShort(Array[Byte](1, 2, 3)))
    intercept[IllegalArgumentException](ByteFields.readIndex(Array.emptyByteArray))
    intercept[IllegalArgumentException](ByteFields.readIndex(Array.fill[Byte](5)(0)))
  }
  test("index sequences are padded to the widest index after their count and width") {
    assertEquals(ByteFields.writeIndices(List(1, 300, 0)).toList, List[Byte](0, 0, 0, 3, 2, 0, 1, 1, 44, 0, 0))
    for (values <- List(Nil, List(0), List(5, 5, 5), List(1, 70000, -1)))
      assertEquals(ByteFields.readIndices(ByteFields.writeIndices(values)), values)
  }
  test("index sequences reject truncated and inconsistent headers") {
    intercept[IllegalArgumentException](ByteFields.readIndices(Array[Byte](0, 0)))
    intercept[IllegalArgumentException](ByteFields.readIndices(ByteFields.writeInt(1) ++ Array[Byte](3, 1)))
    intercept[IllegalArgumentException](ByteFields.readIndices(ByteFields.writeInt(-1) ++ Array[Byte](0)))
    intercept[IllegalArgumentException](ByteFields.readIndices(ByteFields.writeInt(2) ++ Array[Byte](0)))
  }
}
