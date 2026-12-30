package vn.nhaccon.multitv.tv.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.json.JSONObject

class TvFirebaseConfigTest {
    // Synthetic local fixture, never production app ID/API key.
    private fun fixture() = JSONObject("""
        {
          "project_info": {"project_id":"demo-nhac-con-multi-tv","project_number":"1234567890"},
          "client": [
            {"client_info":{"mobilesdk_app_id":"1:1234567890:android:aa",
                "android_client_info":{"package_name":"example.other"}},
             "api_key":[{"current_key":"demo-key-not-for-production"}]},
            {"client_info":{"mobilesdk_app_id":"1:1234567890:android:abcdef",
                "android_client_info":{"package_name":"vn.nhaccon.multitv.tv"}},
             "api_key":[{"current_key":"demo-key-for-testing-only"}]}
          ]
        }
    """.trimIndent())

    private fun parse(root: JSONObject) = TvFirebaseConfig.parse(root.toString(), TvFirebaseConfig.PACKAGE_NAME)

    @Test fun exactPackageMatchNotFirstClient() {
        val config = parse(fixture())
        assertEquals("demo-nhac-con-multi-tv", config.projectId)
        assertEquals("1:1234567890:android:abcdef", config.googleAppId)
        assertEquals("1234567890", config.senderId)
        assertEquals("demo-key-for-testing-only", config.apiKey)
    }

    @Test fun serviceAccountIsRejected() {
        val input = fixture().put("private_key", "fixture").put("type", "service_account")
        assertThrows(IllegalArgumentException::class.java) { parse(input) }
    }

    @Test fun rejectsWrongApplicationId() {
        assertThrows(IllegalArgumentException::class.java) {
            TvFirebaseConfig.parse(fixture().toString(), "vn.other")
        }
    }

    @Test fun missingClientAndAmbiguousClientAreRejected() {
        val a = fixture()
        a.getJSONArray("client").remove(1)
        assertThrows(IllegalArgumentException::class.java) { parse(a) }
        val b = fixture()
        b.getJSONArray("client").put(b.getJSONArray("client").getJSONObject(1))
        assertThrows(IllegalArgumentException::class.java) { parse(b) }
    }

    @Test fun mismatchedSenderIsRejected() {
        val raw = fixture()
        raw.getJSONObject("project_info").put("project_number", "111")
        assertThrows(IllegalArgumentException::class.java) { parse(raw) }
    }

    @Test fun rejectsEmptyOrMalformedKeys() {
        val raw = fixture()
        raw.getJSONArray("client").getJSONObject(1).getJSONArray("api_key").getJSONObject(0)
            .put("current_key", "short")
        assertThrows(IllegalArgumentException::class.java) { parse(raw) }
    }

    @Test fun badProjectIdAndOversizedConfigRejected() {
        val raw = fixture()
        raw.getJSONObject("project_info").put("project_id", "Not/project")
        assertThrows(IllegalArgumentException::class.java) { parse(raw) }
        assertThrows(IllegalArgumentException::class.java) {
            TvFirebaseConfig.parse("a".repeat(132000), TvFirebaseConfig.PACKAGE_NAME)
        }
    }
}
