package com.example.smarthome.util

import android.util.Log

/** Обгортка над android.util.Log: безпечна для unit-тестів, без printStackTrace. */
object AppLog {
    fun d(tag: String, msg: String) {
        runCatching { Log.d(tag, msg) }
    }

    fun w(tag: String, msg: String, t: Throwable? = null) {
        runCatching { Log.w(tag, msg, t) }
    }

    fun e(tag: String, msg: String, t: Throwable? = null) {
        runCatching { Log.e(tag, msg, t) }
    }
}
