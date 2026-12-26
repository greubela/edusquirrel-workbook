package it.evadid.evacuation.core.io.instances.eva

import it.evadid.evacuation.core.io.instances.basic.ByteIndexIO
import it.evadid.evacuation.core.io.traits.encoder.IO

object IndicesIO extends IO[Seq[Int], Array[Byte]] {

  override def decode(out: Array[Byte]): Seq[Int] = MinimalPaddedEncoder(ByteIndexIO).decode(out)


  override def encode(in: Seq[Int]): Array[Byte] = MinimalPaddedEncoder(ByteIndexIO).encode(in)

}
