package it.evadid.core.datastructures.language

import it.evadid.core.datastructures.language.AppLanguage.*
import munit.FunSuite
import upickle.default.*

class AppLanguageCodecSpec extends FunSuite {
  test("languages are saved by name and read back as their kind") {
    assertEquals(write[AppLanguage](Cpp), "\"C++\"")
    assertEquals(read[ProgrammingLanguage](write[ProgrammingLanguage](Cpp)), Cpp)
    assertEquals(read[HumanLanguage](write[HumanLanguage](German)), German)
  }

  test("a saved language of another kind is rejected") {
    intercept[Exception](read[ProgrammingLanguage](write[AppLanguage](German)))
    intercept[Exception](read[HumanLanguage](write[AppLanguage](Cpp)))
  }
}
