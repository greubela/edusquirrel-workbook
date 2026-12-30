package it.evadid.server.share

import it.evadid.server.database.SqlStatements
import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.session.share.WorkbookShare
import it.evadid.workbook.session.user.{User, UserId}
import it.evadid.core.util.logging.Logger

import java.sql.{Connection, ResultSet}
import java.time.Instant

/** Reads and writes [[WorkbookShare]]s (table `workbookShare`) on one caller-owned connection, with the names and
  * addresses of both accounts as stored now.
  */
final class WorkbookShareRows(connection: Connection, logger: Logger) {

  import WorkbookShareRows.*

  private val statements = SqlStatements(connection, logger)

  /** Stores the share unless it exists; either way answers it as stored. */
  def insert(workbookId: WorkbookId, student: UserId, teacher: UserId, since: Instant): Option[WorkbookShare] = {
    statements.updateUnlessDuplicate(insertSql, student.text, teacher.text, workbookId.text, since)
    statements.query(selectOne, student.text, teacher.text, workbookId.text)(read).headOption
  }

  def ofStudent(student: UserId): Seq[WorkbookShare] = statements.query(selectOfStudent, student.text)(read)

  def ofTeacher(teacher: UserId, workbookId: WorkbookId): Seq[WorkbookShare] =
    statements.query(selectOfTeacher, teacher.text, workbookId.text)(read)

  /** Removes the share; answers whether it existed. */
  def delete(workbookId: WorkbookId, student: UserId, teacher: UserId): Boolean =
    statements.update(deleteSql, student.text, teacher.text, workbookId.text) > 0

  private def read(row: ResultSet): WorkbookShare = WorkbookShare(WorkbookId(row.getString("workbookId")),
    User(row.getString("studentName"), UserId(row.getString("studentId")), row.getString("studentMail")),
    User(row.getString("teacherName"), UserId(row.getString("teacherId")), row.getString("teacherMail")),
    SqlStatements.instant(row.getString("since")))
}

object WorkbookShareRows {
  private val insertSql = "INSERT INTO `workbookShare` (`studentId`, `teacherId`, `workbookId`, `since`) VALUES (?, ?, ?, ?)"
  private val select =
    """SELECT s.`workbookId`, s.`since`, s.`studentId`, st.`name` AS studentName, st.`mail` AS studentMail,
      |       s.`teacherId`, t.`name` AS teacherName, t.`mail` AS teacherMail
      |FROM `workbookShare` s
      |JOIN `user` st ON st.`id` = s.`studentId`
      |JOIN `user` t ON t.`id` = s.`teacherId`""".stripMargin
  private val selectOne = s"$select WHERE s.`studentId` = ? AND s.`teacherId` = ? AND s.`workbookId` = ?"
  private val selectOfStudent = s"$select WHERE s.`studentId` = ? ORDER BY s.`workbookId`, t.`name`"
  private val selectOfTeacher = s"$select WHERE s.`teacherId` = ? AND s.`workbookId` = ? ORDER BY st.`name`, s.`studentId`"
  private val deleteSql = "DELETE FROM `workbookShare` WHERE `studentId` = ? AND `teacherId` = ? AND `workbookId` = ?"
}
