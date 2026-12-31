package it.evadid.evacuation.core.io

import it.evadid.core.util.io.TypeConverter
import it.evadid.evacuation.core.utility.BinaryUtility.byteToUInt

/** Bytes shortened by the best of a few run-length pipelines; the first byte names the pipeline. evacuationGrid's
  * scenario strings and evacuationFlow's Base64 graphs are written with it.
  */
object ByteCompression extends TypeConverter[Array[Byte], Array[Byte]] {

  private type Stage = TypeConverter[Array[Byte], Array[Byte]]

  /** Runs of one byte as pairs of the run's length (up to 255) and the byte. */
  private val runLength: Stage = new Stage {
    override def convertToO(in: Array[Byte]): Array[Byte] =
      in.foldLeft(List.empty[(Int, Byte)]) {
        case ((length, byte) :: runs, next) if byte == next && length < 255 => (length + 1, byte) :: runs
        case (runs, next) => (1, next) :: runs
      }.reverse.flatMap((length, byte) => List(length.toByte, byte)).toArray

    override def convertToI(out: Array[Byte]): Array[Byte] = {
      require(out.length % 2 == 0, "Run-length bytes come in pairs")
      out.grouped(2).flatMap(pair => Array.fill(byteToUInt(pair(0)))(pair(1))).toArray
    }
  }

  /** The bytes at positions `0, step, 2·step, …`, then `1, step + 1, …` and so on, followed by those after the last
    * whole step; a matrix's columns then form runs.
    */
  private def planes(step: Int): Stage = new Stage {
    private def order(size: Int): IndexedSeq[Int] =
      (0 until step).flatMap(plane => (0 until size / step).map(_ * step + plane)) ++ (size / step * step until size)

    override def convertToO(in: Array[Byte]): Array[Byte] = order(in.length).map(in).toArray

    override def convertToI(out: Array[Byte]): Array[Byte] = {
      val positions = order(out.length).zipWithIndex.sortBy(_._1).map(_._2)
      positions.map(out).toArray
    }
  }

  /** The pipelines by their id, in the order that decides between equally short results: earlier versions took it from
    * their map's iteration order, and saved floors must still be written as before.
    */
  private val pipelines: List[(Int, List[Stage])] = List(
    0 -> Nil,
    10 -> List(planes(2), runLength),
    14 -> List(planes(12), runLength),
    1 -> List(runLength),
    13 -> List(planes(8), runLength),
    12 -> List(planes(4), runLength))

  override def convertToO(in: Array[Byte]): Array[Byte] =
    pipelines.map((id, stages) => id.toByte +: stages.foldLeft(in)((bytes, stage) => stage.convertToO(bytes))).minBy(_.length)

  override def convertToI(out: Array[Byte]): Array[Byte] = {
    require(out.nonEmpty, "Compressed bytes start with their pipeline")
    val id: Int = byteToUInt(out(0))
    val stages = pipelines.collectFirst { case (`id`, stages) => stages }
      .getOrElse(throw new IllegalArgumentException(s"Unknown compression pipeline $id"))
    stages.foldRight(out.drop(1))((stage, bytes) => stage.convertToI(bytes))
  }
}
