package it.evadid.server.database.history

import java.io.BufferedReader
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import scala.util.Using

/** The rows of a MySQL data dump as HeidiSQL writes it, read line by line: each statement `REPLACE INTO `table` (`a`,
  * `b`) VALUES` (or `INSERT INTO`) on its own line, followed by one row per line, `(1, 'text', NULL),`, the last one
  * ending in `;`. Strings use MySQL's escapes; numbers and `NULL` are bare. Other lines (comments, settings) are skipped.
  */
object MysqlDump {
  /** A row of `table`: its columns' values in the statement's column order, `None` for `NULL`, numbers as written. */
  final case class Row(table: String, columns: Vector[String], values: Vector[Option[String]]) {
    require(columns.size == values.size, s"A row of $table has ${values.size} values for ${columns.size} columns")
    def apply(column: String): Option[String] = values(columns.indexOf(column) match {
      case -1 => throw IllegalArgumentException(s"$table has no column $column")
      case index => index
    })
    def text(column: String): String = apply(column).getOrElse(throw IllegalArgumentException(s"$table.$column is NULL"))
  }

  private val Statement = """(?:REPLACE|INSERT) INTO `([^`]+)` \((.*)\) VALUES""".r

  /** Folds `step` over the rows of the dump at `path`, reading it once. */
  def foldRows[A](path: Path, initial: A)(step: (A, Row) => A): A =
    Using.resource(Files.newBufferedReader(path, StandardCharsets.UTF_8))(reader => rows(reader).foldLeft(initial)(step))

  /** The rows of the statements read from `reader`. */
  def rows(reader: BufferedReader): Iterator[Row] =
    Iterator.continually(reader.readLine()).takeWhile(_ != null).scanLeft(Option.empty[(String, Vector[String])] -> Option.empty[Row]) {
      case ((statement, _), Statement(table, columns)) =>
        Some(table -> columns.split(",").toVector.map(_.trim.stripPrefix("`").stripSuffix("`"))) -> None
      case ((Some((table, columns)), _), line) if line.startsWith("\t(") || line.startsWith("(") =>
        Some(table -> columns) -> Some(Row(table, columns, values(line.trim)))
      case ((statement, _), _) => statement -> None
    }.flatMap(_._2)

  /** The values of one row line, `(1, 'a\'b', NULL)` with an optional trailing `,` or `;`. */
  def values(line: String): Vector[Option[String]] = {
    require(line.startsWith("("), "A row starts with (")
    // Returns the values read from `from` up to the closing parenthesis.
    @annotation.tailrec
    def from(at: Int, done: Vector[Option[String]]): Vector[Option[String]] = line.charAt(at) match {
      case ')' => done
      case ',' | ' ' => from(at + 1, done)
      case '\'' =>
        val (text, next) = quoted(at + 1, Vector.empty)
        from(next, done :+ Some(text))
      case _ =>
        val end = line.indexWhere(c => c == ',' || c == ')', at)
        val bare = line.substring(at, end).trim
        from(end, done :+ Option.when(bare != "NULL")(bare))
    }
    // The text of a quoted string continuing at `at` after `pieces`, and the index after its closing quote.
    @annotation.tailrec
    def quoted(at: Int, pieces: Vector[String]): (String, Int) = {
      val quote = line.indexOf('\'', at)
      val escape = line.indexOf('\\', at)
      require(quote >= 0, "A string is not closed")
      if escape >= 0 && escape < quote then quoted(escape + 2, pieces :+ line.substring(at, escape) :+ unescaped(line.charAt(escape + 1)))
      else if quote + 1 < line.length && line.charAt(quote + 1) == '\'' then quoted(quote + 2, pieces :+ line.substring(at, quote + 1))
      else (pieces :+ line.substring(at, quote)).mkString -> (quote + 1)
    }
    from(1, Vector.empty)
  }

  private def unescaped(escaped: Char): String = escaped match {
    case '0' => "\u0000"
    case 'b' => "\b"
    case 'n' => "\n"
    case 'r' => "\r"
    case 't' => "\t"
    case 'Z' => "\u001a"
    // In patterns only; elsewhere MySQL keeps the backslash.
    case '%' => "\\%"
    case '_' => "\\_"
    case other => other.toString
  }
}
