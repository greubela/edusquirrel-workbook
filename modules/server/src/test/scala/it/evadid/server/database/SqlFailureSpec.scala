package it.evadid.server.database

import it.evadid.core.util.logging.BasicLogger
import java.sql.SQLException
import munit.FunSuite

class SqlFailureSpec extends FunSuite {
  List("08001" -> SqlFailureKind.Connection, "28000" -> SqlFailureKind.Credentials, "23000" -> SqlFailureKind.Constraint,
    "22001" -> SqlFailureKind.ValueOutOfRange, "40001" -> SqlFailureKind.Conflict, "42000" -> SqlFailureKind.Query,
    "HY000" -> SqlFailureKind.Other).foreach { (state, kind) =>
    test(s"SQLState $state is a failure of kind $kind that keeps state and code but no vendor data") {
      val error = intercept[SqlFailureException] {
        SqlFailure("reading account", BasicLogger()) {
          throw SQLException("private bound value", state, 17)
        }
      }
      assertEquals((error.operation, error.kind, error.getSQLState, error.getErrorCode), ("reading account", kind, state, 17))
      assert(!error.getMessage.contains("private bound value"))
      assertEquals(error.getCause, null)
    }
  }

  test("nested SQL boundaries keep the most specific operation") {
    val logger = BasicLogger()
    val error = intercept[SqlFailureException] {
      SqlFailure("account request", logger) {
        SqlFailure("reading user table", logger) {
          throw SQLException("private", "42000", 17)
        }
      }
    }
    assertEquals(error.operation, "reading user table")
  }
}
