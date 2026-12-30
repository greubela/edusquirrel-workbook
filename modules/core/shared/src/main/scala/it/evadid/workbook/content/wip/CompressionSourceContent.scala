package it.evadid.workbook.content.wip

/** The chapters of the compression workbook: its texts by their dotted key (see
  * [[CompressionText.sourceKey]]), its activities and answers. */
object CompressionSourceContent {
  case class Node(kind: String, id: String, value: String = "", extra: String = "")

  case class Block(title: String, nodes: Seq[Node])

  case class Section(id: String, title: String, blocks: Seq[Block])

  val sections: Seq[Section] = List(
    Section("intro", "intro.heading", List(
      Block("intro.heading", List(
        Node("text", "source-text-1", "intro.scenario", ""),
        Node("ethics", "answer-intro-ethics", "", ""))),
      Block("intro.heading", List(
        Node("text", "source-text-5", "intro.technicalQuestion", ""),
        Node("answer", "answer-intro", "", ""))))),
    Section("section0", "section0.heading", List(
      Block("section0.heading", List(
        Node("text", "source-text-7", "section0.sectionOpener", ""))),
      Block("section0.heading", List(
        Node("text", "source-text-8", "section0.snowdenIntro", ""),
        Node("details", "source-text-9", "section0.articleSummary", "section0.article.p1"),
        Node("details", "source-text-15", "section0.quoteSummary", "section0.article.p4"))),
      Block("section0.heading", List(
        Node("text", "source-text-17", "section0.bridgeGoal", ""))),
      Block("section0.task1.title", List(
        Node("text", "source-text-18", "section0.task1.title", "p"),
        Node("text", "source-text-19", "section0.taskText", ""),
        Node("widget", "calculator-video", "", ""),
        Node("text", "source-text-20", "section0.ratesTitle", ""))),
      Block("section0.task2.title", List(
        Node("text", "source-text-27", "section0.task2.title", "p"),
        Node("text", "source-text-28", "section0.photoTaskText", ""),
        Node("widget", "calculator-photo", "", ""),
        Node("text", "source-text-29", "section0.photoRatesTitle", ""))),
      Block("section0.task3.title", List(
        Node("text", "source-text-33", "section0.task3.title", "p"),
        Node("text", "source-text-34", "section0.snowdenContrast", ""),
        Node("hint", "hint-section0-reflection", "section0.reflectionHint", ""),
        Node("answer", "answer-section0-reflection", "", ""))))),
    Section("lossless", "lossless.heading", List(
      Block("lossless.heading", List(
        Node("text", "source-text-36", "lossless.sectionOpener", ""))),
      Block("lossless.heading", List(
        Node("text", "source-text-37", "lossless.einstiegPattern", ""))),
      Block("lossless.task1.title", List(
        Node("text", "source-text-38", "lossless.task1.title", "p"),
        Node("text", "source-text-39", "lossless.task1.question", ""),
        Node("hint", "hint-s1-1", "lossless.task1.hint", ""),
        Node("answer", "answer-s1-1", "", ""))),
      Block("lossless.heading", List(
        Node("text", "source-text-40", "lossless.afterTask1", ""))),
      Block("lossless.task2.title", List(
        Node("text", "source-text-41", "lossless.task2.title", "p"),
        Node("text", "source-text-42", "lossless.task2.intro", ""),
        Node("widget", "widget-s1-rle", "", ""),
        Node("text", "source-text-48", "lossless.task2.a.text", ""),
        Node("answer", "answer-s1-2a", "", ""),
        Node("text", "source-text-49", "lossless.task2.b.text", ""),
        Node("answer", "answer-s1-2b", "lossless.task2.b.skeleton", "lossless.task2.b.solution"))),
      Block("lossless.task3.title", List(
        Node("text", "source-text-50", "lossless.task3.title", "p"),
        Node("text", "source-text-51", "lossless.task3.intro", ""),
        Node("widget", "widget-s1-rle-text", "", ""),
        Node("text", "source-text-52", "lossless.task3.a.text", ""),
        Node("answer", "answer-s1-3a", "", ""),
        Node("text", "source-text-53", "lossless.task3.b.text", ""),
        Node("answer", "answer-s1-3b", "", ""),
        Node("text", "source-text-54", "lossless.task3.dictFraming", ""),
        Node("widget", "widget-s1-dict", "", ""),
        Node("text", "source-text-55", "lossless.task3.c.text", ""),
        Node("answer", "answer-s1-3c", "lossless.task3.c.skeleton", "lossless.task3.c.solution"))),
      Block("lossless.task4.title", List(
        Node("text", "source-text-56", "lossless.task4.title", "p"),
        Node("text", "source-text-57", "lossless.task4.intro", ""),
        Node("columns", "encryption-columns", "lossless.task4.plain:plainTextLabel|lossless.task4.cipher:cipherTextLabel", "encryptionAesLabel"),
        Node("text", "source-text-57-question", "lossless.task4.question", ""),
        Node("answer", "answer-s1-4a", "", ""))),
      Block("lossless.closing.title", List(
        Node("text", "source-text-61", "lossless.closing.title", "p"),
        Node("text", "source-text-62", "lossless.closing.intro", ""),
        Node("widget", "widget-s1-efficiency", "", ""))))),
    Section("lossless-optional", "losslessOptional.heading", List(
      Block("losslessOptional.task1.title", List(
        Node("text", "source-text-64", "losslessOptional.task1.title", "p"),
        Node("text", "source-text-65", "losslessOptional.task1.intro", ""),
        Node("answer", "answer-s1opt-1a", "", ""),
        Node("text", "source-text-67", "losslessOptional.task1.b.text", ""),
        Node("answer", "answer-s1opt-1b", "", ""),
        Node("hint", "hint-s1opt-1", "losslessOptional.task1.hint", ""))),
      Block("losslessOptional.task2.title", List(
        Node("text", "source-text-68", "losslessOptional.task2.title", "p"),
        Node("text", "source-text-69", "losslessOptional.task2.intro", ""),
        Node("columns", "caesar-columns", "losslessOptional.task2.plain:plainTextLabel|losslessOptional.task2.caesar:caesarTextLabel|losslessOptional.task2.cipher:aesTextLabel",
          "caesarShiftLabel|encryptionAesLabel"),
        Node("text", "source-text-69-question", "losslessOptional.task2.question", ""),
        Node("answer", "answer-s1opt-2a", "", ""),
        Node("text", "source-text-74", "losslessOptional.task2.b.text", ""),
        Node("answer", "answer-s1opt-2b", "", ""),
        Node("hint", "hint-s1opt-2", "losslessOptional.task2.hint", ""))),
      Block("losslessOptional.closing.title", List(
        Node("text", "source-text-75", "losslessOptional.closing.title", "p"),
        Node("text", "source-text-76", "losslessOptional.closing.a.text", ""),
        Node("answer", "answer-s1opt-closing-a", "", ""),
        Node("text", "source-text-77", "losslessOptional.closing.b.text", ""),
        Node("answer", "answer-s1opt-closing-b", "", ""),
        Node("hint", "hint-s1opt-closing", "losslessOptional.closing.hint", ""))))),
    Section("lossy", "lossy.heading", List(
      Block("lossy.heading", List(
        Node("text", "source-text-78", "lossy.sectionOpener", ""))),
      Block("lossy.task1.title", List(
        Node("text", "source-text-79", "lossy.task1.title", "p"),
        Node("text", "source-text-80", "lossy.task1.intro", ""),
        Node("widget", "widget-s2-bitflip", "", ""),
        Node("text", "source-text-81", "lossy.task1.a.text", ""),
        Node("answer", "answer-s2-einstieg", "", ""))),
      Block("lossy.task2.title", List(
        Node("text", "source-text-82", "lossy.task2.title", "p"),
        Node("text", "source-text-83", "lossy.task2.intro", ""),
        Node("widget", "widget-s2-jpeg-slideshow", "", ""))),
      Block("lossy.heading", List(
        Node("text", "source-text-84", "lossy.afterTask1", ""))),
      Block("lossy.task3.title", List(
        Node("text", "source-text-85", "lossy.task3.title", "p"),
        Node("text", "source-text-86", "lossy.task3.intro", ""),
        Node("widget", "widget-s2-blockavg", "", ""),
        Node("text", "source-text-92", "lossy.task3.a.text", ""),
        Node("answer", "answer-s2-2a", "", ""),
        Node("text", "source-text-93", "lossy.task3.b.text", ""),
        Node("answer", "answer-s2-2b", "", ""))),
      Block("lossy.task4.title", List(
        Node("text", "source-text-94", "lossy.task4.title", "p"),
        Node("text", "source-text-95", "lossy.task4.intro", ""),
        Node("widget", "widget-s2-blocksize", "", ""),
        Node("text", "source-text-96", "lossy.task4.a.text", ""),
        Node("answer", "answer-s2-3a", "", ""),
        Node("text", "source-text-97", "lossy.task4.b.text", ""),
        Node("answer", "answer-s2-3b", "", ""))),
      Block("lossy.task5.title", List(
        Node("materials", "materials-lossy", "materialsLossy"),
        Node("text", "source-text-98", "lossy.task5.title", "p"),
        Node("text", "source-text-99", "lossy.task5.intro", ""),
        Node("hint", "hint-s2-4a", "lossy.task5.a.hint", ""),
        Node("answer", "answer-s2-4a", "", ""),
        Node("text", "source-text-101", "lossy.task5.b.text", ""),
        Node("widget", "widget-s2-text-vs-jpeg", "", ""),
        Node("hint", "hint-s2-4b", "lossy.task5.b.hint", ""),
        Node("answer", "answer-s2-4b", "", ""))),
      Block("lossy.closing.title", List(
        Node("text", "source-text-102", "lossy.closing.title", "p"),
        Node("text", "source-text-103", "lossy.closing.intro", ""),
        Node("widget", "widget-s2-lossy-closing", "", ""),
        Node("text", "source-text-105", "lossy.closing.b.text", ""),
        Node("answer", "answer-s2-cb-s1", "", ""),
        Node("text", "source-text-107", "lossy.closing.b.s2", ""),
        Node("answer", "answer-s2-cb-s2", "", ""),
        Node("text", "source-text-108", "lossy.closing.b.s3", ""),
        Node("answer", "answer-s2-cb-s3", "", ""))))),
    Section("filetypes", "filetypes.heading", List(
      Block("filetypes.heading", List(
        Node("materials", "materials-downloads", "materialsDownloads"),
        Node("text", "source-text-109", "filetypes.sectionOpener", ""))),
      Block("filetypes.heading", List(
        Node("text", "source-text-110", "filetypes.intro.p1", ""))),
      Block("filetypes.heading", List(
        Node("text", "source-text-111", "filetypes.intro.p2", ""))),
      Block("filetypes.task1.title", List(
        Node("text", "source-text-112", "filetypes.task1.title", "p"),
        Node("text", "source-text-113", "filetypes.task1.intro", ""),
        Node("widget", "widget-s3-fileinspector", "", ""),
        Node("text", "source-text-114", "filetypes.task1.a.text", ""),
        Node("answer", "answer-s3-1a", "", ""),
        Node("text", "source-text-115", "filetypes.task1.b.text", ""),
        Node("answer", "answer-s3-1b", "", ""),
        Node("text", "source-text-116", "filetypes.task1.c.text", ""),
        Node("hint", "hint-s3-1c", "filetypes.task1.c.hint", ""),
        Node("answer", "answer-s3-1c", "", ""))),
      Block("filetypes.task2.title", List(
        Node("text", "source-text-117", "filetypes.task2.title", "p"),
        Node("text", "source-text-118", "filetypes.task2.intro", ""),
        Node("answer", "answer-s3-2a", "", ""),
        Node("text", "source-text-120", "filetypes.task2.c.text", ""),
        Node("hint", "hint-s3-2c", "filetypes.task2.c.hint", ""),
        Node("answer", "answer-s3-2c", "", ""))),
      Block("filetypes.task3.title", List(
        Node("text", "source-text-121", "filetypes.task3.title", "p"),
        Node("text", "source-text-122", "filetypes.task3.intro", ""),
        Node("answer", "answer-s3-3a", "", ""))),
      Block("filetypes.task3optional.title", List(
        Node("details", "source-text-124", "filetypes.task3optional.title", "filetypes.task3optional.intro"),
        Node("answer", "answer-s3-3b", "", ""),
        Node("details", "source-text-127", "filetypes.task3optional.formatsSummary", "filetypes.task3optional.formats.txt.title"),
        Node("answer", "answer-s3-3opt", "", ""))),
      Block("filetypes.task4.title", List(
        Node("text", "source-text-141", "filetypes.task4.title", "p"),
        Node("text", "source-text-142", "filetypes.task4.intro", ""),
        Node("answer", "answer-s3-4a", "", ""),
        Node("widget", "widget-s3-zip", "", ""),
        Node("text", "source-text-144", "filetypes.task4.b.text", ""),
        Node("answer", "answer-s3-4b", "", ""),
        Node("text", "source-text-145", "filetypes.task4.c.text", ""),
        Node("answer", "answer-s3-4c", "", ""))),
      Block("filetypes.closing.title", List(
        Node("text", "source-text-146", "filetypes.closing.title", "p"),
        Node("text", "source-text-147", "filetypes.closing.a.text", ""),
        Node("answer", "answer-s3-ca", "", ""),
        Node("text", "source-text-148", "filetypes.closing.b.text", ""),
        Node("answer", "answer-s3-cb-t1", "", ""),
        Node("text", "source-text-150", "filetypes.closing.b.t2", ""),
        Node("answer", "answer-s3-cb-t2", "", ""),
        Node("text", "source-text-151", "filetypes.closing.b.t3", ""),
        Node("answer", "answer-s3-cb-t3", "", ""))))),
    Section("final", "final.heading", List(
      Block("final.heading", List(
        Node("text", "source-text-152", "final.sectionOpener", ""))),
      Block("final.task1.title", List(
        Node("text", "source-text-153", "final.task1.title", "p"),
        Node("text", "source-text-154", "final.task1.note", ""),
        Node("widget", "widget-s4-filesystem", "", ""),
        Node("text", "source-text-155", "final.task1.a.text", ""),
        Node("widget", "widget-s4-sim-s0", "", ""),
        Node("widget", "widget-s4-sim-s1", "", ""),
        Node("widget", "widget-s4-sim-s2", "", ""),
        Node("widget", "widget-s4-sim-s3", "", ""),
        Node("text", "source-text-160", "final.task1.b.text", ""),
        Node("compare", "reflection-compare-intro", "", ""),
        Node("text", "source-text-162", "final.task1.b.nowLabel", ""),
        Node("answer", "answer-s4-1b", "", ""))),
      Block("final.closing.title", List(
        Node("text", "source-text-163", "final.closing.title", "p"),
        Node("choice", "reflection-form-1", "final.closing.q1", "final.closing.agree|final.closing.disagree"),
        Node("choice", "reflection-form-2", "final.closing.q2", "final.closing.agree|final.closing.disagree"),
        Node("choice", "reflection-form-3", "final.closing.q3", "final.closing.agree|final.closing.disagree"),
        Node("choice", "reflection-form-4", "final.closing.q4", "final.closing.agree|final.closing.disagree"),
        Node("choice", "reflection-form-5", "final.closing.q5", "final.closing.agree|final.closing.disagree"),
        Node("choice", "reflection-form-6", "final.closing.q6", "final.closing.agree|final.closing.disagree"),
        Node("choice", "reflection-form-7", "final.closing.q7", "final.closing.agree|final.closing.disagree"))),
      Block("final.plenum.title", List(
        Node("text", "source-text-171", "final.plenum.title", "p"),
        Node("text", "source-text-172", "final.plenum.note", "")))))
  )
}
