package com.copy.account.util

import org.junit.Assert.assertEquals
import org.junit.Test

class AccountNameTest {

    @Test
    fun no_conflict_returns_trimmed() {
        assertEquals("GitHub", uniqueAccountName("  GitHub  ", setOf("GitLab")))
    }

    @Test
    fun conflict_appends_suffix() {
        assertEquals("GitHub 2", uniqueAccountName("GitHub", setOf("GitHub")))
        assertEquals("GitHub 3", uniqueAccountName("GitHub", setOf("GitHub", "GitHub 2")))
    }

    @Test
    fun conflict_case_insensitive() {
        assertEquals("github 2", uniqueAccountName("github", setOf("GITHUB")))
        assertEquals("GitHub 3", uniqueAccountName("GitHub", setOf("github", "GITHUB 2")))
    }

    @Test
    fun skips_occupied_suffixes() {
        assertEquals("X 4", uniqueAccountName("X", setOf("x", "X 2", "x 3")))
    }

    @Test
    fun blank_returns_blank() {
        assertEquals("", uniqueAccountName("   ", setOf("a")))
    }
}
