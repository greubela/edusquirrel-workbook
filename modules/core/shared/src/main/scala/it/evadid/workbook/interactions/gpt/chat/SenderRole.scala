package it.evadid.workbook.interactions.gpt.chat

import upickle.default.*
import upickle.implicits.key

sealed trait SenderRole(val llmName: String, val showName: String) derives ReadWriter {

}

object SenderRole {

  @key("USER")
  case object USER extends SenderRole("user", "student")

  @key("TEACHER")
  case object TEACHER extends SenderRole("user", "teacher")

  @key("AGENT")
  case object AGENT extends SenderRole("assistant", "aihelper")

  @key("SYSTEM")
  case object SYSTEM extends SenderRole("user", "system")

  val allRoles: List[SenderRole] = List(USER, TEACHER, AGENT, SYSTEM)
}