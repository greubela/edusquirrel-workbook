package it.evadid.workbook.content.wip

import it.evadid.workbook.session.user.UserId
import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement}

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.session.user.User
import it.evadid.workbook.content.WorkbookFactory
import it.evadid.workbook.elements.display.LabeledWorkbookElement.{StoryLabel, TeacherLabel, TermLabel}
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.interactions.basic.TextInteraction.{ContentForLlmInteraction, LlmHelp, TextCheck}
import it.evadid.workbook.interactions.blockchain.*
import it.evadid.workbook.interactions.slideshow.Slideshow
import it.evadid.workbook.interactions.table.*
import it.evadid.workbook.abstractions.grading.AcceptedAnswer
import it.evadid.workbook.abstractions.grading.AcceptedAnswer.{Number, Spelling}
import it.evadid.core.datastructures.number.{BaseUnit, MeasureUnit, SiPrefix}
import it.evadid.workbook.interactions.flowChain.{FlowChainInteraction, FlowChainPart}
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.elements.display.ContentDisplay
import it.evadid.workbook.elements.structure.Workbook

/** The learner edition of Till Favier's Bitcoin workbook (`20260908WorkbookBitcoin.zip`), adopted one to one: one
  * section per chapter of the source (its introductory tasks are section 0, so the task numbers match the source's),
  * one box per task, the source's texts word for word, its help cards as hint cards and its suggested solutions as
  * teacher boxes; an LLM grades the free text answers of solved tasks against them (`gradedAnswer`). The external web
  * tools are replaced by the SHA-256 and blockchain interactions, the payment flowchart by a flowchart chain.
  * See [the workbook notes](docs/lookandfeel/workbooks/blockchain.md).
  */
case class CreateBlockchainWorkbook() extends WorkbookFactory {

  import CreateBlockchainWorkbook.*

  override val workbookId = WorkbookId("workbookBlockchain")

  private def name(key: String): String = "blockchain-" + nameFromKey(key)

  private def text(key: String): ContentDisplay = contentDisplay(ElementId(name(key)), lm(key))

  /** The free text answering prompt `key`, with an optional `check` or `llm` grading and the source's help cards `hints`. */
  private def answerField(key: String, check: Option[TextCheck] = None, hints: Seq[String] = Nil, llm: Option[LlmHelp] = None): WorkbookElement =
    TextInteraction(ElementId(name(key) + "-answer"), check, llm, hints.map(id))

  /** The prompt `key` followed by its answer field. */
  private def answer(key: String, hints: String*): List[WorkbookElement] = List(text(key), answerField(key, hints = hints))

  /** The prompt `key` followed by its answer field, checked against `accepted`. */
  private def checkedAnswer(key: String, accepted: AcceptedAnswer*): List[WorkbookElement] =
    List(text(key), answerField(key, Some(TextCheck(accepted))))

  /** The prompt `key` of the solved task `taskKey` followed by its answer field, which an LLM grades by the task's
    * criterion `<taskKey>Criterion` against the task's suggested solution. One criterion covers all parts of a task; the
    * prompt tells the LLM which part the field answers. */
  private def gradedAnswer(taskKey: String, key: String, hints: String*): List[WorkbookElement] =
    List(text(key), gradedField(taskKey, key, hints*))

  /** The answer field of `gradedAnswer`, for prompts with more than their text before the field. */
  private def gradedField(taskKey: String, key: String, hints: String*): WorkbookElement =
    answerField(key, hints = hints, llm = Some(llmGrading(taskKey, key)))

  /** A box of the source's `kind` (`entryTask`, `task` or `finalTask`), named after its topic `key` (as its texts are), so
    * that the task keeps its identity when reused elsewhere. */
  private def task(key: String, kind: String, content: List[WorkbookElement]): WorkbookElement =
    container(ElementId(name(key) + "-task"), lm(kind), content)

  /** A task followed by the source's suggested solution `<key>Solution`, which only teachers see. */
  private def solvedTask(key: String, kind: String, content: List[WorkbookElement]): WorkbookElement =
    task(key, kind, content :+ labeledInstruction(ElementId(name(key) + "-solution"), lm("solutionTitle"), lm(key + "Solution"), TeacherLabel))

  /** A blue box of the source (term, concept or example): its title `<key>Title` above the text `key`. */
  private def term(key: String): WorkbookElement = labeledInstruction(ElementId(name(key)), lm(key + "Title"), lm(key), TermLabel)

  /** A story box of the source: a passage of the hut points story. */
  private def story(key: String): WorkbookElement = labeledInstruction(ElementId(name(key)), lm("storyTitle"), lm(key), StoryLabel)

  private def chapter(sectionKey: String, content: List[WorkbookElement]) = section(ElementId(name(sectionKey)), lm(sectionKey), content)

  override def createWorkbook: Workbook = workbook(lm("title"), List(
    chapter("introTitle", List(
      task("video", "entryTask", text("video") :: answer("videoCore") ++ answer("videoConvincing")),
      text("claimsIntro"),
      solvedTask("claims", "entryTask", List(text("claims"), claimsTable)))),
    chapter("trustTitle", List(text("trustSubtitle"),
      task("photoStorage", "task", answer("photoStorage", "photoStorageHint")),
      task("cloudBankruptcy", "task", text("cloudBankruptcy") :: answer("cloudBankruptcyPhotos") ++ answer("cloudBankruptcyRealistic")),
      task("cloudTrust", "task", answer("cloudTrust", "cloudTrustReliance", "cloudTrustAdvantages")),
      text("moneyQuestion"), text("moneyText"),
      solvedTask("lastPayment", "task", text("lastPayment") :: answer("lastPaymentHow") ++ List(text("lastPaymentFlow"), paymentFlow)),
      solvedTask("cashOrOnline", "task", List(text("cashOrOnline"), paymentComparison)),
      text("thirdPartyText"), term("termThirdParty"), term("thirdPartyExample"),
      solvedTask("thirdPartyProsCons", "finalTask", List(text("thirdPartyProsCons"), paymentArguments)),
      text("section1End"))),
    chapter("ledgerTitle", List(text("ledgerSubtitle"), text("ledgerIntro"), story("ledgerStory"), term("termLedger"),
      solvedTask("hutBalances", "task", List(text("hutBalances"), balanceTable)),
      solvedTask("implicitTotals", "task", gradedAnswer("implicitTotals", "implicitTotals")),
      solvedTask("overspending", "task", gradedAnswer("overspending", "overspending", "overspendingHint")),
      solvedTask("ledgerCheating", "task", text("ledgerCheating") :: text("ledgerCheatingReminder") :: gradedField("ledgerCheating", "ledgerCheating", "ledgerCheatingHint") :: Nil),
      solvedTask("signedCheating", "task", gradedAnswer("signedCheating", "signedCheating", "signedCheatingHint")),
      solvedTask("ledgerProposals", "task", List(text("ledgerProposals"), storageComparison)),
      task("centralOrDecentral", "task", answer("centralOrDecentral", "centralOrDecentralHint")),
      task("decentralizedClaim", "task", List(text("decentralizedClaim"))),
      solvedTask("hutPointsVsBitcoin", "finalTask", List(text("hutPointsVsBitcoin"), bitcoinLedger)),
      text("section2End"))),
    chapter("privacyTitle", List(text("privacySubtitle"), story("privacyStory"),
      task("pseudonymSense", "task", answer("pseudonymSense")),
      text("pseudonymLedger"),
      solvedTask("timonJoins", "task", List(text("timonJoins"), text("timonJoinsReminder"),
        gradedField("timonJoins", "timonJoins", "timonJoinsHint"), timonEntries)),
      solvedTask("timonAnonymity", "task", gradedAnswer("timonAnonymity", "timonAnonymity", "timonAnonymityHint")),
      solvedTask("bitcoinPseudonyms", "task", List(text("bitcoinPseudonyms"), text("bitcoinPseudonymsResearch"), bitcoinPrivacy)),
      solvedTask("walletAnonymity", "task", gradedAnswer("walletAnonymity", "walletAnonymity")),
      solvedTask("bankPrivacy", "task", gradedAnswer("bankPrivacy", "bankPrivacy")),
      task("anonymityClaim", "finalTask", List(text("anonymityClaim"))),
      text("section3End"))),
    chapter("hashTitle", List(text("hashSubtitle"), text("hashIntro"), term("termHash"), text("hashSimpler"), term("squareMiddleExample"),
      solvedTask("hashInputSize", "task", gradedAnswer("hashInputSize", "hashInputSize")),
      solvedTask("squareMiddlePractice", "task", List(text("squareMiddlePractice"), hashTable)),
      solvedTask("collisionSearch", "task", List(text("collisionSearch"),
        SquareMiddleHashInteraction(ElementId("blockchain-hash-collision"), id("collisionTitle"), FindHashCollision()))),
      solvedTask("preimageSearch", "task", text("preimageSearch") :: List("22", "77").map(target =>
        SquareMiddleHashInteraction(ElementId(s"blockchain-hash-preimage-$target"), id(s"preimage${target}Title"), FindHashPreimage(target))) ++
        answer("preimageSearchApproach")),
      text("shaIntro"), term("termCryptoHash"), term("termSha256"),
      solvedTask("sha256Experiments", "task", text("sha256Experiments") :: Sha256Interaction(ElementId("blockchain-sha-compare"), id("shaCompareTitle")) ::
        gradedAnswer("sha256Experiments", "sha256ExperimentsText", "sha256ExperimentsTextHint") ++ gradedAnswer("sha256Experiments", "sha256ExperimentsLetters", "sha256ExperimentsLettersHint") ++ gradedAnswer("sha256Experiments", "sha256ExperimentsSimilar")),
      solvedTask("sha256Count", "task", List(text("sha256Count"), answerField("sha256Count",
        Some(TextCheck(AcceptedAnswer.spellings("2^256", "2**256", "2²⁵⁶", BigInt(2).pow(256).toString))), List("sha256CountHint")))),
      solvedTask("shaZeroPrefix", "finalTask", text("shaZeroPrefix") ::
        Sha256Interaction(ElementId("blockchain-sha-prefix-one"), id("shaPrefixOneTitle"), FindSha256Prefix(1)) :: gradedAnswer("shaZeroPrefix", "shaZeroPrefixLonger")),
      text("section4End"))),
    chapter("powTitle", List(text("powSubtitle"), story("powStory"),
      solvedTask("annaDeletes", "task", text("annaDeletes") :: gradedAnswer("annaDeletes", "annaDeletesProblem") ++ gradedAnswer("annaDeletes", "annaDeletesOther")),
      solvedTask("copiesProposals", "task", gradedAnswer("copiesProposals", "copiesProposals")),
      text("powProblem"), term("conceptPow"), text("powAnalogy"), story("powBlocksStory"),
      solvedTask("bitcoinBlockSize", "task", checkedAnswer("bitcoinBlockSize", Number(4000, 1000))),
      story("powStructure"), Slideshow(ElementId("blockchain-chain-slides"), (1 to ChainSlides).map(i => text(f"chainSlide$i%02d"))),
      term("termBlockchain"),
      solvedTask("genesisPrevious", "task", gradedAnswer("genesisPrevious", "genesisPrevious")),
      text("nonceIntro"), term("termNonce"), story("nonceRule"),
      solvedTask("simulationQuestions", "task", text("simulationQuestions") :: BlockchainInteraction(ElementId("blockchain-simulation"), id("powSimulatorTitle"), emptyChain, sourceZeros) ::
        gradedAnswer("simulationQuestions", "simulationQuestionsFields") ++ gradedAnswer("simulationQuestions", "simulationQuestionsChanges") ++ gradedAnswer("simulationQuestions", "simulationQuestionsColors") ++ answer("simulationQuestionsMine")),
      text("miningIntro"), term("termMining"),
      solvedTask("miningAndHashes", "task", gradedAnswer("miningAndHashes", "miningAndHashes")),
      solvedTask("miningPractice", "task", text("miningPractice") :: BlockchainInteraction(ElementId("blockchain-mining-lab"), id("powSimulatorTitle"), emptyChain, sourceZeros,
        MineChain(miningPracticeBlocks)) ::
        gradedAnswer("miningPractice", "miningPracticeChange") ++ gradedAnswer("miningPractice", "miningPracticeRepair") ++
        List(text("miningPracticeAverage"), answerField("miningPracticeAverage", Some(TextCheck(averageAttempts)))) ++ answer("miningPracticeAnna")),
      story("powAnalogyBreaks"),
      solvedTask("pagesPerDay", "task", checkedAnswer("pagesPerDay", Number(BigDecimal("2.4"), BigDecimal("0.6")))),
      solvedTask("averageOnly", "task", gradedAnswer("averageOnly", "averageOnly")),
      story("longestRule"),
      solvedTask("longestLedger", "task", gradedAnswer("longestLedger", "longestLedger")),
      solvedTask("annaTampering", "task", gradedAnswer("annaTampering", "annaTampering")),
      text("powSummary"),
      solvedTask("majorityAttack", "finalTask", text("majorityAttack") :: answer("majorityAttackGuess") ++ gradedAnswer("majorityAttack", "majorityAttackResearch")),
      text("section5End"))),
    chapter("energyTitle", List(
      solvedTask("blockExplorer", "task", text("blockExplorer") :: answer("blockExplorerLatest") ++ gradedAnswer("blockExplorer", "blockExplorerGenesis")),
      term("termReward"),
      solvedTask("blockReward", "task", answer("blockReward") ++ (term("termCoinbase") :: gradedAnswer("blockReward", "blockRewardDifference")) ++ gradedAnswer("blockReward", "blockRewardExact")),
      solvedTask("rewardPurpose", "task", gradedAnswer("rewardPurpose", "rewardPurpose")),
      text("miningEnergy"),
      solvedTask("energyComparison", "task", text("energyComparison") :: gradedAnswer("energyComparison", "energyComparisonElectricity") ++ gradedAnswer("energyComparison", "energyComparisonCarbon") ++ gradedAnswer("energyComparison", "energyComparisonWater")),
      solvedTask("difficulty", "task", text("difficulty") :: gradedAnswer("difficulty", "difficultyOld") ++ gradedAnswer("difficulty", "difficultyPopularity") ++ gradedAnswer("difficulty", "difficultyEnergy")),
      solvedTask("throughput", "task", text("throughput") :: checkedAnswer("throughputPerSecond", Number(7, 1)) ++ gradedAnswer("throughput", "throughputProblem")),
      task("speedClaim", "task", List(text("speedClaim"))),
      solvedTask("transactionEnergy", "task", text("transactionEnergy") :: checkedAnswer("transactionEnergyEstimate", Number(820, 80, Some(MeasureUnit(Some(SiPrefix.Kilo), BaseUnit.WattHour)))) ++ gradedAnswer("transactionEnergy", "transactionEnergyEveryday") ++ gradedAnswer("transactionEnergy", "transactionEnergyClassic")),
      task("energyJustified", "finalTask", answer("energyJustified")))),
    chapter("summaryTitle", List(text("summary"), text("outlook")))
  ), User("Till Favier", UserId("author-blockchain-till-favier"), ""))
}

object CreateBlockchainWorkbook {
  private def lm(key: String): String = s"blockchainWorkbook/$key"

  private def id(key: String): LanguageMapContentId = LanguageMapContentId(lm(key))

  /** The LLM grading of the prompt `key` in the solved task `taskKey`, see `gradedAnswer`. */
  private def llmGrading(taskKey: String, key: String): LlmHelp =
    LlmHelp(id(key), Some(id(taskKey + "Solution")), criteria = List(ContentForLlmInteraction(id(taskKey + "Criterion"), Map.empty)))

  /** The slides that build the source's chain figure block by block (`tools/dev/blockchain-chain-slides.py`). */
  private val ChainSlides = 5

  /** The source's rule: a block is valid when its hash starts with four zeros. */
  val sourceZeros = 4
  /** Task 5.7 enters the first seven hut point transactions into the first four blocks. */
  val miningPracticeBlocks = 4
  /** Like the source's web simulation, the blocks start empty: the learners enter the hut points themselves. */
  val emptyChain: TeachingChain = TeachingChain(List.fill(5)(TeachingBlock("")))
  /** 16⁴ hashes, as a number or a power. */
  val averageAttempts: Seq[AcceptedAnswer] = Number(65536) +: AcceptedAnswer.spellings("16^4", "2^16")

  /** The source's flowchart: from the payer through the providers the learner enters to the recipient. */
  val paymentFlow = FlowChainInteraction(ElementId("blockchain-last-payment-flow-chain"),
    List(FlowChainPart.Fixed(WorkbookContent(id("paymentSender"))), FlowChainPart.Gap, FlowChainPart.Fixed(WorkbookContent(id("paymentRecipient")))),
    List(id("lastPaymentHint1"), id("lastPaymentHint2")))
  val claimsTable = AnswerTableInteraction(ElementId("blockchain-claims-table"), id("claimsTitle"),
    List("anonymous", "fast", "decentralized", "ownClaim", "ownClaim").map(id),
    List("claimExplanation", "claimResearch", "claimLater").map(id),
    List.fill(5)(List.fill(3)(EditableTableCell())), rowHeader = Some(id("claim")))
  val paymentComparison = AnswerTableInteraction(ElementId("blockchain-payment-comparison"), id("paymentComparisonTitle"),
    List(id("cash"), id("onlinePayment")), List(id("advantages"), id("disadvantages")), List.fill(2)(List.fill(2)(EditableTableCell())),
    hintCards = List(id("cashOrOnlineHint")))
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
    balancePeople.map(person => List(EditableTableCell(Some(List(Number(BigDecimal(sourceBalances(person)))))))))
  val storageComparison = AnswerTableInteraction(ElementId("blockchain-ledger-storage"), id("storageTitle"),
    List(id("proposalGuard"), id("proposalCopies")), List(id("advantages"), id("disadvantages")), List.fill(2)(List.fill(2)(EditableTableCell())),
    rowHeader = Some(id("proposal")), hintCards = List("ledgerProposalsHint1", "ledgerProposalsHint2", "ledgerProposalsHint3").map(id))
  val bitcoinLedger = AnswerTableInteraction(ElementId("blockchain-bitcoin-ledger"), id("bitcoinLedgerTitle"),
    List(id("signing"), id("storing")), List(id("hutPoints"), id("bitcoin")),
    List("signingHut", "storingHut").map(key => List(FixedTableCell(id(key)), EditableTableCell())), hintCards = List(id("hutPointsVsBitcoinHint")))
  val timonEntries = AnswerTableInteraction(ElementId("blockchain-timon-entries"), id("timonTitle"),
    List(id("entry07"), id("entry08")), List(id("from"), id("to"), id("points")), List.fill(2)(List.fill(3)(EditableTableCell())))
  val bitcoinPrivacy = AnswerTableInteraction(ElementId("blockchain-bitcoin-privacy"), id("bitcoinPrivacyTitle"),
    List(id("anonymizing"), id("acquiring")), List(id("hutPoints"), id("bitcoin")),
    List("anonymizingHut", "acquiringHut").map(key => List(FixedTableCell(id(key)), EditableTableCell())), hintCards = List(id("bitcoinPseudonymsHint")))
  val sourceInputs: Seq[Int] = List(42, 99, 13)
  val hashTable = AnswerTableInteraction(ElementId("blockchain-hash-table"), id("hashTableTitle"),
    sourceInputs.map(n => id(s"number$n")), List(id("square"), id("hash")),
    sourceInputs.map(n => {
      val result = SquareMiddleHash.calculate(BigInt(n))
      List(EditableTableCell(Some(List(Number(BigDecimal(result.square))))), EditableTableCell(Some(List(Spelling(result.hash)))))
    }), rowHeader = Some(id("inputNumber")))
}
