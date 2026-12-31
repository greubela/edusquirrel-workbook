package it.evadid.evacuation.evacuationFlow.io

import it.evadid.core.util.io.{Base64Text, Serializer}
import it.evadid.evacuation.core.datastructures.graph.PositionableEdge
import it.evadid.core.util.io.binary.{ByteCompression, ByteFields}
import it.evadid.evacuation.evacuationFlow.model.evagraph.EvaGraphTypes.EvaEdge
import it.evadid.evacuation.evacuationFlow.model.evagraph.{ConnectionInfo, EvaGraphModel, Router}
import upickle.default.ReadWriter

/** The texts the original evacuationFlow application's Store writes a graph as: JSON, or Base64 of a compressed byte
  * layout.
  */
object EvaFlowGraphText {

  private case class StoredGraph(nodes: List[Router], edges: List[EvaEdge]) derives ReadWriter

  /** `{"nodes": [...], "edges": [{"start", "dest", "content"}]}`. */
  val json: Serializer[EvaGraphModel] = Serializer.fromUpickleJson[StoredGraph]
    .map(stored => EvaGraphModel(stored.nodes, stored.edges), graph => StoredGraph(graph.nodesList, graph.edgesList))

  /** The router count, the routers and then the connections, compressed with [[ByteCompression]]. */
  val base64: Serializer[EvaGraphModel] = new Serializer[EvaGraphModel] {
    override def serialize(graph: EvaGraphModel): String = Base64Text.write(ByteCompression.convertToO(bytes(graph)))

    override def deserialize(text: String): EvaGraphModel = graphOf(ByteCompression.convertToI(Base64Text.read(text)))
  }

  private val bytesPerRouter = 9
  private val bytesPerEdge = 12

  private def bytes(graph: EvaGraphModel): Array[Byte] = {
    val routers = graph.nodesList
    ByteFields.writeInt(routers.size) ++ routers.toArray.flatMap(routerBytes) ++ graph.edgesList.toArray.flatMap(edgeBytes(routers, _))
  }

  private def graphOf(bytes: Array[Byte]): EvaGraphModel = {
    require(bytes.length >= 4, "A graph starts with its router count")
    val routersEnd = 4 + ByteFields.readInt(bytes.take(4)) * bytesPerRouter
    require(bytes.length >= routersEnd, "The graph's routers are missing")
    val routers = bytes.slice(4, routersEnd).grouped(bytesPerRouter).map(routerOf).toList
    // Bytes after the last whole connection are ignored, as the original application did.
    val edgeCount = (bytes.length - routersEnd) / bytesPerEdge
    val edges = bytes.slice(routersEnd, routersEnd + edgeCount * bytesPerEdge).grouped(bytesPerEdge).map(edgeOf(routers, _)).toList
    EvaGraphModel(routers, edges)
  }

  /** Position (whole pixels), people, capacity and exit flag. */
  private def routerBytes(router: Router): Array[Byte] = {
    val x = math.round(router.pos.x)
    val y = math.round(router.pos.y)
    require(x.isValidShort && y.isValidShort, "A router's position must be in short range")
    require(router.initCapacity <= Short.MaxValue && router.maxCapacity <= Short.MaxValue, "A router's capacity must be in short range")
    ByteFields.writeShort(x.toShort) ++ ByteFields.writeShort(y.toShort) ++ ByteFields.writeShort(router.initCapacity.toShort) ++
      ByteFields.writeShort(router.maxCapacity.toShort) ++ ByteFields.writeBoolean(router.isExit)
  }

  private def routerOf(bytes: Array[Byte]): Router = {
    def short(from: Int): Short = ByteFields.readShort(bytes.slice(from, from + 2))
    Router.at(short(0), short(2), short(4), short(6), ByteFields.readBoolean(bytes.slice(8, 9)))
  }

  /** The indices of start and destination among the routers, the connection's width and its delay. */
  private def edgeBytes(routers: List[Router], edge: EvaEdge): Array[Byte] = {
    val start = routers.indexOf(edge.start)
    val dest = routers.indexOf(edge.dest)
    require(start >= 0 && dest >= 0, "A connection's routers must belong to the graph")
    require(start <= Short.MaxValue && dest <= Short.MaxValue, "A router's index must be in short range")
    ByteFields.writeShort(start.toShort) ++ ByteFields.writeShort(dest.toShort) ++
      ByteFields.writeInt(edge.content.maxParallelism) ++ ByteFields.writeInt(edge.content.delayInMs)
  }

  private def edgeOf(routers: List[Router], bytes: Array[Byte]): EvaEdge = {
    val start = ByteFields.readShort(bytes.slice(0, 2))
    val dest = ByteFields.readShort(bytes.slice(2, 4))
    require(start >= 0 && dest >= 0 && start < routers.size && dest < routers.size, "A connection names a router the graph lacks")
    new PositionableEdge(routers(start), routers(dest),
      ConnectionInfo(ByteFields.readInt(bytes.slice(4, 8)), ByteFields.readInt(bytes.slice(8, 12))))
  }
}
