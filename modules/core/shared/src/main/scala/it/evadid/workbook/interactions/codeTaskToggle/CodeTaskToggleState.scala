package it.evadid.workbook.interactions.codeTaskToggle

import upickle.default.*

case class CodeTaskToggleState(
    isBeginnerMode: Boolean,
    advancedCode: String
) derives ReadWriter

