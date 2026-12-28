package it.evadid.server.events.submission

import it.evadid.distribution.command.ExecutionCommand
import it.evadid.workbook.session.MailCommands.{SendMailRequest, SendMailResponse}
import it.evadid.workbook.session.SubmissionCommands.{SubmitSessionEvent, SubmitSessionResponse, submitSessionCommand}
import it.evadid.server.commands.CommandLogWriter
import it.evadid.server.events.mail.MailSender
import it.evadid.core.util.logging.BasicLogger
import it.evadid.core.util.time.InfoUtil
import it.evadid.workbook.abstractions.InteractionFormat.{ChoiceInteractionFormat, TextInteractionFormat}
import it.evadid.workbook.abstractions.grading.Verdict
import it.evadid.workbook.reports.GradingSummary
import it.evadid.workbook.session.SessionData
import jakarta.mail.Session
import jakarta.mail.internet.MimeMultipart
import munit.FunSuite
import upickle.default.*

import java.net.InetAddress
import java.nio.charset.StandardCharsets.UTF_8
import java.io.ByteArrayInputStream
import java.util.Properties
import java.util.zip.ZipInputStream
import java.time.{Duration, Instant, LocalDateTime, ZoneOffset}
import scala.util.Using
import it.evadid.server.ManualClock

class SessionSubmissionSpec extends FunSuite {

  import SubmissionFixtures.*

  private val address = InetAddress.getByName("2001:db8::7")
  private val receivedAt = LocalDateTime.of(2026, 11, 27, 10, 16).toInstant(ZoneOffset.UTC)

  /** The single entry of attachment `index`: its name and text. */
  private def unzipped(request: SendMailRequest, index: Int): (String, String) =
    Using.resource(ZipInputStream(ByteArrayInputStream(request.attachments(index).data))) { zip =>
      val entry = zip.getNextEntry
      val content = String(zip.readAllBytes(), UTF_8)
      assertEquals(zip.getNextEntry, null, "one file per attachment")
      entry.getName -> content
    }

  private def attachmentText(request: SendMailRequest, index: Int): String = unzipped(request, index)._2

  private val receivedName = InfoUtil.datetimeFormattedForFilenames(receivedAt)
  private val baseName = s"${receivedName}_WorkbookSubmitted_Aenne_Student"
  private val archiveRecipient = "archive@example.invalid"

  private def unlimited = RateLimit[SessionSubmission.Sender](Duration.ofMinutes(1), _ => Int.MaxValue)

  /** Runs a submission against recorded mail delivery; `deliver` decides each mail's outcome. */
  private def submitted(session: SessionData, deliver: SendMailRequest => SendMailResponse = _ => SendMailResponse(None, sent = true),
      submission: SessionSubmission = SessionSubmission(archiveRecipient, MailSender(None), unlimited))
  : (SubmitSessionResponse, Seq[SendMailRequest], BasicLogger) = {
    val logger = BasicLogger()
    val sent = Seq.newBuilder[SendMailRequest]
    val response = submission.submit(SubmitSessionEvent(session), address, receivedAt, logger,
      request => {
        sent += request;
        deliver(request)
      })
    (response, sent.result(), logger)
  }

  test("the summary lists each answered interaction of the session's workbook, in order, with its latest answer") {
    val summary = SimpleSubmission.from(session(), address, BasicLogger())
    assertEquals(summary.workbook, workbook.asRef)
    assertEquals(summary.submittingUser, SubmittingUser(student.name, student.mail, address))
    assertEquals(summary.submittedInteractions.map(_.interaction), Seq(essay.asRef, quiz.asRef), "DEFAULT answers and foreign histories are left out")
    assertEquals((summary.interactionCount, summary.missingCount, summary.gradedInteractionCount, summary.correctCount), (3, 1, 1, 1))
    val Seq(text, choice) = summary.submittedInteractions
    assertEquals(text.format, TextInteractionFormat)
    assertEquals(text.lastStateSerialized, write("final answer"))
    assertEquals(text.gradingStatus, None, "a text interaction has no graders")
    assertEquals(choice.format, ChoiceInteractionFormat)
    assertEquals(ChoiceInteractionFormat.stateSerializer.deserialize(choice.lastStateSerialized), quizAnswer)
    assertEquals(choice.gradingStatus, Some(GradingSummary.Status.Assessed(GradingSummary.Level.Correct)))
    assertEquals(read[SimpleSubmission](write(summary)), summary)
  }

  test("an unreadable history is reported and left out without hiding the others") {
    val logger = BasicLogger()
    val summary = SimpleSubmission.from(sessionWithUnreadableEssay, address, logger)
    assertEquals(summary.submittedInteractions.map(_.interaction), Seq(quiz.asRef))
    assert(logger.getOut().contains("essay"), logger.getOut())
    val content = SessionSubmission.confirmationMail(student.mail, summary, receivedAt).content
    assert(content.contains("(2 fehlen)") && content.contains("(2 missing)"), "the unreadable answer counts as missing:\n" + content)
  }

  test("the archive receives the full credential-free session and the learner receives the summary") {
    val (response, mails, _) = submitted(session())
    assertEquals(response, SubmitSessionResponse(submittedInteractions = 2, confirmationSent = true))
    val Seq(archive, confirmation) = mails
    assertEquals(archive.recipientMail, archiveRecipient)
    assertEquals(archive.attachments.map(_.description.filenameWithExtension), Seq(s"$baseName.eva.zip", s"$baseName-summary.json.zip"))
    assertEquals(archive.attachments.indices.map(unzipped(archive, _)._1), Seq(s"$baseName.eva", s"$baseName-summary.json"))
    assert(archive.attachments.head.data.length * 3 < attachmentText(archive, 0).length, "the session is compressed")
    assertEquals(read[SessionData](attachmentText(archive, 0)), session().withoutCredentials)
    assertEquals(confirmation.recipientMail, student.mail)
    assertEquals(confirmation.attachments.map(_.description.filenameWithExtension), Seq(s"$baseName-summary.json.zip"))
    assertEquals(read[SimpleSubmission](attachmentText(confirmation, 0)), SimpleSubmission.from(session(), address, BasicLogger()))
    assert(confirmation.content.contains(student.name) && confirmation.content.contains(workbook.workbookId.text))
    assert(confirmation.content.contains("(1 fehlt)") && confirmation.content.contains("(1 missing)"), confirmation.content)
    assert(archive.content.contains("2 von 3"), archive.content)
    mails.foreach { mail =>
      val text = mail.content + mail.attachments.indices.map(attachmentText(mail, _)).mkString
      assert(!text.contains("private-"), s"credentials leaked to ${mail.recipientMail}")
    }
  }

  test("attachment names carry the time of receipt and a file-name-safe submitter name") {
    def named(name: String) = SessionSubmission.attachmentBaseName(
      SimpleSubmission.from(session().copy(userInfo = student.copy(name = name)), address, BasicLogger()), receivedAt)

    assertEquals(named("Änne Student"), baseName)
    assertEquals(named("../../etc/passwd\nX"), s"${receivedName}_WorkbookSubmitted_etc_passwd_X")
    assertEquals(named("  "), s"${receivedName}_WorkbookSubmitted_project")
  }

  test("both mails compose as UTF-8 MIME messages with ZIP attachments") {
    val (_, mails, _) = submitted(session())
    mails.foreach { request =>
      val message = MailSender.mailMessage(Session.getInstance(Properties()), "sender@example.invalid", request)
      message.saveChanges()
      val parts = message.getContent.asInstanceOf[MimeMultipart]
      assertEquals(parts.getCount, request.attachments.size + 1)
      (1 until parts.getCount).foreach(index => assert(parts.getBodyPart(index).getContentType.startsWith("application/zip")))
    }
  }

  test("only one plain learner address receives a confirmation; the archive copy is still delivered") {
    Seq("student@example.org, victim@example.org", "Student <student@example.org>", "not an address", "").foreach { mail =>
      val (response, mails, logger) = submitted(session(mail))
      assertEquals(mails.map(_.recipientMail), Seq(archiveRecipient), mail)
      assert(!response.confirmationSent)
      assert(logger.getOut().contains("no confirmation"), logger.getOut())
    }
  }

  test("a failed archive delivery fails the submission before any confirmation; a failed confirmation is reported") {
    val failedArchive = intercept[IllegalStateException](submitted(session(), request =>
      if request.recipientMail == archiveRecipient then throw IllegalStateException("smtp down")
      else SendMailResponse(None, sent = true)))
    assertEquals(failedArchive.getMessage, "smtp down")
    intercept[IllegalArgumentException](submitted(session(), _ => SendMailResponse(None, sent = false)))
    val (response, mails, logger) = submitted(session(), request =>
      if request.recipientMail == student.mail then throw IllegalStateException("mailbox full") else SendMailResponse(None, sent = true))
    assertEquals(mails.size, 2)
    assertEquals(response, SubmitSessionResponse(2, confirmationSent = false))
    assert(logger.getOut().contains("confirmation"), logger.getOut())
  }

  test("the submission log stores the session without credentials and the diagnostic payload omits its contents") {
    val command = ExecutionCommand(submitSessionCommand.name, writeJs(SubmitSessionEvent(session())))
    val logged = CommandLogWriter.submittedSessionForLog(command)
    assertEquals(read[SessionData](logged), session().withoutCredentials)
    assert(!logged.contains("private-"))
    val diagnostic = CommandLogWriter.payloadForLog(command)
    Seq(student.name, student.mail, "final answer", "private-").foreach(secret => assert(!diagnostic.contains(secret), secret))
    intercept[Exception](CommandLogWriter.submittedSessionForLog(ExecutionCommand(submitSessionCommand.name, ujson.Obj())))
  }

  test("each mail address submits once per minute; one request address may submit for a whole class") {
    val clock = ManualClock(Instant.parse("2026-11-27T10:16:00Z"))
    val limit = SessionSubmission.submissionLimit(clock)
    val submission = SessionSubmission(archiveRecipient, MailSender(None), limit)
    assertEquals(submitted(session(), submission = submission)._2.size, 2)
    val repeated = intercept[IllegalArgumentException](submitted(session("STUDENT@example.org "), _ => fail("no mail may be sent"), submission))
    assert(repeated.getMessage.contains("once per minute"))
    (1 until 40).foreach(index => submitted(session(s"student$index@example.org"), submission = submission))
    intercept[IllegalArgumentException](submitted(session("another@example.org"), _ => fail("no mail may be sent"), submission))
    clock.advanceSeconds(61)
    assertEquals(submitted(session(), submission = submission)._1.submittedInteractions, 2)
  }
}
