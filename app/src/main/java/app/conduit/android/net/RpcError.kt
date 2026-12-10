package app.conduit.android.net

import kotlinx.serialization.json.JsonElement

/**
 * JSON-RPC 2.0 error response.
 *
 * `error.code`, `error.message`, optional `error.data`. Pure Kotlin/JVM.
 * [method] is the request Hermes refused, set when its answer comes back
 * (iOS `RpcError.method`): a bare-token message shows as "Hermes refused
 * \<method\> (\<token\>)", never the token alone.
 */
class RpcError(
    val code: Int,
    override val message: String,
    val data: JsonElement?,
    val method: String? = null,
) : Exception()
