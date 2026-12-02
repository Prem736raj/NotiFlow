package com.premraj.notiflow.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListenerAccessTest {
    private val packageName = "com.example.notiflow"
    private val className = "com.example.notiflow.service.Listener"

    @Test
    fun matchesFullAndShortComponentNamesInList() {
        assertTrue(containsEnabledListener("other/other.Listener:$packageName/$className", packageName, className))
        assertTrue(containsEnabledListener("$packageName/.service.Listener:other/other.Listener", packageName, className))
    }

    @Test
    fun rejectsMissingDifferentAndMalformedComponents() {
        for (value in listOf(null, "", "$packageName/.service.Other", "${packageName}x/.service.Listener", "$packageName/.service.Listener/extra", "${packageName.uppercase()}/$className")) {
            assertFalse("Unexpected match for $value", containsEnabledListener(value, packageName, className))
        }
    }

    @Test
    fun matchesFullClassNameOutsideApplicationPackage() {
        assertTrue(containsEnabledListener("$packageName/org.example.Listener", packageName, "org.example.Listener"))
        assertFalse(containsEnabledListener("$packageName/.Listener", packageName, "org.example.Listener"))
    }
}
