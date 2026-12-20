package org.akbo.albedo.novels.data.auth

import java.util.Base64

/** Unsigned JWTs for tests; the app reads claims only. */
object TestTokens {
    private val encoder = Base64.getUrlEncoder().withoutPadding()

    fun jwt(payloadJson: String): String {
        val header = encoder.encodeToString("""{"alg":"RS256","typ":"JWT"}""".toByteArray())
        val payload = encoder.encodeToString(payloadJson.toByteArray())
        return "$header.$payload.signature"
    }

    fun access(
        username: String = "reader",
        roles: List<String> = listOf("ROLE_USER"),
        name: String? = null,
        exp: Long = 4_000_000_000L,
        jti: String = "1",
    ): String {
        val rolesJson = roles.joinToString(",", "[", "]") { "\"$it\"" }
        val nameJson = name?.let { ""","name":"$it"""" }.orEmpty()
        return jwt("""{"sub":"$username","roles":$rolesJson,"exp":$exp,"jti":"$jti"$nameJson}""")
    }
}

class InMemoryTokenStore(
    var tokens: StoredTokens? = null,
) : TokenStore {
    var saves = 0

    override fun load(): StoredTokens? = tokens

    override fun save(tokens: StoredTokens) {
        saves++
        this.tokens = tokens
    }

    override fun clear() {
        tokens = null
    }
}

class InMemoryPendingStore(
    var pending: PendingAuthorization? = null,
) : PendingAuthorizationStore {
    override fun load(): PendingAuthorization? = pending

    override fun save(pending: PendingAuthorization) {
        this.pending = pending
    }

    override fun clear() {
        pending = null
    }
}
