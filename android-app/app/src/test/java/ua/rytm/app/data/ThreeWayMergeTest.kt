package ua.rytm.app.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** The cases the PWA's js/merge-fields.js runs too (tests/merge-fields.mjs). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class ThreeWayMergeTest {
    private fun plain(v: Any?): Any? = when (v) {
        null, JSONObject.NULL -> null
        is JSONObject -> v.keys().asSequence().associateWith { plain(v.get(it)) }
        is JSONArray -> List(v.length()) { plain(v.get(it)) }
        else -> v
    }

    @Test fun sharedCases() {
        val cases = JSONArray(File("../../tests/fixtures/merge-cases.json").readText())
        assertTrue(cases.length() > 10)
        repeat(cases.length()) { i ->
            val c = cases.getJSONObject(i)
            assertEquals(c.getString("name"), plain(c.get("want")), ThreeWayMerge.merge(plain(c.get("base")), plain(c.get("mine")), plain(c.get("theirs"))))
        }
    }

    // Firestore gives whole numbers back as Long, Room as Double.
    @Test fun numbersCompareByValue() {
        assertTrue(ThreeWayMerge.same(mapOf("amount" to 5L, "day" to null), mapOf("amount" to 5.0)))
        assertEquals(mapOf("Їжа" to 7L), ThreeWayMerge.merge(mapOf("Їжа" to 5.0), mapOf("Їжа" to 5.0), mapOf("Їжа" to 7L)))
    }
}
