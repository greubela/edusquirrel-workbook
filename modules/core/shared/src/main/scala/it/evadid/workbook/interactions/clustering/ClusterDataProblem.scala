package it.evadid.workbook.interactions.clustering

import it.evadid.core.datastructures.language.MessageText
import it.evadid.vm.conversion.layer.Messages

/** Why a text holds no data set ([[ClusterData.fromCsv]]); its [[text]] is the entry `Message-ClusterData-<case>`. */
enum ClusterDataProblem {
  case Empty
  /** The line is neither two numbers nor, as the first one, two axis names. */
  case NotAPoint(line: String)
  /** The first line is no header with two axis names. */
  case NotTwoNames(line: String)
  case TooManyPoints

  def text: MessageText = this match {
    case Empty => Messages("ClusterData-Empty")
    case NotAPoint(line) => Messages("ClusterData-NotAPoint", Messages.code(line))
    case NotTwoNames(line) => Messages("ClusterData-NotTwoNames", Messages.code(line))
    case TooManyPoints => Messages("ClusterData-TooManyPoints", Messages.number(ClusterData.maxPoints))
  }
}
