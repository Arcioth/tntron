package com.arcioth.tntron

import com.arcioth.tntron.core.str
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The same with the JSON reader that phones have; it behaves differently from the one in the other tests. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class PhoneJsonTest {
    @Test fun nothingIsNotTheWordNullOnAPhone() {
        val o = JSONObject("""{"a":null,"b":"x"}""")
        assertEquals("this is why there is a function of our own", "null", o.optString("a"))
        assertEquals("", o.str("a")); assertEquals("-", o.str("a", "-")); assertEquals("x", o.str("b")); assertEquals("", o.str("c"))
        assertEquals("", JSONArray("[null]").str(0)); assertEquals("", JSONArray().str(2))
    }
}
