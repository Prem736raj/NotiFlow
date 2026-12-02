package com.premraj.notiflow

/**
 * Marks explicit opt-in diagnostic or live-network instrumentation tests that require
 * dedicated runner arguments (for example `notiflowScale` or `protectionNetworkProbe`).
 * Gradle skips this annotation during default `connectedDebugAndroidTest` runs so AGP's
 * test reporter does not treat `AssumptionViolatedException` as a failure.
 */
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
annotation class OptInInstrumentationTest
