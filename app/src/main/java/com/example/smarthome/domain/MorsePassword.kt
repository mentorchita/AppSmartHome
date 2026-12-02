package com.example.smarthome.domain

import com.example.smarthome.protocol.DeviceLimits

/** Чиста логіка введення пароля Морзе. Крапка — '.', тире — '-'. */
object MorsePassword {
    const val MAX_LENGTH = 16

    fun append(current: String, symbol: Char): String {
        if (symbol != '.' && symbol != '-') return current
        return if (current.length >= MAX_LENGTH) current else current + symbol
    }

    fun isCorrect(input: String, password: String = DeviceLimits.MORSE_PASSWORD): Boolean =
        input == password

    /** Для показу: '-' відображається як «—». */
    fun display(input: String): String = input.replace('-', '—')
}
