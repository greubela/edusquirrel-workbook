package it.evadid.vm.code.defining

import it.evadid.vm.code.defining.LibraryFile.Origin
import upickle.default.ReadWriter
import upickle.implicits.key

/** One file of a library in one language: the class or module `name` with its source `text`, which says what the library
  * offers there. Where the language has it already, the text holds only the headers. `parts` are the files it is written
  * with: a download takes them along ([[withParts]]), a program does not name them.
  */
final case class LibraryFile(name: String, text: String, origin: Origin, parts: Seq[LibraryFile] = Nil) derives ReadWriter {
  /** This file and those it is written with. */
  def withParts: Seq[LibraryFile] = this +: parts.flatMap(_.withParts)
}

object LibraryFile {
  /** How a program comes by the file's names. */
  enum Origin derives ReadWriter {
    /** Every program has them (Java's `Math`, Python's built-in functions). */
    @key("always") case Always
    /** The language has the file, and a program imports it (Python's `math`). */
    @key("imported") case Imported
    /** A program that uses it takes the file along, and imports it where the language imports its own files. */
    @key("delivered") case Delivered
  }
}
