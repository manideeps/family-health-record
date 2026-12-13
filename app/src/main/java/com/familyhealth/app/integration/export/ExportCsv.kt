package com.familyhealth.app.integration.export

/** Spreadsheet-safe CSV cells; neutralizes formula prefixes. */
object ExportCsv {
    fun row(values: List<Any?>): String = values.joinToString(",") { cell(it) }

    fun table(headers: List<String>, rows: List<List<Any?>>): String =
        (listOf(headers) + rows).joinToString("\r\n", postfix = "\r\n") { row(it) }

    fun cell(value: Any?): String {
        var text = value?.toString().orEmpty()
        if (value is String && text.trimStart().firstOrNull() in listOf('=', '+', '-', '@')) text = "'$text"
        return "\"${text.replace("\"", "\"\"")}\""
    }
}
