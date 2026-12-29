package com.makingiants.android.banjotuner

/** Mirrors FeatureFlags.swift. */
object FeatureFlags {
    /** To turn on, also move RECORD_AUDIO from the debug manifest to the main one. A var only so that tests can turn it on. */
    var micCheck = false
}
