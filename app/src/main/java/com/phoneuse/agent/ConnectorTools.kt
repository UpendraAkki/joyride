package com.phoneuse.agent

import com.phoneuse.model.ToolSpec
import kotlinx.serialization.json.JsonObject

/**
 * Tools from connected services (MCP servers, Google) for one run. Their names never clash with the built-in
 * tools (`mcp__…`, `gmail_…`, `drive_…`). Results are third-party content (ToolExecutor marks the run for memory, as for
 * any tool output); a call that
 * sends, deletes or pays asks [UserGate.confirm] first, whatever the model claims about authorization.
 */
interface ConnectorTools {
    val specs: List<ToolSpec>

    fun handles(name: String): Boolean

    suspend fun call(name: String, args: JsonObject, gate: UserGate): ToolResult
}

/**
 * The run's [connectors] as a module (none when null). They ask the user themselves before sending, deleting or
 * paying, on [gate], which applies Settings "Confirmations" ([ConfirmPolicy]). A call that claims user_authorized gets
 * nothing for it; the claim is taken out of the arguments before they reach the service.
 */
internal class ConnectorModule(private val connectors: ConnectorTools?, private val gate: UserGate) : ToolModule {
    override val specs: List<ToolSpec> get() = connectors?.specs.orEmpty()

    override fun handles(name: String): Boolean = connectors?.handles(name) == true

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult {
        val c = connectors ?: return ToolResult("ERROR: unknown tool $name", null, null, null)
        return c.call(name, if (CLAIM in args) JsonObject(args - CLAIM) else args, gate)
    }

    private companion object {
        const val CLAIM = "user_authorized"
    }
}
