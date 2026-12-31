package it.evadid.workbook.content.wip

import it.evadid.workbook.session.user.UserId
import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.abstractions.WorkbookElement

import it.evadid.workbook.session.user.User
import it.evadid.workbook.content.NativeEditionFactory
import it.evadid.workbook.elements.display.LabeledWorkbookElement.{StoryLabel, TeacherLabel, TermLabel}
import it.evadid.workbook.interactions.basic.TextInteraction.{ContentForLlmInteraction, LlmHelp, TextCheck}
import it.evadid.workbook.interactions.blockchain.*
import it.evadid.workbook.interactions.slideshow.Slideshow
import it.evadid.workbook.interactions.table.*
import it.evadid.workbook.abstractions.grading.AcceptedAnswer
import it.evadid.workbook.abstractions.grading.AcceptedAnswer.{Number, Spelling}
import it.evadid.core.datastructures.number.{BaseUnit, MeasureUnit, SiPrefix}
import it.evadid.workbook.interactions.flowChain.{FlowChainInteraction, FlowChainPart}
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.elements.structure.Workbook

/** The learner edition of Till Favier's Bitcoin workbook (`20260908WorkbookBitcoin.zip`), adopted one to one: one
  * section per chapter of the source (its introductory tasks are section 0, so the task numbers match the source's),
  * one box per task, the source's texts word for word, its help cards as hint cards and its suggested solutions as
  * teacher boxes; an LLM grades the free text answers of solved tasks against them (`gradedAnswer`). The external web
  * tools are replaced by the SHA-256 and blockchain interactions, the payment flowchart by a flowchart chain.
  * See [the workbook notes](docs/lookandfeel/workbooks/blockchain.md).
  */
case class CreateBlockchainWorkbook() extends NativeEditionFactory {

  import CreateBlockchainWorkbook.*

  override val workbookId = WorkbookId("workbookBlockchain")

  override protected def group: String = "blockchainWorkbook"

  override protected def idPrefix: String = "blockchain"

  /** The prompt `key` followed by its answer field, which an LLM grades by the criterion `<taskKey>Criterion` of the
    * solved task `taskKey` against the task's suggested solution. One criterion covers all parts of a task; the prompt
    * tells the LLM which part the field answers. */
  private def gradedAnswer(scope: String, taskKey: String, key: String, hints: String*): List[WorkbookElement] =
    List(text(scope, key), gradedField(scope, taskKey, key, hints*))

  /** The answer field of `gradedAnswer`, for prompts with more than their text before the field. */
  private def gradedField(scope: String, taskKey: String, key: String, hints: String*): WorkbookElement =
    answer(scope, key, hints = hints, llm = Some(LlmHelp(id(key), Some(id(taskKey + "Solution")),
      criteria = List(ContentForLlmInteraction(id(taskKey + "Criterion"), Map.empty)))))

  /** The prompt `key` followed by its answer field, checked against `accepted`. */
  private def checkedAnswer(scope: String, key: String, accepted: AcceptedAnswer*): List[WorkbookElement] =
    question(scope, key, Some(TextCheck(accepted)))

  /** A box of the source's `kind` (`entryTask`, `task` or `finalTask`), named after its topic `key`. */
  private def task(scope: String, key: String, kind: String, content: List[WorkbookElement]): WorkbookElement =
    box(scope, key, kind, content*)

  /** A task followed by the source's suggested solution `<key>Solution`, which only teachers see. */
  private def solvedTask(scope: String, key: String, kind: String, content: List[WorkbookElement]): WorkbookElement =
    task(scope, key, kind, content :+ info(scope, s"$key-solution", "solutionTitle", s"${key}Solution", TeacherLabel))

  /** A blue box of the source (term, concept or example): its title `<key>Title` above the text `key`. */
  private def term(scope: String, key: String): WorkbookElement = info(scope, key, s"${key}Title", key)

  /** A story box of the source: a passage of the hut points story. */
  private def story(scope: String, key: String): WorkbookElement = info(scope, key, "storyTitle", key, StoryLabel)

  override def createWorkbook: Workbook = workbook(group + "/title", List(intro, trust, ledger, privacy, hash, pow, energy, summary),
    User("Till Favier", UserId("author-blockchain-till-favier"), ""))

  private def intro = {
    val s = "intro"
    section(s, task(s, "video", "entryTask", text(s, "video") :: question(s, "videoCore") ++ question(s, "videoConvincing")),
      text(s, "claimsIntro"),
      solvedTask(s, "claims", "entryTask", List(text(s, "claims"), claimsTable)))
  }

  private def trust = {
    val s = "trust"
    section(s, text(s, "trustSubtitle"),
      task(s, "photoStorage", "task", question(s, "photoStorage", hints = List("photoStorageHint"))),
      task(s, "cloudBankruptcy", "task", text(s, "cloudBankruptcy") :: question(s, "cloudBankruptcyPhotos") ++ question(s, "cloudBankruptcyRealistic")),
      task(s, "cloudTrust", "task", question(s, "cloudTrust", hints = List("cloudTrustReliance", "cloudTrustAdvantages"))),
      text(s, "moneyQuestion"), text(s, "moneyText"),
      solvedTask(s, "lastPayment", "task", text(s, "lastPayment") :: question(s, "lastPaymentHow") ++ List(text(s, "lastPaymentFlow"), paymentFlow)),
      solvedTask(s, "cashOrOnline", "task", List(text(s, "cashOrOnline"), paymentComparison)),
      text(s, "thirdPartyText"), term(s, "termThirdParty"), term(s, "thirdPartyExample"),
      solvedTask(s, "thirdPartyProsCons", "finalTask", List(text(s, "thirdPartyProsCons"), paymentArguments)),
      text(s, "section1End"))
  }

  private def ledger = {
    val s = "ledger"
    section(s, text(s, "ledgerSubtitle"), text(s, "ledgerIntro"), story(s, "ledgerStory"), term(s, "termLedger"),
      solvedTask(s, "hutBalances", "task", List(text(s, "hutBalances"), balanceTable)),
      solvedTask(s, "implicitTotals", "task", gradedAnswer(s, "implicitTotals", "implicitTotals")),
      solvedTask(s, "overspending", "task", gradedAnswer(s, "overspending", "overspending", "overspendingHint")),
      solvedTask(s, "ledgerCheating", "task", text(s, "ledgerCheating") :: text(s, "ledgerCheatingReminder") :: gradedField(s, "ledgerCheating", "ledgerCheating", "ledgerCheatingHint") :: Nil),
      solvedTask(s, "signedCheating", "task", gradedAnswer(s, "signedCheating", "signedCheating", "signedCheatingHint")),
      solvedTask(s, "ledgerProposals", "task", List(text(s, "ledgerProposals"), storageComparison)),
      task(s, "centralOrDecentral", "task", question(s, "centralOrDecentral", hints = List("centralOrDecentralHint"))),
      task(s, "decentralizedClaim", "task", List(text(s, "decentralizedClaim"))),
      solvedTask(s, "hutPointsVsBitcoin", "finalTask", List(text(s, "hutPointsVsBitcoin"), bitcoinLedger)),
      text(s, "section2End"))
  }

  private def privacy = {
    val s = "privacy"
    section(s, text(s, "privacySubtitle"), story(s, "privacyStory"),
      task(s, "pseudonymSense", "task", question(s, "pseudonymSense")),
      text(s, "pseudonymLedger"),
      solvedTask(s, "timonJoins", "task", List(text(s, "timonJoins"), text(s, "timonJoinsReminder"),
        gradedField(s, "timonJoins", "timonJoins", "timonJoinsHint"), timonEntries)),
      solvedTask(s, "timonAnonymity", "task", gradedAnswer(s, "timonAnonymity", "timonAnonymity", "timonAnonymityHint")),
      solvedTask(s, "bitcoinPseudonyms", "task", List(text(s, "bitcoinPseudonyms"), text(s, "bitcoinPseudonymsResearch"), bitcoinPrivacy)),
      solvedTask(s, "walletAnonymity", "task", gradedAnswer(s, "walletAnonymity", "walletAnonymity")),
      solvedTask(s, "bankPrivacy", "task", gradedAnswer(s, "bankPrivacy", "bankPrivacy")),
      task(s, "anonymityClaim", "finalTask", List(text(s, "anonymityClaim"))),
      text(s, "section3End"))
  }

  private def hash = {
    val s = "hash"
    section(s, text(s, "hashSubtitle"), text(s, "hashIntro"), term(s, "termHash"), text(s, "hashSimpler"), term(s, "squareMiddleExample"),
      solvedTask(s, "hashInputSize", "task", gradedAnswer(s, "hashInputSize", "hashInputSize")),
      solvedTask(s, "squareMiddlePractice", "task", List(text(s, "squareMiddlePractice"), hashTable)),
      solvedTask(s, "collisionSearch", "task", List(text(s, "collisionSearch"),
        SquareMiddleHashInteraction(eid(s, "collision"), id("collisionTitle"), FindHashCollision()))),
      solvedTask(s, "preimageSearch", "task", text(s, "preimageSearch") :: List("22", "77").map(target =>
        SquareMiddleHashInteraction(eid(s, s"preimage-$target"), id(s"preimage${target}Title"), FindHashPreimage(target))) ++
        question(s, "preimageSearchApproach")),
      text(s, "shaIntro"), term(s, "termCryptoHash"), term(s, "termSha256"),
      solvedTask(s, "sha256Experiments", "task", text(s, "sha256Experiments") :: Sha256Interaction(eid(s, "sha-compare"), id("shaCompareTitle")) ::
        gradedAnswer(s, "sha256Experiments", "sha256ExperimentsText", "sha256ExperimentsTextHint") ++ gradedAnswer(s, "sha256Experiments", "sha256ExperimentsLetters", "sha256ExperimentsLettersHint") ++ gradedAnswer(s, "sha256Experiments", "sha256ExperimentsSimilar")),
      solvedTask(s, "sha256Count", "task", List(text(s, "sha256Count"), answer(s, "sha256Count",
        Some(TextCheck(AcceptedAnswer.spellings("2^256", "2**256", "2²⁵⁶", BigInt(2).pow(256).toString))), List("sha256CountHint")))),
      solvedTask(s, "shaZeroPrefix", "finalTask", text(s, "shaZeroPrefix") ::
        Sha256Interaction(eid(s, "sha-prefix-one"), id("shaPrefixOneTitle"), FindSha256Prefix(1)) :: gradedAnswer(s, "shaZeroPrefix", "shaZeroPrefixLonger")),
      text(s, "section4End"))
  }

  private def pow = {
    val s = "pow"
    section(s, text(s, "powSubtitle"), story(s, "powStory"),
      solvedTask(s, "annaDeletes", "task", text(s, "annaDeletes") :: gradedAnswer(s, "annaDeletes", "annaDeletesProblem") ++ gradedAnswer(s, "annaDeletes", "annaDeletesOther")),
      solvedTask(s, "copiesProposals", "task", gradedAnswer(s, "copiesProposals", "copiesProposals")),
      text(s, "powProblem"), term(s, "conceptPow"), text(s, "powAnalogy"), story(s, "powBlocksStory"),
      solvedTask(s, "bitcoinBlockSize", "task", checkedAnswer(s, "bitcoinBlockSize", Number(4000, 1000))),
      story(s, "powStructure"), Slideshow(eid(s, "chain-slides"), (1 to ChainSlides).map(i => text(s, f"chainSlide$i%02d"))),
      term(s, "termBlockchain"),
      solvedTask(s, "genesisPrevious", "task", gradedAnswer(s, "genesisPrevious", "genesisPrevious")),
      text(s, "nonceIntro"), term(s, "termNonce"), story(s, "nonceRule"),
      solvedTask(s, "simulationQuestions", "task", text(s, "simulationQuestions") :: BlockchainInteraction(eid(s, "simulation"), id("powSimulatorTitle"), emptyChain, sourceZeros) ::
        gradedAnswer(s, "simulationQuestions", "simulationQuestionsFields") ++ gradedAnswer(s, "simulationQuestions", "simulationQuestionsChanges") ++ gradedAnswer(s, "simulationQuestions", "simulationQuestionsColors") ++ question(s, "simulationQuestionsMine")),
      text(s, "miningIntro"), term(s, "termMining"),
      solvedTask(s, "miningAndHashes", "task", gradedAnswer(s, "miningAndHashes", "miningAndHashes")),
      solvedTask(s, "miningPractice", "task", text(s, "miningPractice") :: BlockchainInteraction(eid(s, "mining-lab"), id("powSimulatorTitle"), emptyChain, sourceZeros,
        MineChain(miningPracticeBlocks)) ::
        gradedAnswer(s, "miningPractice", "miningPracticeChange") ++ gradedAnswer(s, "miningPractice", "miningPracticeRepair") ++
        checkedAnswer(s, "miningPracticeAverage", averageAttempts*) ++ question(s, "miningPracticeAnna")),
      story(s, "powAnalogyBreaks"),
      solvedTask(s, "pagesPerDay", "task", checkedAnswer(s, "pagesPerDay", Number(BigDecimal("2.4"), BigDecimal("0.6")))),
      solvedTask(s, "averageOnly", "task", gradedAnswer(s, "averageOnly", "averageOnly")),
      story(s, "longestRule"),
      solvedTask(s, "longestLedger", "task", gradedAnswer(s, "longestLedger", "longestLedger")),
      solvedTask(s, "annaTampering", "task", gradedAnswer(s, "annaTampering", "annaTampering")),
      text(s, "powSummary"),
      solvedTask(s, "majorityAttack", "finalTask", text(s, "majorityAttack") :: question(s, "majorityAttackGuess") ++ gradedAnswer(s, "majorityAttack", "majorityAttackResearch")),
      text(s, "section5End"))
  }

  private def energy = {
    val s = "energy"
    section(s, solvedTask(s, "blockExplorer", "task", text(s, "blockExplorer") :: question(s, "blockExplorerLatest") ++ gradedAnswer(s, "blockExplorer", "blockExplorerGenesis")),
      term(s, "termReward"),
      solvedTask(s, "blockReward", "task", question(s, "blockReward") ++ (term(s, "termCoinbase") :: gradedAnswer(s, "blockReward", "blockRewardDifference")) ++ gradedAnswer(s, "blockReward", "blockRewardExact")),
      solvedTask(s, "rewardPurpose", "task", gradedAnswer(s, "rewardPurpose", "rewardPurpose")),
      text(s, "miningEnergy"),
      solvedTask(s, "energyComparison", "task", text(s, "energyComparison") :: gradedAnswer(s, "energyComparison", "energyComparisonElectricity") ++ gradedAnswer(s, "energyComparison", "energyComparisonCarbon") ++ gradedAnswer(s, "energyComparison", "energyComparisonWater")),
      solvedTask(s, "difficulty", "task", text(s, "difficulty") :: gradedAnswer(s, "difficulty", "difficultyOld") ++ gradedAnswer(s, "difficulty", "difficultyPopularity") ++ gradedAnswer(s, "difficulty", "difficultyEnergy")),
      solvedTask(s, "throughput", "task", text(s, "throughput") :: checkedAnswer(s, "throughputPerSecond", Number(7, 1)) ++ gradedAnswer(s, "throughput", "throughputProblem")),
      task(s, "speedClaim", "task", List(text(s, "speedClaim"))),
      solvedTask(s, "transactionEnergy", "task", text(s, "transactionEnergy") :: checkedAnswer(s, "transactionEnergyEstimate", Number(820, 80, Some(MeasureUnit(Some(SiPrefix.Kilo), BaseUnit.WattHour)))) ++ gradedAnswer(s, "transactionEnergy", "transactionEnergyEveryday") ++ gradedAnswer(s, "transactionEnergy", "transactionEnergyClassic")),
      task(s, "energyJustified", "finalTask", question(s, "energyJustified")))
  }

  private def summary = {
    val s = "summary"
    section(s, text(s, "summary"), text(s, "outlook"))
  }

  /** The source's flowchart: from the payer through the providers the learner enters to the recipient. */
  private val paymentFlow = FlowChainInteraction(eid("trust", "last-payment-flow-chain"),
    List(FlowChainPart.Fixed(WorkbookContent(id("paymentSender"))), FlowChainPart.Gap, FlowChainPart.Fixed(WorkbookContent(id("paymentRecipient")))),
    List(id("lastPaymentHint1"), id("lastPaymentHint2")))
  private val claimsTable = AnswerTableInteraction(eid("intro", "claims-table"), id("claimsTitle"),
    List("anonymous", "fast", "decentralized", "ownClaim", "ownClaim").map(id),
    List("claimExplanation", "claimResearch", "claimLater").map(id),
    List.fill(5)(List.fill(3)(EditableTableCell())), rowHeader = Some(id("claim")))
  private val paymentComparison = AnswerTableInteraction(eid("trust", "payment-comparison"), id("paymentComparisonTitle"),
    List(id("cash"), id("onlinePayment")), List(id("advantages"), id("disadvantages")), List.fill(2)(List.fill(2)(EditableTableCell())),
    hintCards = List(id("cashOrOnlineHint")))
  /** The source's example, buyer protection, is filled in. */
  private val paymentArguments = AnswerTableInteraction(eid("trust", "third-party-aspects"), id("paymentArgumentsTitle"),
    List("buyerProtection", "privacy", "singleFailure", "terms", "forgottenPin").map(id), List(id("thirdPartyRating"), id("reason")),
    List(FixedTableCell(id("advantage")), FixedTableCell(id("buyerProtectionReason"))) :: List.fill(4)(List.fill(2)(EditableTableCell())))
  /** Task 2.1 asks for Anna's and Tom's balances. */
  private val balanceTable = AnswerTableInteraction(eid("ledger", "balances-anna-tom"), id("balanceTitle"),
    balancePeople.map(person => id(s"person$person")), List(id("balance")),
    balancePeople.map(person => List(EditableTableCell(Some(List(Number(BigDecimal(sourceBalances(person)))))))))
  private val storageComparison = AnswerTableInteraction(eid("ledger", "storage"), id("storageTitle"),
    List(id("proposalGuard"), id("proposalCopies")), List(id("advantages"), id("disadvantages")), List.fill(2)(List.fill(2)(EditableTableCell())),
    rowHeader = Some(id("proposal")), hintCards = List("ledgerProposalsHint1", "ledgerProposalsHint2", "ledgerProposalsHint3").map(id))
  private val bitcoinLedger = AnswerTableInteraction(eid("ledger", "bitcoin-ledger"), id("bitcoinLedgerTitle"),
    List(id("signing"), id("storing")), List(id("hutPoints"), id("bitcoin")),
    List("signingHut", "storingHut").map(key => List(FixedTableCell(id(key)), EditableTableCell())), hintCards = List(id("hutPointsVsBitcoinHint")))
  private val timonEntries = AnswerTableInteraction(eid("privacy", "timon-entries"), id("timonTitle"),
    List(id("entry07"), id("entry08")), List(id("from"), id("to"), id("points")), List.fill(2)(List.fill(3)(EditableTableCell())))
  private val bitcoinPrivacy = AnswerTableInteraction(eid("privacy", "bitcoin-privacy"), id("bitcoinPrivacyTitle"),
    List(id("anonymizing"), id("acquiring")), List(id("hutPoints"), id("bitcoin")),
    List("anonymizingHut", "acquiringHut").map(key => List(FixedTableCell(id(key)), EditableTableCell())), hintCards = List(id("bitcoinPseudonymsHint")))
  private val hashTable = AnswerTableInteraction(eid("hash", "table"), id("hashTableTitle"),
    sourceInputs.map(n => id(s"number$n")), List(id("square"), id("hash")),
    sourceInputs.map(n => {
      val result = SquareMiddleHash.calculate(BigInt(n))
      List(EditableTableCell(Some(List(Number(BigDecimal(result.square))))), EditableTableCell(Some(List(Spelling(result.hash)))))
    }), rowHeader = Some(id("inputNumber")))
}

object CreateBlockchainWorkbook {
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
  val participants = List("Anna", "Lukas", "Sara", "Tom")
  val sourceTransfers = List(
    LedgerTransfer("Anna", "Lukas", 4), LedgerTransfer("Lukas", "Sara", 6), LedgerTransfer("Sara", "Tom", 2),
    LedgerTransfer("Anna", "Tom", 5), LedgerTransfer("Anna", "Sara", 1), LedgerTransfer("Tom", "Lukas", 12))
  val sourceBalances: Map[String, BigInt] = TeachingLedger.calculate(participants.map(_ -> BigInt(10)).toMap, sourceTransfers)
    .fold(error => throw new IllegalArgumentException(s"Invalid source ledger: $error"), identity)
  private val balancePeople = List("Anna", "Tom")
  val sourceInputs: Seq[Int] = List(42, 99, 13)
}
