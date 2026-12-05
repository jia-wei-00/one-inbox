package one.inbox.summary

/**
 * The JSON object inside a model's reply: from the first `{` to the last `}`, which drops code
 * fences and any prose around it. Without braces, the trimmed text (so parsing fails as usual).
 */
fun extractJsonObject(text: String): String {
    val start = text.indexOf('{')
    val end = text.lastIndexOf('}')
    return if (start >= 0 && end > start) text.substring(start, end + 1) else text.trim()
}
