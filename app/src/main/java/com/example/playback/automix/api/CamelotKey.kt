package com.example.playback.automix.api

@JvmInline
value class CamelotKey(val code: String) {
    val number: Int
        get() = code.filter { it.isDigit() }.toIntOrNull() ?: 0

    val letter: Char
        get() = code.lastOrNull { it.isLetter() }?.uppercaseChar() ?: '?'

    val isMinor: Boolean get() = letter == 'A'
    val isMajor: Boolean get() = letter == 'B'
    val isValid: Boolean get() = number in 1..12 && (letter == 'A' || letter == 'B')

    override fun toString(): String = if (isValid) "${number}$letter" else "UNKNOWN"

    companion object {
        val UNKNOWN = CamelotKey("?")
    }
}
