package vn.nhaccon.multitv.tv.cloud

import org.json.JSONObject

/**
 * Only the client configuration downloaded for this exact app. Do not use a
 * service account, select the first client blindly, or log the config/API key.
 */
internal class TvFirebaseConfig private constructor(
    val projectId: String,
    val googleAppId: String,
    val apiKey: String,
    val senderId: String,
) {
    companion object {
        const val PACKAGE_NAME = "vn.nhaccon.multitv.tv"
        private const val MAX_CONFIG_BYTES = 128 * 1024

        fun parse(raw: String, expectedPackage: String): TvFirebaseConfig {
            require(expectedPackage == PACKAGE_NAME) { "Wrong Android application ID" }
            require(raw.toByteArray(Charsets.UTF_8).size in 1..MAX_CONFIG_BYTES) { "Invalid Firebase configuration size" }
            try {
                val root = JSONObject(raw)
                require(!root.has("private_key") && root.optString("type") != "service_account")
                val info = root.getJSONObject("project_info")
                val project = info.getString("project_id")
                val sender = info.getString("project_number")
                require(project.matches(Regex("[a-z][a-z0-9-]{4,28}[a-z0-9]")))
                require(sender.matches(Regex("[0-9]{1,20}")))
                val clients = root.getJSONArray("client")
                val matches = (0 until clients.length()).map { clients.getJSONObject(it) }.filter {
                    it.getJSONObject("client_info").optJSONObject("android_client_info")
                        ?.optString("package_name") == expectedPackage
                }
                require(matches.size == 1)
                val client = matches.single()
                val appId = client.getJSONObject("client_info").getString("mobilesdk_app_id")
                require(appId.matches(Regex("1:${Regex.escape(sender)}:android:[a-fA-F0-9]+")))
                val keys = client.getJSONArray("api_key")
                require(keys.length() == 1)
                val apiKey = keys.getJSONObject(0).getString("current_key")
                require(apiKey.matches(Regex("[A-Za-z0-9_-]{20,100}")))
                return TvFirebaseConfig(project, appId, apiKey, sender)
            } catch (_: Exception) {
                // Do not surface parser values or secrets in log/UI.
                throw IllegalArgumentException("Invalid Firebase client configuration for this TV package")
            }
        }
    }
}
