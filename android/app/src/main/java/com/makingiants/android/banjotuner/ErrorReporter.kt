package com.makingiants.android.banjotuner

import com.google.firebase.crashlytics.FirebaseCrashlytics
import timber.log.Timber

/** Where handled failures go, so none is silent. */
fun interface ErrorReporter {
    fun report(
        during: String,
        error: Throwable,
    )
}

object CrashlyticsReporter : ErrorReporter {
    override fun report(
        during: String,
        error: Throwable,
    ) {
        Timber.w(error, during)
        FirebaseCrashlytics.getInstance().run {
            log(during)
            recordException(error)
        }
    }
}
