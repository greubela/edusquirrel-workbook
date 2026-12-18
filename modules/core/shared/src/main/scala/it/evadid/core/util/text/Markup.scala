package it.evadid.core.util.text

/** Escaping of text for HTML and XML. */
object Markup {

  /** `value` with `&`, `<`, `>`, `"` and `'` written as entities. XML's `&apos;` is the default; HTML that older
    * readers must understand passes `&#39;`.
    */
  def escape(value: String, apostrophe: String = "&apos;"): String =
    value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", apostrophe)
}
