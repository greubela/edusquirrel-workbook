package it.evadid.evacuation.core.io.instances.eva.evacuationFlow

import it.evadid.evacuation.core.io.instances.binary.MinimalEncoder
import it.evadid.evacuation.core.io.instances.string.Base64IO
import it.evadid.evacuation.core.io.traits.encoder.IO
import it.evadid.evacuation.evacuationFlow.model.evagraph.EvaGraphTypes.{EvaEdge, EvaGraph}
import it.evadid.evacuation.evacuationFlow.model.evagraph.{ConnectionInfo, EvaGraphModel, Router}

object EvaFlowGraphBase64Converter extends IO[EvaGraphModel, String] {

  override def decode(out: String): EvaGraphModel = {
    val minBytes = Base64IO.decode(out)
    val rawBytes = new MinimalEncoder().reconstruct(minBytes)
    EvaFlowGraphByteIO.decode(rawBytes)
  }

  override def encode(in: EvaGraphModel): String = {
    val bytes = EvaFlowGraphByteIO.encode(in)
    val minBytes = new MinimalEncoder().convert(bytes)
    Base64IO.encode(minBytes)
  }

}
