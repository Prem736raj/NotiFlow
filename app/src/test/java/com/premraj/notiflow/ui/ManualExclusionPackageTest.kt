package com.premraj.notiflow.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ManualExclusionPackageTest {
    @Test
    fun partialNamesAreNotOfferedAsPackages() {
        listOf("", "chrome", "com.", ".example", "com..example", "com.example-app", "com.example app")
            .forEach { assertFalse(it, isManualExclusionPackage(it)) }
    }

    @Test
    fun qualifiedNamesAndAndroidFrameworkPackageAreAccepted() {
        listOf("com.android.chrome", "org.example.app2", "com.example.my_app", "android")
            .forEach { assertTrue(it, isManualExclusionPackage(it)) }
    }
}
