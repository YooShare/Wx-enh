package org.json

class JSONArray(raw: String = "") {
    private val values = mutableListOf<String>()

    init {
        Regex("\"((?:\\\\.|[^\"\\\\])*)\"").findAll(raw).forEach { match ->
            values += match.groupValues[1]
                .replace("\\\\\"", "\"")
                .replace("\\\\\\\\", "\\\\")
        }
    }

    fun length(): Int = values.size

    fun optString(index: Int): String = values.getOrNull(index).orEmpty()

    fun put(value: String): JSONArray {
        values += value
        return this
    }

    override fun toString(): String = values.joinToString(prefix = "[", postfix = "]") {
        "\"" + it.replace("\\\\", "\\\\\\\\").replace("\"", "\\\\\"") + "\""
    }
}
