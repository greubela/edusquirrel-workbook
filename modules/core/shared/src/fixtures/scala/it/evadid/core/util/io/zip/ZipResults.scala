package it.evadid.core.util.io.zip

/** Archives that tests write or read from files known to be valid. */
object ZipResults {
  extension [A](result: Either[ZipArchiveError, A])
    /** The archive or its entries; a test whose files are not valid fails here. */
    def orFail: A = result.fold(error => throw AssertionError(s"The test's archive is not valid: ${error.message}"), identity)
}
