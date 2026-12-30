package it.evadid.server.account

import it.evadid.workbook.session.user.{User, UserId}
import it.evadid.server.database.JdbcFakes.{fake, rows}
import it.evadid.server.database.SqlStatements
import it.evadid.core.util.logging.BasicLogger
import munit.FunSuite

import java.sql.{Connection, PreparedStatement, ResultSet}
import java.time.Instant

class AccountRowsSpec extends FunSuite {

  List("2026-10-13T01:40:00.000000000Z", "2026-10-13T01:40:00.123456789Z").foreach { value =>
    test(s"token expiry accepts $value") {
      assertEquals(SqlStatements.instant(value), Instant.parse(value))
    }
  }

  test("unsupported expiry formats are rejected rather than interpreted as legacy data") {
    List("not a timestamp", "2026-10-13T01:40:00", "2026-10-13T01:40:00Z", "2026-10-13 01:40:00.123456", "2026-10-13T01:40:00.123456Z").foreach(value =>
      intercept[RuntimeException](SqlStatements.instant(value)))
  }

  /** A connection whose prepared statements answer every query with `result`. */
  private def answering(result: ResultSet): Connection = {
    val statement = fake(classOf[PreparedStatement]) { (method, _) =>
      if method == "executeQuery" then result else null
    }
    fake(classOf[Connection]) { (method, _) =>
      if method == "prepareStatement" then statement else null
    }
  }

  for ((code, expiry) <- List("secret" -> "2026-10-13T01:40:00.123456000Z", "" -> "2026-10-13T01:40:00.123456000Z",
    "secret" -> "invalid expiry", "secret" -> "2026-10-13T01:40:00", "secret" -> null)) {
    test(s"stored token with blank code=${code.isEmpty} and expiry=$expiry is read or safely discarded") {
      val result = rows(Seq("userId" -> "user-1", "token" -> code, "tokenExpires" -> expiry)).resultSet
      val token = AccountRows(answering(result), BasicLogger()).getTokenFromDb(UserId("user-1"))
      if code.nonEmpty && expiry == "2026-10-13T01:40:00.123456000Z" then {
        assertEquals(token.map(_.token), Some("secret"))
        assertEquals(token.map(_.expires), Some(Instant.parse("2026-10-13T01:40:00.123456Z")))
      } else assertEquals(token, None)
    }
  }

  test("invalid account preferences cannot prevent identity lookup and JDBC reads begin on the first row") {
    import it.evadid.workbook.session.user.UserConfig
    val configured = UserConfig(Nil, isOnlineAccount = true)
    List(upickle.default.write(configured) -> configured, "invalid settings" -> UserConfig.defaults(isLocalAccount = false))
      .foreach { (stored, expected) =>
        val result = rows(Seq("id" -> "one", "name" -> "First", "mail" -> "first@example.org", "config" -> stored,
          "mailVerified" -> true, "teacherVerified" -> false))
        val account = AccountRows(answering(result.resultSet), BasicLogger()).findUserWithMail("First@Example.org ")
        assertEquals(account.map(_.user.id), Some(UserId("one")))
        assertEquals(account.map(_.config), Some(expected))
        assertEquals(account.map(a => (a.mailVerified, a.teacherVerified)), Some((true, false)))
        assertEquals(result.readsOffRow.now(), 0)
      }
  }

  test("mail addresses are stored and looked up trimmed and in lower case") {
    assertEquals(User.normalizedMail(" Alice@Example.Invalid "), "alice@example.invalid")
  }
}
