package com.example.security

import android.util.Log
import com.example.BuildConfig

/**
 * Logging front-end that always routes through [Redactor]. Verbose output is debug-build only;
 * warnings/errors stay available in release but are redacted.
 */
object SafeLog {
    fun d(tag: String, msg: String) {
        if (BuildConfig.DEBUG) runCatching { Log.d(tag, Redactor.text(msg)) }
    }

    fun i(tag: String, msg: String) {
        if (BuildConfig.DEBUG) runCatching { Log.i(tag, Redactor.text(msg)) }
    }

    fun w(tag: String, msg: String, t: Throwable? = null) {
        runCatching { Log.w(tag, Redactor.text(msg) + if (t != null) " | ${Redactor.throwable(t)}" else "") }
    }

    fun e(tag: String, msg: String, t: Throwable? = null) {
        runCatching { Log.e(tag, Redactor.text(msg) + if (t != null) " | ${Redactor.throwable(t)}" else "") }
    }
}
