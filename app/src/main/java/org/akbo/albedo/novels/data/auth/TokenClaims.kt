package org.akbo.albedo.novels.data.auth

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.util.Base64

/**
 * The access token claims the app uses. The signature is not checked here: the services verify
 * every token, and the app only reads its own token to choose what to show.
 */
data class TokenClaims(
    /** `sub`: the username. */
    val username: String,
    /** `name`: the pen name, else the username. */
    val name: String,
    val roles: Set<String>,
    /** `exp` in epoch seconds, when present. */
    val expiresAt: Long?,
) {
    fun hasRole(role: String): Boolean = role in roles

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private val separators = Regex("[,\\s]+")

        /** Null when [accessToken] is not a JWT with a `sub` claim. */
        fun decode(accessToken: String): TokenClaims? {
            val payload = payload(accessToken) ?: return null
            val username = payload.string("sub")?.takeIf { it.isNotBlank() } ?: return null
            val name = payload.string("name")?.trim().orEmpty()
            return TokenClaims(
                username = username,
                name = name.ifEmpty { username },
                roles = roles(payload["roles"] ?: payload["authorities"]),
                expiresAt = (payload["exp"] as? JsonPrimitive)?.longOrNull,
            )
        }

        private fun payload(accessToken: String): JsonObject? =
            runCatching {
                val part = accessToken.split('.').getOrNull(1) ?: return null
                val decoded = Base64.getUrlDecoder().decode(part.trimEnd('='))
                json.parseToJsonElement(decoded.toString(Charsets.UTF_8)).jsonObject
            }.getOrNull()

        private fun JsonObject.string(name: String): String? =
            (this[name] as? JsonPrimitive)
                ?.takeIf {
                    it.isString
                }?.contentOrNull

        /** An array of names, or a space- or comma-separated string on older tokens. */
        private fun roles(claim: JsonElement?): Set<String> =
            when (claim) {
                is JsonArray ->
                    claim
                        .mapNotNull { (it as? JsonPrimitive)?.takeIf { value -> value.isString }?.content }
                        .filter { it.isNotBlank() }
                        .toSet()
                is JsonPrimitive ->
                    if (claim.isString) {
                        claim.content
                            .split(separators)
                            .filter { it.startsWith("ROLE_") }
                            .toSet()
                    } else {
                        emptySet()
                    }
                else -> emptySet()
            }
    }
}
