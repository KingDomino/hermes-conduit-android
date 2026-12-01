package app.conduit.android.net

import kotlinx.serialization.json.JsonElement

/**
 * JSON-RPC 2.0 error response.
 *
 * `error.code`, `error.message`, optional `error.data`. Pure Kotlin/JVM.
 */
class RpcError(
    val code: Int,
    override val message: String,
    val data: JsonElement?,
) : Exception()
