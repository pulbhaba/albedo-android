package org.akbo.albedo.novels.data.admin

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.akbo.albedo.novels.data.api.AdminApi
import org.akbo.albedo.novels.data.api.ApiClients
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.data.api.StrictResponses
import org.akbo.albedo.novels.data.api.StrictResponses.asBody
import org.akbo.albedo.novels.data.api.apiCall
import org.akbo.albedo.novels.data.auth.SessionScope
import org.akbo.albedo.novels.data.novels.StrictBodies

/** Filters of the user list; null means any. */
data class UserFilters(
    val query: String = "",
    val role: String? = null,
    val enabled: Boolean? = null,
) {
    val isFiltered: Boolean get() = query.isNotBlank() || role != null || enabled != null
}

/**
 * Administration calls to the auth service, with every failure mapped to an [ApiResult]. Every
 * request carries [session], so one still on its way after a sign-out is never sent with the next
 * account's token. Bodies are read strictly: a list is empty only for a `204` or an explicit empty
 * list; any other unreadable answer is malformed, never empty and never a write that looks done.
 */
class AdminRepository(
    private val api: AdminApi,
    private val session: SessionScope?,
    private val json: Json = ApiClients.json,
) {
    /** One page (0-based [page]) of accounts matching [filters], ordered by username. */
    suspend fun users(
        filters: UserFilters,
        page: Int,
        size: Int = PAGE_SIZE,
    ): ApiResult<Paged<AdminUserDto>> =
        apiCall {
            val query =
                buildMap {
                    filters.query
                        .trim()
                        .takeIf { it.isNotEmpty() }
                        ?.let { put("query", it) }
                    filters.role?.let { put("role", it) }
                    filters.enabled?.let { put("enabled", it.toString()) }
                    put("page", page.toString())
                    put("size", size.toString())
                }
            val body =
                StrictBodies.page(
                    StrictResponses.listText(api.users(query, session)),
                    AdminUserDto.serializer(),
                    json,
                )
            Paged(body.items, body.count("total") ?: (page * size + body.items.size))
        }

    suspend fun user(username: String): ApiResult<AdminUserDto> =
        apiCall { StrictResponses.decode(api.user(username, session), AdminUserDto.serializer(), json) }

    /** Grants or revokes [role]; answers the account as the service now has it. */
    suspend fun setRole(
        username: String,
        role: String,
        granted: Boolean,
    ): ApiResult<AdminUserDto> =
        apiCall {
            val response =
                if (granted) api.grantRole(username, role, session) else api.revokeRole(username, role, session)
            StrictResponses.decode(response, AdminUserDto.serializer(), json)
        }

    suspend fun setEnabled(
        username: String,
        enabled: Boolean,
    ): ApiResult<AdminUserDto> =
        apiCall {
            val body = buildJsonObject { put("enabled", enabled) }.asBody(json)
            StrictResponses.decode(api.setEnabled(username, body, session), AdminUserDto.serializer(), json)
        }

    /** Writer requests with [status] (`PENDING`, `APPROVED`, `REJECTED`), newest first. */
    suspend fun writerRequests(status: String): ApiResult<List<WriterRequestDto>> =
        apiCall {
            StrictResponses.array(
                api.promotions(mapOf("status" to status), session),
                WriterRequestDto.serializer(),
                json,
            )
        }

    /** Approves or rejects a request; a blank [reason] is left out. Answers the resolved request. */
    suspend fun resolve(
        id: String,
        approve: Boolean,
        reason: String?,
    ): ApiResult<WriterRequestDto> =
        apiCall {
            val body =
                buildJsonObject { reason?.trim()?.takeIf { it.isNotEmpty() }?.let { put("reason", it) } }.asBody(json)
            val response = if (approve) api.approve(id, body, session) else api.reject(id, body, session)
            StrictResponses.decode(response, WriterRequestDto.serializer(), json)
        }

    companion object {
        const val PAGE_SIZE = 20
    }
}
