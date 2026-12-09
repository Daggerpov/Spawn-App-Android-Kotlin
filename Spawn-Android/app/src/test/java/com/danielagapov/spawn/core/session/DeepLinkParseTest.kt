package com.danielagapov.spawn.core.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeepLinkParseTest {
    private fun https(vararg segs: String) = DeepLink.parse("https", "getspawn.com", segs.toList())
    private fun custom(host: String, vararg segs: String) = DeepLink.parse("spawn", host, segs.toList())

    @Test fun httpsLinksAndAliases() {
        assertEquals(DeepLink.Activity("abc123"), https("activity", "abc123"))
        assertEquals(DeepLink.Activity("abc123"), https("a", "abc123"))
        assertEquals(DeepLink.Profile("xyz"), https("profile", "xyz"))
        assertEquals(DeepLink.Profile("xyz"), https("p", "xyz"))
    }

    @Test fun customSchemeUsesTheHostAsTheKind() {
        assertEquals(DeepLink.Activity("abc123"), custom("activity", "abc123"))
        assertEquals(DeepLink.Profile("xyz"), custom("profile", "xyz"))
    }

    @Test fun incompleteOrUnknownLinksAreIgnored() {
        assertNull(https("activity"))
        assertNull(https("activityXYZ", "abc"))
        assertNull(https("about", "abc"))
        assertNull(custom("activity"))
        assertNull(custom("settings", "abc"))
        assertNull(DeepLink.parse(null))
    }
}
