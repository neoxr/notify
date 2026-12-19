package com.neoxr.notify.push

// Unicode emoji-test.txt v16, all qualification levels excluding standalone components.
// Match the entire string so flags, skin tones and ZWJ families count as one.
internal object Emoji {
    private val values by lazy {
        checkNotNull(Emoji::class.java.getResourceAsStream("/emoji-16.txt"))
            .bufferedReader().useLines { it.toHashSet() }
    }
    fun valid(value: String) = value.isNotEmpty() && value in values
}
