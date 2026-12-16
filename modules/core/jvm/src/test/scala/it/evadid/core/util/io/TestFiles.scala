package it.evadid.core.util.io

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

/** Files tests read and write, by paths relative to the repository root (where sbt runs tests), on the JVM. */
object TestFiles {
  def read(path: String): String = Files.readString(Path.of(path), UTF_8)

  def exists(path: String): Boolean = Files.exists(Path.of(path))

  def write(path: String, text: String): Unit = Files.writeString(Path.of(path), text, UTF_8)

  def environment(name: String): Option[String] = sys.env.get(name)
}
