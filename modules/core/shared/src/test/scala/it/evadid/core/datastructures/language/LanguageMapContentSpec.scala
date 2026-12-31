package it.evadid.core.datastructures.language

import it.evadid.core.datastructures.file.CopyrightInfo
import it.evadid.core.datastructures.language.AppLanguage.{Java, JavaScript, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.core.datastructures.language.LanguageMapContent.{Code, Image, Text, TextFormat}
import it.evadid.core.util.error.SerializedException
import munit.FunSuite
import upickle.default.*

class LanguageMapContentSpec extends FunSuite {
  private def variants(json: String) = LanguageMapContent.readAuthored(ujson.read(json))

  private def authored(json: String) = variants(json).map(_.content)

  test("a string is plain text and an object names its format") {
    assertEquals(authored("\"Hi\""), Seq(Text("Hi", TextFormat.Plain)))
    assertEquals(authored("""{"markdown": "**Hi**"}"""), Seq(Text("**Hi**", TextFormat.Markdown)))
    assertEquals(authored("""{"Html": "<b>Hi</b>"}"""), Seq(Text("<b>Hi</b>", TextFormat.Html)))
    assertEquals(authored("""{"template": "_ of _"}"""), Seq(Text("_ of _", TextFormat.Template)))
  }

  test("an image names a URL or a workbook resource path, its copyright and optionally its caption") {
    val tower = Image("monks/tower.png", None, CopyrightInfo(CopyrightInfo.CC_LICENCE, CopyrightInfo.AiGenerated()))
    assertEquals(authored("""{"image": "monks/tower.png", "copyright": {"licence": "cc", "author": "ai"}}"""), Seq(tower))
    assertEquals(authored("""{"image": "a.svg", "caption": {"markdown": "*A*"}, "copyright": {"licence": "unknown", "author": "Ada"}}"""),
      Seq(Image("a.svg", Some(Text("*A*", TextFormat.Markdown)), CopyrightInfo(CopyrightInfo.UnknownLicence, CopyrightInfo.AuthorNameInfo("Ada")))))
    assert(!Image.isAbsolute("monks/tower.png"))
    assert(Image.isAbsolute("https://example.org/a.png") && Image.isAbsolute("data:image/png;base64,AA=="))
  }

  test("code holds one variant per programming language, as a string or as lines") {
    assertEquals(authored("""{"code": {"python": "print(1)", "Java": ["class A {", "}"]}}"""),
      Seq(Code(Python, "print(1)"), Code(Java, "class A {\n}")))
  }

  test("text per programming language names each variant's language, other for the languages it does not name") {
    assertEquals(variants("""{"byProgrammingLanguage": {"snap": "green flag", "other": {"markdown": "`main`"}}}"""),
      Seq(LanguageMap.Entry[ProgrammingLanguage](LanguageScope.Only(SnapLanguage), Text("green flag", TextFormat.Plain)),
        LanguageMap.Entry[ProgrammingLanguage](LanguageScope.AllLanguages, Text("`main`", TextFormat.Markdown))))
    assertEquals(variants("\"Hi\""), Seq(LanguageMap.Entry[ProgrammingLanguage](LanguageScope.AllLanguages, Text("Hi", TextFormat.Plain))))
    assertEquals(variants("""{"code": {"Java": "x"}}"""), Seq(LanguageMap.Entry[ProgrammingLanguage](LanguageScope.Only(Java), Code(Java, "x"))))
  }

  test("the variants of one key are written as they are read") {
    for json <- Seq("\"Hi\"", """{"code":{"Java":"x","Python":"y"}}""",
      """{"byProgrammingLanguage":{"Java":"j","Snap":{"markdown":"*s*"},"other":"o"}}""") do
      assertEquals(LanguageMapContent.writeAuthored(variants(json)), ujson.read(json))
  }

  test("malformed values explain what is expected") {
    def message(json: String) = intercept[SerializedException](authored(json)).getMessage

    assert(message("""{"markdown": "a", "html": "b"}""").contains("one key"))
    assert(message("""{"bold": "a"}""").contains("Unknown content kind 'bold'"))
    assert(message("""{"code": {"Klingon": "x"}}""").contains("Unknown programming language 'Klingon'"))
    assert(message("""{"code": {"Python": 3}}""").contains("string or an array of lines"))
    assert(message("""{"markdown": 3}""").contains("needs a string"))
    assert(message("""{"image": "", "copyright": {"licence": "cc", "author": "ai"}}""").contains("needs a URL or path"))
    assert(message("""{"image": "a.png"}""").contains("needs 'copyright'"))
    assert(message("""{"image": "a.png", "copyright": {"licence": "gpl", "author": "ai"}}""").contains("A copyright is"))
    assert(message("""{"image": "a.png", "copyright": {"licence": "cc", "author": "ai", "source": "javascript:alert(1)"}}""").contains("A copyright is"))
    assert(message("""{"image": "a.png", "alt": "x", "copyright": {"licence": "cc", "author": "ai"}}""").contains("not 'alt'"))
    assert(message("3").contains("string or an object"))
    assert(message("""{"byProgrammingLanguage": {"Klingon": "x"}}""").contains("Unknown programming language 'Klingon'"))
    assert(message("""{"byProgrammingLanguage": "x"}""").contains("needs an object"))
    assert(message("""{"byProgrammingLanguage": {"Java": {"code": {"Java": "x"}}}}""").contains("text or an image"))
    assert(message("""{"byProgrammingLanguage": {"Java": {"byProgrammingLanguage": {"Java": "x"}}}}""").contains("text or an image"))
  }

  test("templates fill each run of underscores in order") {
    val template = Text("Saved __ of _ (_)", TextFormat.Template)
    assertEquals(template.filledIn(Seq("2", "5", "ok")), "Saved 2 of 5 (ok)")
    assertEquals(template.filledIn(Seq("2")), "Saved 2 of [?] ([?])")
    assertEquals(Text("snake_case", TextFormat.Plain).filledIn(Seq("x")), "snake_case")
  }

  test("contents are saved in the authored vocabulary") {
    for content <- Seq(Text("plain", TextFormat.Plain), Text("_", TextFormat.Template), Text("*", TextFormat.Markdown),
      Text("<p>", TextFormat.Html), Code(JavaScript, "let a = 1;"), Image("a.png", None, CopyrightInfo.unknownCopyrightInfo),
      Image("a.png", Some(Text("*A*", TextFormat.Markdown)), CopyrightInfo(CopyrightInfo.CC_BY_SA_3, CopyrightInfo.AuthorNameInfo("Ada"), Some("https://example.org/a")))) do
      assertEquals(read[LanguageMapContent](write[LanguageMapContent](content)), content)
    assertEquals(write[LanguageMapContent](Code(Java, "x")), """{"code":{"Java":"x"}}""")
    intercept[Exception](read[LanguageMapContent]("""{"code": {"Java": "x", "Python": "y"}}"""))
  }

  test("a template fills its places in order, marks a missing value and leaves other texts as they are") {
    val template = Text("_ of __ done", TextFormat.Template)
    assertEquals(LanguageMapContent.places(template.text), 2)
    assertEquals(template.filledIn(Seq("3", "5")), "3 of 5 done")
    assertEquals(template.filledIn(Seq("3")), "3 of [?] done")
    assertEquals(Text("snake_case", TextFormat.Plain).filledIn(Seq("x")), "snake_case")
  }
}
