package com.copy.account.util

internal fun uniqueAccountName(desired: String, taken: Set<String>): String {
    val base = desired.trim()
    if (base.isEmpty()) return base
    val occupied = taken.map { it.trim().lowercase() }.toSet()
    val probe = base.lowercase()
    if (probe !in occupied) return base
    var n = 2
    while ("$probe $n" in occupied) n++
    return "$base $n"
}
