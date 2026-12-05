package it.evadid.vm.conversion.project

import scala.concurrent.{ExecutionContext, Future}
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*
import scala.scalajs.js.typedarray.Uint8Array

/** Browser/worker and modern Node runtimes supply raw DEFLATE without an extra JavaScript bundle. */
private[project] object ProjectInflater {
  def inflate(bytes: Array[Byte], expectedSize: Int)(using ExecutionContext): Future[Array[Byte]] = {
    require(expectedSize >= 0 && expectedSize <= ZipDirectory.MaxFileBytes)
    if js.typeOf(js.Dynamic.global.DecompressionStream) == "undefined" then
      Future.failed(ProjectError("This runtime does not provide DecompressionStream for compressed ZIP files."))
    else {
      val input = new Uint8Array(bytes.length)
      bytes.indices.foreach(index => input(index) = (bytes(index) & 255).toShort)
      val blob = js.Dynamic.newInstance(js.Dynamic.global.Blob)(js.Array(input.buffer))
      val decompressor = js.Dynamic.newInstance(js.Dynamic.global.DecompressionStream)("deflate-raw")
      val reader = blob.stream().pipeThrough(decompressor).getReader()
      def read(chunks: Vector[Array[Byte]], size: Int): Future[Array[Byte]] =
        reader.read().asInstanceOf[js.Promise[js.Dynamic]].toFuture.flatMap { result =>
          if result.done.asInstanceOf[Boolean] then Future.successful(Array.concat(chunks*))
          else {
            val chunk = result.value.asInstanceOf[Uint8Array]
            if chunk.length.toLong + size > expectedSize then Future.failed(ProjectError("ZIP entry expands beyond its declared size."))
            else read(chunks :+ Array.tabulate(chunk.length)(index => chunk(index).toByte), size + chunk.length)
          }
        }
      read(Vector.empty, 0).recoverWith { case error =>
        reader.cancel().asInstanceOf[js.Promise[js.Any]].toFuture.recover(_ => js.undefined)
          .flatMap(_ => Future.failed(error))
      }
    }
  }
}
