package it.evadid.server.sqlEditor

class SqlEditorExecutionSpec extends munit.FunSuite {
  test("SQL execution requires an exact allow-listed database name") {
    assert(SqlEditorExecution.allowedDatabase("school", Set("school")))
    assert(!SqlEditorExecution.allowedDatabase("accounts", Set("school")))
    assert(!SqlEditorExecution.allowedDatabase("school", Set.empty))
    assert(!SqlEditorExecution.allowedDatabase("school?allowMultiQueries=true", Set("school?allowMultiQueries=true")))
    assert(!SqlEditorExecution.allowedDatabase("../school", Set("../school")))
  }
}

class SqlEditorResultSpec extends munit.FunSuite {

  import it.evadid.core.datastructures.state.State
  import it.evadid.server.database.JdbcFakes.{Rows, fake, rows}
  import java.sql.Statement

  /** A statement whose first result is `result`, followed by an update of `updated` rows when given. */
  private def statement(result: Rows, updated: Option[Int] = None): Statement = {
    val moreResults = State(0)
    fake(classOf[Statement]) { (name, _) =>
      name match {
        case "getResultSet" => result.resultSet
        case "getMoreResults" => moreResults.update(_ + 1); Boolean.box(false)
        case "getUpdateCount" => Int.box(updated.filter(_ => moreResults.now() == 1).getOrElse(-1))
        case other => throw UnsupportedOperationException(other)
      }
    }
  }

  test("results include duplicate labels, SQL NULL, update counts and closed result sets") {
    val result = rows(Seq("value" -> null, "value" -> "NULL"), Seq("value" -> "1", "value" -> "two"))
    val results = SqlEditorExecution.collectResults(statement(result, Some(3)), true)
    assertEquals(results.head.columns, List("value", "value"))
    assertEquals(results.head.rows, List(List(None, Some("NULL")), List(Some("1"), Some("two"))))
    assertEquals(results(1).affectedRows, Some(3))
    assert(!results.head.truncated)
    assertEquals(result.closes.now(), 1)
  }

  test("large query results are bounded and marked as truncated") {
    val results = SqlEditorExecution.collectResults(statement(Rows((1 to 501).map(row => Seq("id" -> row.toString)))), true)
    assertEquals(results.head.rows.size, 500)
    assert(results.head.truncated)
  }
}
