package it.evadid.workbook.interactions.qr

import it.evadid.distribution.command.ExecutionCommandFactory
import upickle.default.*

/** The worker job that calculates a QR code off the page thread. */
object QrCommands {
  case class CalculateQrCodeRequest(text: String, errorCorrection: QrErrorCorrection = QrErrorCorrection.M,
      version: Option[Int] = None, mask: Option[Int] = None) derives ReadWriter

  case class CalculateQrCodeResult(code: QrCode, modules: Vector[Vector[Boolean]]) derives ReadWriter

  lazy val calculateQrCode = ExecutionCommandFactory[CalculateQrCodeRequest, CalculateQrCodeResult]("worker.calculateQrCode")
}
