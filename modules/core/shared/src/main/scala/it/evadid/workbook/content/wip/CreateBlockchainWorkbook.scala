package it.evadid.workbook.content.wip

import it.evadid.workbook.session.user.UserId
import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.abstractions.ElementId

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.session.user.User
import it.evadid.workbook.content.WorkbookFactory
import it.evadid.workbook.interactions.blockchain.*
import it.evadid.workbook.interactions.table.*
import it.evadid.workbook.elements.structure.Workbook

/** Adaptation of learner activities through p. 29; content-equivalence review remains outstanding. */
case class CreateBlockchainWorkbook() extends WorkbookFactory {
  override val workbookId = WorkbookId("workbookBlockchain")

  private def id(key: String) = LanguageMapContentId(s"blockchainWorkbook/$key")

  private def reflections(keys: String*) = reflectionPrompts("blockchainWorkbook", "blockchain", keys)

  override def createWorkbook: Workbook = workbook("blockchainWorkbook/title", List(
    section(ElementId("blockchain-introduction"), "blockchainWorkbook/introTitle", List(container(ElementId("blockchain-claims-research"), "blockchainWorkbook/introTitle", List(
      contentDisplay(ElementId("blockchain-video-task"), "blockchainWorkbook/videoTask"), createTextInput(ElementId("blockchain-video-summary")),
      contentDisplay(ElementId("blockchain-video-opinion-question"), "blockchainWorkbook/videoOpinion"), createTextInput(ElementId("blockchain-video-opinion")),
      contentDisplay(ElementId("blockchain-claims-task"), "blockchainWorkbook/claimsTask"), CreateBlockchainWorkbook.claimsTable
    )))),
    section(ElementId("blockchain-trust"), "blockchainWorkbook/trustTitle", List(container(ElementId("blockchain-whom-to-trust"), "blockchainWorkbook/trustTitle",
      reflections("photoStorage", "cloudFailure", "cloudLikelihood", "cloudTrust", "paymentRoute") ++ List(
        contentDisplay(ElementId("payment-comparison-task"), "blockchainWorkbook/paymentComparisonTask"), CreateBlockchainWorkbook.paymentComparison
      ) ++ reflections("thirdPartyTask") ++ List(
        contentDisplay(ElementId("payment-arguments-task"), "blockchainWorkbook/paymentArgumentsTask"), CreateBlockchainWorkbook.paymentArguments
      )))),
    section(ElementId("blockchain-ledger"), "blockchainWorkbook/ledgerTitle", List(container(ElementId("blockchain-keeping-ledger"), "blockchainWorkbook/ledgerTitle", List(
      contentDisplay(ElementId("ledger-history"), "blockchainWorkbook/ledgerHistory"),
      contentDisplay(ElementId("ledger-balance-task"), "blockchainWorkbook/balanceTask"), CreateBlockchainWorkbook.balanceTable
    ) ++ reflections("derivedBalances") ++ List(
      contentChoice(ElementId("blockchain-ledger-overspend"), id("overspendTask"), List(id("transferYes"), id("transferNo")), expected = Some(List(1)))
    ) ++ reflections("overspendReason", "ledgerFraud", "signedLedger") ++ List(
      contentDisplay(ElementId("ledger-storage-task"), "blockchainWorkbook/storageTask"), CreateBlockchainWorkbook.storageComparison
    ) ++ reflections("ledgerTrust", "decentralizedReassessment") ++ List(
      contentDisplay(ElementId("bitcoin-ledger-task"), "blockchainWorkbook/bitcoinLedgerTask"), CreateBlockchainWorkbook.bitcoinLedger
    )))),
    section(ElementId("blockchain-privacy"), "blockchainWorkbook/privacyTitle", List(container(ElementId("blockchain-pseudonyms"), "blockchainWorkbook/privacyTitle", List(
      contentDisplay(ElementId("pseudonym-history"), "blockchainWorkbook/pseudonymHistory")
    ) ++ reflections("pseudonymOpinion", "timonEntry", "identityLeak") ++ List(
      contentDisplay(ElementId("bitcoin-privacy-task"), "blockchainWorkbook/bitcoinPrivacyTask"), CreateBlockchainWorkbook.bitcoinPrivacy
    ) ++ reflections("bitcoinIdentity", "bankPrivacy", "anonymousReassessment")))),
    section(ElementId("blockchain-square-middle"), "blockchainWorkbook/hashTitle", List(container(ElementId("square-middle-hashing"), "blockchainWorkbook/hashTitle", List(
      contentDisplay(ElementId("square-middle-hash-explanation"), "blockchainWorkbook/hashExplanation"),
      contentDisplay(ElementId("hash-boundary-question"), "blockchainWorkbook/boundaryTask"), createTextInput(ElementId("blockchain-hash-boundary")),
      SquareMiddleHashInteraction(ElementId("blockchain-hash-explore"), LanguageMapContentId("blockchainWorkbook/exploreTitle"),
        initial = SquareMiddleHashAnswer("57", "23")),
      contentDisplay(ElementId("hash-table-task"), "blockchainWorkbook/hashTableTask"), CreateBlockchainWorkbook.hashTable,
      SquareMiddleHashInteraction(ElementId("blockchain-hash-collision"), LanguageMapContentId("blockchainWorkbook/collisionTitle"), FindHashCollision()),
      SquareMiddleHashInteraction(ElementId("blockchain-hash-preimage-22"), LanguageMapContentId("blockchainWorkbook/preimage22Title"), FindHashPreimage("22")),
      SquareMiddleHashInteraction(ElementId("blockchain-hash-preimage-77"), LanguageMapContentId("blockchainWorkbook/preimage77Title"), FindHashPreimage("77")),
      contentDisplay(ElementId("hash-reflection-question"), "blockchainWorkbook/hashReflection"), createTextInput(ElementId("blockchain-hash-reflection"))
    )))),
    section(ElementId("blockchain-sha256"), "blockchainWorkbook/shaTitle", List(container(ElementId("sha256-hashing"), "blockchainWorkbook/shaTitle", List(
      contentDisplay(ElementId("sha256-explanation"), "blockchainWorkbook/shaExplanation"),
      Sha256Interaction(ElementId("blockchain-sha-compare"), id("shaCompareTitle"), initial = Sha256Answer("Informatik", "informatik"))
    ) ++ reflections("shaTextEncoding", "shaHexadecimal", "shaAvalanche") ++ List(
      contentDisplay(ElementId("sha256-space-task"), "blockchainWorkbook/shaSpaceTask"), CreateBlockchainWorkbook.hashSpaceTable,
      Sha256Interaction(ElementId("blockchain-sha-prefix-one"), id("shaPrefixOneTitle"), FindSha256Prefix(1))
    ) ++ reflections("shaDifficultyReflection") ++ List(
      instructionCollapsibleHint(ElementId("sha256-difficulty-hint"), "blockchainWorkbook/shaDifficultyHintTitle", "blockchainWorkbook/shaDifficultyHint"),
      Sha256Interaction(ElementId("blockchain-sha-prefix-two"), id("shaPrefixTwoTitle"), FindSha256Prefix(2))
    )))),
    section(ElementId("blockchain-proof-of-work"), "blockchainWorkbook/powTitle", List(container(ElementId("linked-blocks-proof-of-work"), "blockchainWorkbook/powTitle",
      reflections("powConflictingCopies", "powOtherConflict", "powProposals") ++ List(
        contentDisplay(ElementId("proof-of-work-explanation"), "blockchainWorkbook/powExplanation"), CreateBlockchainWorkbook.sourceChainInteraction
      ) ++ reflections("powBlockCapacity", "powGenesis", "powReadOnlyFields", "powPropagation", "powColors", "powMining", "powPrefixConnection",
        "powTamper", "powRepair") ++ List(
        contentDisplay(ElementId("proof-of-work-expected-task"), "blockchainWorkbook/powExpectedTask"), CreateBlockchainWorkbook.miningArithmetic,
        instructionCollapsibleHint(ElementId("proof-of-work-expected-hint"), "blockchainWorkbook/powExpectedHintTitle", "blockchainWorkbook/powExpectedHint"),
        contentDisplay(ElementId("proof-of-work-four-zeros-task"), "blockchainWorkbook/powFourZerosTask"),
        BlockchainInteraction(ElementId("blockchain-four-zero-lab"), id("powFourZerosTitle"), CreateBlockchainWorkbook.sourceChain, 4)
      ) ++ reflections("powAverage", "powLongest", "powRewrite", "powAttackGuess", "powAttackResearch")
    ))),
    section(ElementId("blockchain-energy"), "blockchainWorkbook/energyTitle", List(container(ElementId("mining-resource-costs"), "blockchainWorkbook/energyTitle", List(
      contentDisplay(ElementId("energy-explorer-task"), "blockchainWorkbook/energyExplorerTask"), CreateBlockchainWorkbook.blockResearch
    ) ++ reflections("energyRewardChange", "energyFees", "energyIncentive") ++ List(
      contentDisplay(ElementId("energy-historical-task"), "blockchainWorkbook/energyHistoricalTask"), CreateBlockchainWorkbook.resourceConversions
    ) ++ reflections("energyElectricityComparison", "energyCarbonComparison", "energyWaterComparison", "energyDifficultyOld",
      "energyPopularity", "energyCostEffect") ++ List(
      contentDisplay(ElementId("energy-arithmetic-task"), "blockchainWorkbook/energyArithmeticTask"), CreateBlockchainWorkbook.energyArithmetic
    ) ++ reflections("energyThroughputProblem", "energySpeedReassessment", "energyEverydayComparison", "energyPaymentResearch")))),
    section(ElementId("blockchain-conclusion"), "blockchainWorkbook/conclusionTitle", List(container(ElementId("blockchain-reassess-claims"), "blockchainWorkbook/conclusionTitle", List(
      contentDisplay(ElementId("blockchain-final-claims-task"), "blockchainWorkbook/finalClaimsTask"), CreateBlockchainWorkbook.finalClaims
    ) ++ reflections("energyFinalJudgment") ++ List(contentDisplay(ElementId("blockchain-outlook"), "blockchainWorkbook/outlook")))))
  ), User("Till Favier", UserId("author-blockchain-till-favier"), ""))
}

object CreateBlockchainWorkbook {
  private def id(key: String) = LanguageMapContentId(s"blockchainWorkbook/$key")

  val claimsTable = AnswerTableInteraction(ElementId("blockchain-claims"), id("claimsTitle"),
    List(id("claim1"), id("claim2"), id("claim3"), id("own1"), id("own2")),
    List(id("claim"), id("explanation"), id("assessment")),
    List("anonymous", "fast", "decentralized").map(key =>
      List(FixedTableCell(id(key)), EditableTableCell(), EditableTableCell())) ++
      List.fill(2)(List.fill(3)(EditableTableCell())))
  val sourceInputs: Seq[Int] = List(42, 99, 13)
  val hashSpaceTable = AnswerTableInteraction(ElementId("blockchain-sha-space"), id("shaSpaceTitle"),
    List(id("sha256Bits")), List(id("shaPossibleOutputs")),
    List(List(EditableTableCell(Some(List("2^256", "2**256", "2²⁵⁶", BigInt(2).pow(256).toString))))))
  val participants = List("Anna", "Lukas", "Sara", "Tom")
  val sourceTransfers = List(
    LedgerTransfer("Anna", "Lukas", 4), LedgerTransfer("Lukas", "Sara", 6), LedgerTransfer("Sara", "Tom", 2),
    LedgerTransfer("Anna", "Tom", 5), LedgerTransfer("Anna", "Sara", 1), LedgerTransfer("Tom", "Lukas", 12))
  private val pseudonyms = Map("Anna" -> "Krümelmonster", "Lukas" -> "Elmo", "Sara" -> "Oskar", "Tom" -> "Bert")
  val sourceRecords: Seq[String] = "00: Krümelmonster, Elmo, Oskar und Bert erhalten je 10 HP." ::
    sourceTransfers.zipWithIndex.map((transfer, index) =>
      s"0${index + 1}: ${pseudonyms(transfer.sender)} → ${pseudonyms(transfer.recipient)}: ${transfer.amount} HP")
  val sourceChain = TeachingChain(sourceRecords.grouped(2).map(records => TeachingBlock(records.mkString("\n"))).toList)
  val sourceChainInteraction = BlockchainInteraction(ElementId("blockchain-source-chain"), id("powSimulatorTitle"), sourceChain)
  val miningArithmetic = AnswerTableInteraction(ElementId("blockchain-mining-arithmetic"), id("powExpectedTitle"),
    List(id("powFourZeroAttempts"), id("powGroupPages")), List(id("powExpectedValue")), List(
      List(EditableTableCell(Some(List("65536", "65,536", "65 536", "16^4", "2^16")))),
      List(EditableTableCell(Some(List("2.44140625", "2,44140625", "160000/65536", "625/256"))))))
  val energyScenario = MiningEnergyEstimate(MiningEnergyEstimate.terawattHoursToKilowattHours(BigDecimal(173)), 4000, 600)

  private def decimalAnswer(value: BigDecimal): EditableTableCell = {
    val rounded = MiningEnergyEstimate.rounded(value)
    EditableTableCell(Some(List(rounded, rounded.replace('.', ','))))
  }

  val resourceConversions = AnswerTableInteraction(ElementId("blockchain-resource-conversions"), id("energyConversionTitle"),
    List(id("energyTwh"), id("energyMegatonnes"), id("energyWaterVolume")), List(id("energyConverted")), List(
      List(EditableTableCell(Some(List(MiningEnergyEstimate.terawattHoursToKilowattHours(BigDecimal(173)).toBigInt.toString)))),
      List(EditableTableCell(Some(List(MiningEnergyEstimate.megatonnesToKilograms(BigDecimal(86)).toBigInt.toString)))),
      List(EditableTableCell(Some(List(MiningEnergyEstimate.cubicKilometresToLitres(BigDecimal("1.65")).toBigInt.toString))))))
  val energyArithmetic = AnswerTableInteraction(ElementId("blockchain-energy-arithmetic"), id("energyArithmeticTitle"),
    List(id("energyBlocksYear"), id("energyTransactionsYear"), id("energyTransactionsSecond"), id("energyAllocation")),
    List(id("energyValue")), List(
      List(EditableTableCell(Some(List(energyScenario.blocksPerYear.toBigInt.toString)))),
      List(EditableTableCell(Some(List(energyScenario.transactionsPerYear.toBigInt.toString)))),
      List(decimalAnswer(energyScenario.transactionsPerSecond)), List(decimalAnswer(energyScenario.allocatedKilowattHoursPerTransaction))))
  val blockResearch = AnswerTableInteraction.editable(ElementId("blockchain-block-research"), "blockchainWorkbook", "energyResearchTitle", List("energyLatest", "energyGenesis"),
    List("energyHeight", "energyHashZeros", "energyReward", "energyTransactions", "energySourceDate"))
  val finalClaims = AnswerTableInteraction.editable(ElementId("blockchain-final-claims"), "blockchainWorkbook", "finalClaimsTitle",
    List("anonymous", "fast", "decentralized", "own1", "own2"), List("finalAssessment", "finalEvidence"))
  val sourceBalances: Map[String, BigInt] = TeachingLedger.calculate(participants.map(_ -> BigInt(10)).toMap, sourceTransfers)
    .fold(error => throw new IllegalArgumentException(s"Invalid source ledger: $error"), identity)
  val balanceTable = AnswerTableInteraction(ElementId("blockchain-ledger-balances"), id("balanceTitle"),
    participants.map(name => id(s"person$name")), List(id("balance")),
    participants.map(name => List(EditableTableCell(Some(List(sourceBalances(name).toString))))))

  val paymentComparison = AnswerTableInteraction.editable(ElementId("blockchain-payment-comparison"), "blockchainWorkbook", "paymentComparisonTitle",
    List("cash", "onlinePayment"), List("advantages", "disadvantages"))
  val paymentArguments = AnswerTableInteraction.editable(ElementId("blockchain-payment-arguments"), "blockchainWorkbook", "paymentArgumentsTitle",
    List("buyerProtection", "privacy", "singleFailure", "terms", "forgottenPin"), List("effect", "reason"))
  val storageComparison = AnswerTableInteraction.editable(ElementId("blockchain-ledger-storage"), "blockchainWorkbook", "storageTitle",
    List("centralLedger", "distributedLedger"), List("advantages", "disadvantages"))
  val bitcoinLedger = AnswerTableInteraction.editable(ElementId("blockchain-bitcoin-ledger"), "blockchainWorkbook", "bitcoinLedgerTitle",
    List("signing", "storing"), List("bitcoinExplanation"))
  val bitcoinPrivacy = AnswerTableInteraction.editable(ElementId("blockchain-bitcoin-privacy"), "blockchainWorkbook", "bitcoinPrivacyTitle",
    List("pseudonyms", "acquiring"), List("bitcoinExplanation"))
  val hashTable = AnswerTableInteraction(ElementId("blockchain-hash-table"), id("hashTableTitle"),
    sourceInputs.map(n => id(s"number$n")), List(id("square"), id("hash")),
    sourceInputs.map(n => {
      val result = SquareMiddleHash.calculate(BigInt(n))
      List(EditableTableCell(Some(List(result.square.toString))), EditableTableCell(Some(List(result.hash))))
    }))
}
