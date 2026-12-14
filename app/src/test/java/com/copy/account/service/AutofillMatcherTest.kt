package com.copy.account.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutofillMatcherTest {

    @Test
    fun exact_match() {
        assertTrue(AutofillMatcher.matchesWebDomain("example.com", "example.com"))
    }

    @Test
    fun subdomain_matches() {
        assertTrue(AutofillMatcher.matchesWebDomain("mail.example.com", "example.com"))
        assertTrue(AutofillMatcher.matchesWebDomain("a.b.example.com", "example.com"))
    }

    @Test
    fun phishing_prefix_does_not_match() {
        assertFalse(AutofillMatcher.matchesWebDomain("evilexample.com", "example.com"))
        assertFalse(AutofillMatcher.matchesWebDomain("example.com.evil.co", "example.com.evil.com"))
    }

    @Test
    fun suffix_lookalike_does_not_match() {
        assertFalse(AutofillMatcher.matchesWebDomain("example.com.evil.com", "example.com"))
        assertFalse(AutofillMatcher.matchesWebDomain("evil-example.com", "example.com"))
    }

    @Test
    fun case_insensitive() {
        assertTrue(AutofillMatcher.matchesWebDomain("EXAMPLE.com", "example.COM"))
        assertFalse(AutofillMatcher.matchesWebDomain("EvilExample.com", "example.com"))
    }

    @Test
    fun blank_returns_false() {
        assertFalse(AutofillMatcher.matchesWebDomain("", "example.com"))
        assertFalse(AutofillMatcher.matchesWebDomain("example.com", ""))
        assertFalse(AutofillMatcher.matchesWebDomain("   ", "example.com"))
    }

    @Test
    fun reverse_direction_no_wildcard() {
        assertFalse(AutofillMatcher.matchesWebDomain("example.com", "mail.example.com"))
    }
}
