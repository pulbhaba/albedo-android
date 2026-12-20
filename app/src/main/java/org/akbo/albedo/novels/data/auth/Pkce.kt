package org.akbo.albedo.novels.data.auth

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** Proof Key for Code Exchange (RFC 7636), `S256` method only. */
object Pkce {
    const val METHOD = "S256"

    /** 32 random bytes give a 43-character verifier, the shortest RFC 7636 allows. */
    private const val VERIFIER_BYTES = 32
    private const val STATE_BYTES = 16

    private val encoder = Base64.getUrlEncoder().withoutPadding()

    /** A high-entropy verifier of unreserved characters (`A-Z a-z 0-9 - _`). */
    fun newVerifier(random: SecureRandom = SecureRandom()): String = randomToken(random, VERIFIER_BYTES)

    /** An opaque value echoed back in the redirect; binds the response to this request. */
    fun newState(random: SecureRandom = SecureRandom()): String = randomToken(random, STATE_BYTES)

    /** `BASE64URL(SHA-256(ASCII(verifier)))` without padding. */
    fun challenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return encoder.encodeToString(digest)
    }

    private fun randomToken(
        random: SecureRandom,
        bytes: Int,
    ): String = encoder.encodeToString(ByteArray(bytes).also(random::nextBytes))
}
