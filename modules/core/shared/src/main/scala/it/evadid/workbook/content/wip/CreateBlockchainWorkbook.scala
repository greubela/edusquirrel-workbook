package it.evadid.workbook.content.wip

import it.evadid.workbook.session.user.UserId
import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement}

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.session.user.User
import it.evadid.workbook.content.WorkbookFactory
import it.evadid.workbook.elements.display.LabeledWorkbookElement.{StoryLabel, TermLabel, TodoLabel}
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.interactions.basic.TextInteraction.TextCheck
import it.evadid.workbook.interactions.blockchain.*
import it.evadid.workbook.interactions.table.*
import it.evadid.workbook.elements.structure.Workbook

/** The learner edition of Till Favier's Bitcoin workbook (`20260908WorkbookBitcoin.zip`), adopted one to one: one
  * section per chapter of the source (its introductory tasks are section 0, so the task numbers match the source's),
  * one box per task, the source's texts word for word and its help cards as hint cards. The external web tools are
  * replaced by the SHA-256 and blockchain interactions; what the platform does not offer yet is marked by ToDo elements.
  * See [the workbook notes](docs/lookandfeel/workbooks/blockchain.md).
  */
case class CreateBlockchainWorkbook() extends WorkbookFactory {

  import CreateBlockchainWorkbook.*

  override val workbookId = WorkbookId("workbookBlockchain")

  private def name(key: String): String = "blockchain-" + nameFromKey(key)

  private def text(key: String): WorkbookElement = contentDisplay(ElementId(name(key)), lm(key))

  /** The free text answering prompt `key`, with an optional `check` and the source's help cards `hints`. */
  private def answerField(key: String, check: Option[TextCheck] = None, hints: Seq[String] = Nil): WorkbookElement =
    TextInteraction(ElementId(name(key) + "-answer"), check, hintCards = hints.map(id))

  /** The prompt `key` followed by its answer field. */
  private def answer(key: String, hints: String*): List[WorkbookElement] = List(text(key), answerField(key, hints = hints))

  /** A box of the source's `kind` (`entryTask`, `task` or `finalTask`), named after its number there. */
  private def task(number: String, kind: String, content: List[WorkbookElement]): WorkbookElement =
    container(ElementId(s"blockchain-task-$number"), lm(kind), content)

  /** A blue box of the source (term, concept or example): its title `<key>Title` above the text `key`. */
  private def term(key: String): WorkbookElement = labeledInstruction(ElementId(name(key)), lm(key + "Title"), lm(key), TermLabel)

  /** A story box of the source: a passage of the hut points story. */
  private def story(key: String): WorkbookElement = labeledInstruction(ElementId(name(key)), lm("storyTitle"), lm(key), StoryLabel)

  private def todo(key: String): WorkbookElement = labeledInstruction(ElementId(name(key)), lm("todoTitle"), lm(key), TodoLabel)

  private def chapter(sectionKey: String, content: List[WorkbookElement]) = section(ElementId(name(sectionKey)), lm(sectionKey), content)

  override def createWorkbook: Workbook = workbook(lm("title"), List(
    chapter("introTitle", List(
      task("e-1", "entryTask", text("e1Task") :: answer("e1Core") ++ answer("e1Convincing")),
      text("claimsIntro"),
      task("e-2", "entryTask", List(text("e2Task"), claimsTable)))),
    chapter("trustTitle", List(text("trustSubtitle"),
      task("1-1", "task", answer("t11Task", "t11Hint")),
      task("1-2", "task", text("t12Task") :: answer("t12Photos") ++ answer("t12Realistic")),
      task("1-3", "task", text("t13Task") :: answer("t13Trust") ++ answer("t13Advantages") :+ todo("todoSentenceStarters")),
      text("moneyQuestion"), text("moneyText"),
      task("1-4", "task", text("t14Task") :: answer("t14How") ++ answer("t14Flow", "t14Hint1", "t14Hint2") :+ todo("todoFlowchart")),
      task("1-5", "task", List(text("t15Task"), paymentComparison)),
      text("thirdPartyText"), term("termThirdParty"), term("thirdPartyExample"),
      task("final-1", "finalTask", List(text("aa1Task"), paymentArguments)),
      text("section1End"))),
    chapter("ledgerTitle", List(text("ledgerSubtitle"), text("ledgerIntro"), story("ledgerStory"), term("termLedger"),
      task("2-1", "task", List(text("t21Task"), balanceTable)),
      task("2-2", "task", answer("t22Task")),
      task("2-3", "task", answer("t23Task", "t23Hint")),
      task("2-4", "task", text("t24Task") :: text("t24Reminder") :: answerField("t24Task", hints = List("t24Hint")) :: Nil),
      task("2-5", "task", answer("t25Task", "t25Hint")),
      task("2-6", "task", List(text("t26Task"), storageComparison)),
      task("2-7", "task", answer("t27Task", "t27Hint")),
      task("2-8", "task", List(text("t28Task"))),
      task("final-2", "finalTask", List(text("aa2Task"), bitcoinLedger)),
      text("section2End"))),
    chapter("privacyTitle", List(text("privacySubtitle"), story("privacyStory"),
      task("3-1", "task", answer("t31Task")),
      text("pseudonymLedger"),
      task("3-2", "task", List(text("t32Task"), text("t32Reminder"),
        answerField("t32Task", hints = List("t32Hint")), timonEntries)),
      task("3-3", "task", answer("t33Task", "t33Hint")),
      task("3-4", "task", List(text("t34Task"), text("t34Research"), bitcoinPrivacy)),
      task("3-5", "task", answer("t35Task")),
      task("3-6", "task", answer("t36Task")),
      task("final-3", "finalTask", List(text("aa3Task"))),
      text("section3End"))),
    chapter("hashTitle", List(text("hashSubtitle"), text("hashIntro"), term("termHash"), text("hashSimpler"), term("squareMiddleExample"),
      task("4-1", "task", answer("t41Task")),
      task("4-2", "task", List(text("t42Task"), hashTable)),
      task("4-3", "task", List(text("t43Task"),
        SquareMiddleHashInteraction(ElementId("blockchain-hash-collision"), id("collisionTitle"), FindHashCollision()))),
      task("4-4", "task", text("t44Task") :: List("22", "77").map(target =>
        SquareMiddleHashInteraction(ElementId(s"blockchain-hash-preimage-$target"), id(s"preimage${target}Title"), FindHashPreimage(target))) ++
        answer("t44Approach")),
      text("shaIntro"), term("termCryptoHash"), term("termSha256"),
      task("4-5", "task", text("t45Task") :: Sha256Interaction(ElementId("blockchain-sha-compare"), id("shaCompareTitle")) ::
        answer("t45Text", "t45TextHint") ++ answer("t45Letters", "t45LettersHint") ++ answer("t45Similar")),
      task("4-6", "task", List(text("t46Task"), answerField("t46Task",
        Some(TextCheck(List("2^256", "2**256", "2²⁵⁶", BigInt(2).pow(256).toString))), List("t46Hint")))),
      task("final-4", "finalTask", text("aa4Task") ::
        Sha256Interaction(ElementId("blockchain-sha-prefix-one"), id("shaPrefixOneTitle"), FindSha256Prefix(1)) :: answer("aa4Longer")),
      text("section4End"))),
    chapter("powTitle", List(text("powSubtitle"), story("powStory"),
      task("5-1", "task", text("t51Task") :: answer("t51Problem") ++ answer("t51Other")),
      task("5-2", "task", answer("t52Task")),
      text("powProblem"), term("conceptPow"), text("powAnalogy"), story("powBlocksStory"),
      task("5-3", "task", answer("t53Task")),
      story("powStructure"), text("chainFigure"), term("termBlockchain"),
      task("5-4", "task", answer("t54Task")),
      text("nonceIntro"), term("termNonce"), story("nonceRule"),
      task("5-5", "task", text("t55Task") :: BlockchainInteraction(ElementId("blockchain-simulation"), id("powSimulatorTitle"), emptyChain, sourceZeros) ::
        answer("t55Fields") ++ answer("t55Changes") ++ answer("t55Colors") ++ answer("t55Mine")),
      text("miningIntro"), term("termMining"),
      task("5-6", "task", answer("t56Task")),
      task("5-7", "task", text("t57Task") :: BlockchainInteraction(ElementId("blockchain-mining-lab"), id("powSimulatorTitle"), emptyChain, sourceZeros) ::
        answer("t57Change") ++ answer("t57Repair") ++
        List(text("t57Average"), answerField("t57Average", Some(TextCheck(averageAttempts)))) ++ answer("t57Anna")),
      story("powAnalogyBreaks"),
      task("5-8", "task", answer("t58Task")),
      task("5-9", "task", answer("t59Task")),
      story("longestRule"),
      task("5-10", "task", answer("t510Task")),
      task("5-11", "task", answer("t511Task")),
      text("powSummary"),
      task("final-5", "finalTask", text("aa5Task") :: answer("aa5Guess") ++ answer("aa5Research")),
      text("section5End"))),
    chapter("energyTitle", List(
      task("6-1", "task", text("t61Task") :: answer("t61Latest") ++ answer("t61Genesis")),
      term("termReward"),
      task("6-2", "task", answer("t62Task") ++ (text("coinbaseHint") :: answer("t62Difference")) ++ answer("t62Exact")),
      task("6-3", "task", answer("t63Task")),
      text("miningEnergy"),
      task("6-4", "task", text("t64Task") :: answer("t64Electricity") ++ answer("t64Carbon") ++ answer("t64Water")),
      task("6-5", "task", text("t65Task") :: answer("t65Old") ++ answer("t65Popularity") ++ answer("t65Energy")),
      task("6-6", "task", text("t66Task") :: answer("t66PerSecond") ++ answer("t66Problem")),
      task("6-7", "task", List(text("t67Task"))),
      task("6-8", "task", text("t68Task") :: answer("t68PerTransaction") ++ answer("t68Everyday") ++ answer("t68Classic")),
      task("final-6", "finalTask", answer("aa6Task")))),
    chapter("summaryTitle", List(text("summary"), text("outlook")))
  ), User("Till Favier", UserId("author-blockchain-till-favier"), ""))
}

object CreateBlockchainWorkbook {
  private def lm(key: String): String = s"blockchainWorkbook/$key"

  private def id(key: String): LanguageMapContentId = LanguageMapContentId(lm(key))

  /** The source's rule: a block is valid when its hash starts with four zeros. */
  val sourceZeros = 4
  /** Like the source's web simulation, the blocks start empty: the learners enter the hut points themselves. */
  val emptyChain: TeachingChain = TeachingChain(List.fill(5)(TeachingBlock("")))
  /** 16⁴ hashes, in the spellings a learner may use. */
  val averageAttempts: Seq[String] = List("65536", "65.536", "65 536", "16^4", "2^16")

  val claimsTable = AnswerTableInteraction(ElementId("blockchain-claims-table"), id("claimsTitle"),
    List("anonymous", "fast", "decentralized", "ownClaim", "ownClaim").map(id),
    List("claimExplanation", "claimResearch", "claimLater").map(id),
    List.fill(5)(List.fill(3)(EditableTableCell())), rowHeader = Some(id("claim")))
  val paymentComparison = AnswerTableInteraction(ElementId("blockchain-payment-comparison"), id("paymentComparisonTitle"),
    List(id("cash"), id("onlinePayment")), List(id("advantages"), id("disadvantages")), List.fill(2)(List.fill(2)(EditableTableCell())),
    hintCards = List(id("t15Hint")))
  /** The source's example, buyer protection, is filled in. */
  val paymentArguments = AnswerTableInteraction(ElementId("blockchain-third-party-aspects"), id("paymentArgumentsTitle"),
    List("buyerProtection", "privacy", "singleFailure", "terms", "forgottenPin").map(id), List(id("thirdPartyRating"), id("reason")),
    List(FixedTableCell(id("advantage")), FixedTableCell(id("buyerProtectionReason"))) :: List.fill(4)(List.fill(2)(EditableTableCell())))
  val participants = List("Anna", "Lukas", "Sara", "Tom")
  val sourceTransfers = List(
    LedgerTransfer("Anna", "Lukas", 4), LedgerTransfer("Lukas", "Sara", 6), LedgerTransfer("Sara", "Tom", 2),
    LedgerTransfer("Anna", "Tom", 5), LedgerTransfer("Anna", "Sara", 1), LedgerTransfer("Tom", "Lukas", 12))
  val sourceBalances: Map[String, BigInt] = TeachingLedger.calculate(participants.map(_ -> BigInt(10)).toMap, sourceTransfers)
    .fold(error => throw new IllegalArgumentException(s"Invalid source ledger: $error"), identity)
  private val balancePeople = List("Anna", "Tom")
  /** Task 2.1 asks for Anna's and Tom's balances. */
  val balanceTable = AnswerTableInteraction(ElementId("blockchain-balances-anna-tom"), id("balanceTitle"),
    balancePeople.map(person => id(s"person$person")), List(id("balance")),
    balancePeople.map(person => List(EditableTableCell(Some(List(sourceBalances(person).toString))))))
  val storageComparison = AnswerTableInteraction(ElementId("blockchain-ledger-storage"), id("storageTitle"),
    List(id("proposalGuard"), id("proposalCopies")), List(id("advantages"), id("disadvantages")), List.fill(2)(List.fill(2)(EditableTableCell())),
    rowHeader = Some(id("proposal")), hintCards = List("t26Hint1", "t26Hint2", "t26Hint3").map(id))
  val bitcoinLedger = AnswerTableInteraction(ElementId("blockchain-bitcoin-ledger"), id("bitcoinLedgerTitle"),
    List(id("signing"), id("storing")), List(id("hutPoints"), id("bitcoin")),
    List("signingHut", "storingHut").map(key => List(FixedTableCell(id(key)), EditableTableCell())), hintCards = List(id("aa2Hint")))
  val timonEntries = AnswerTableInteraction(ElementId("blockchain-timon-entries"), id("timonTitle"),
    List(id("entry07"), id("entry08")), List(id("from"), id("to"), id("points")), List.fill(2)(List.fill(3)(EditableTableCell())))
  val bitcoinPrivacy = AnswerTableInteraction(ElementId("blockchain-bitcoin-privacy"), id("bitcoinPrivacyTitle"),
    List(id("anonymizing"), id("acquiring")), List(id("hutPoints"), id("bitcoin")),
    List("anonymizingHut", "acquiringHut").map(key => List(FixedTableCell(id(key)), EditableTableCell())), hintCards = List(id("t34Hint")))
  val sourceInputs: Seq[Int] = List(42, 99, 13)
  val hashTable = AnswerTableInteraction(ElementId("blockchain-hash-table"), id("hashTableTitle"),
    sourceInputs.map(n => id(s"number$n")), List(id("square"), id("hash")),
    sourceInputs.map(n => {
      val result = SquareMiddleHash.calculate(BigInt(n))
      List(EditableTableCell(Some(List(result.square.toString))), EditableTableCell(Some(List(result.hash))))
    }), rowHeader = Some(id("inputNumber")))
}
