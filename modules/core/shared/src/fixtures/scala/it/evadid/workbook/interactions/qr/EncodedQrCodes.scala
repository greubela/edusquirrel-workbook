package it.evadid.workbook.interactions.qr

/** Codes that tests build from content known to fit. */
object EncodedQrCodes {
  extension (result: Either[QrCodeProblem, QrCode])
    /** The encoded code; a test whose content does not fit fails here. */
    def encoded: QrCode = result.fold(problem => throw AssertionError(s"The test's QR content cannot be encoded: $problem"), identity)
}
