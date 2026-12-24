package com.arcioth.tntron.core

import org.json.JSONArray
import org.json.JSONObject

/** A text, or [d] when it is missing or null. Android's own `optString` says "null" for a null. */
fun JSONObject.str(k: String, d: String = ""): String = if (isNull(k)) d else optString(k, d)
fun JSONArray.str(i: Int, d: String = ""): String = if (isNull(i)) d else optString(i, d)
