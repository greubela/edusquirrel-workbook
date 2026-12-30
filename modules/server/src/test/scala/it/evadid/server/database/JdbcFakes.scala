package it.evadid.server.database

import it.evadid.core.datastructures.state.State
import java.lang.reflect.{InvocationHandler, Method, Proxy}
import java.sql.{ResultSet, ResultSetMetaData, SQLException}

/** Hand-written JDBC objects for specs that check what server code sends to a database and reads back. */
object JdbcFakes {

  /** The JDBC interface `api`, answering each call by method name and arguments (an empty array for none);
    * `toString` names the fake. */
  def fake[A](api: Class[A])(call: (String, Array[AnyRef]) => AnyRef): A =
    Proxy.newProxyInstance(api.getClassLoader, Array(api), new InvocationHandler {
      override def invoke(proxy: Any, method: Method, args: Array[AnyRef]): AnyRef =
        if method.getName == "toString" then s"fake ${api.getSimpleName}"
        else call(method.getName, Option(args).getOrElse(Array.empty[AnyRef]))
    }).asInstanceOf[A]

  /** One row: its columns' labels and values, in order. */
  type Row = Seq[(String, Any)]

  /** A forward-only result set over `rows`. Values are read by label or by 1-based position, as text
    * (`getString`, SQL NULL as `null`), `getLong`, `getInt` or `getBoolean`; `getMetaData` lists the first row's labels.
    * Reading before the first or after the last row fails as JDBC does and is counted in `readsOffRow`. */
  final class Rows(rows: Seq[Row]) {
    private val index = State(-1)
    val closes: State[Int] = State(0)
    val readsOffRow: State[Int] = State(0)

    private def value(column: AnyRef): Any = {
      val row = rows.lift(index.now()).getOrElse {
        readsOffRow.update(_ + 1)
        throw SQLException("Cursor is not on a row")
      }
      column match {
        case position: Integer => row(position - 1)._2
        case label => row.find(_._1 == label).getOrElse(throw AssertionError(s"No column $label"))._2
      }
    }

    private val labels = rows.headOption.toSeq.flatten.map(_._1)

    private val metadata = fake(classOf[ResultSetMetaData]) { (name, args) =>
      name match {
        case "getColumnCount" => Int.box(labels.size)
        case "getColumnLabel" => labels(args(0).asInstanceOf[Integer] - 1)
        case other => throw UnsupportedOperationException(other)
      }
    }

    val resultSet: ResultSet = fake(classOf[ResultSet]) { (name, args) =>
      name match {
        case "next" => Boolean.box(index.update(_ + 1).now() < rows.size)
        case "getString" => Option(value(args(0))).map(_.toString).orNull
        case "getLong" => Long.box(value(args(0)).asInstanceOf[Long])
        case "getInt" => Int.box(value(args(0)).asInstanceOf[Int])
        case "getBoolean" => Boolean.box(value(args(0)).asInstanceOf[Boolean])
        case "getMetaData" => metadata
        case "close" => closes.update(_ + 1); null
        case other => throw UnsupportedOperationException(other)
      }
    }
  }

  def rows(rows: Row*): Rows = Rows(rows)
}
