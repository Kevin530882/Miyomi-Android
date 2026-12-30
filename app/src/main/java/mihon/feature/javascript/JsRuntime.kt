package mihon.feature.javascript

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.mozilla.javascript.BaseFunction
import org.mozilla.javascript.Context
import org.mozilla.javascript.ContextFactory
import org.mozilla.javascript.Scriptable

/** Synchronous SDK v1: the same global handlers and JSON values used by the iOS host. */
internal class JsRuntime(
    private val timeoutMillis: Long = 15_000,
    private val host: (String, JsonArray) -> JsonElement,
) {
    fun call(script: String, handler: String?, args: JsonArray = JsonArray(emptyList())): JsonElement {
        require(script.toByteArray().size <= 2 * 1024 * 1024) { "Script exceeds 2 MiB" }
        val deadline = System.nanoTime() + timeoutMillis * 1_000_000L
        fun checkLimit() {
            check(System.nanoTime() < deadline && !Thread.currentThread().isInterrupted) {
                "JavaScript execution limit exceeded"
            }
        }
        val factory = object : ContextFactory() {
            override fun makeContext(): Context = super.makeContext().apply {
                optimizationLevel = -1
                languageVersion = Context.VERSION_ES6
                instructionObserverThreshold = 10_000
                setClassShutter { false }
            }
            override fun observeInstructionCount(cx: Context, instructionCount: Int) {
                checkLimit()
            }
        }
        return factory.call<JsonElement> { cx ->
            val scope = cx.initSafeStandardObjects()
            scope.put(
                "__host",
                scope,
                object : BaseFunction() {
                    override fun call(cx: Context, scope: Scriptable, thisObj: Scriptable, args: Array<out Any>): Any {
                        checkLimit()
                        val name = Context.toString(args[0])
                        val input = Json.parseToJsonElement(Context.toString(args[1])).jsonArray
                        val result = try {
                            host(name, input).toString()
                        } catch (error: Exception) {
                            // Rhino assumes host failures are unchecked. Preserve network failures
                            // instead of letting the interpreter cast a checked IOException to Error.
                            throw Context.throwAsScriptRuntimeEx(error)
                        }
                        checkLimit()
                        return result
                    }
                },
            )
            cx.evaluateString(scope, BOOTSTRAP, "miyomi-sdk", 1, null)
            cx.evaluateString(scope, script, "extension", 1, null)
            if (handler == null) return@call JsonPrimitive(true)
            require(handler.matches(Regex("[A-Za-z][A-Za-z0-9_]*")))
            val result = cx.evaluateString(
                scope,
                "JSON.stringify($handler.apply(null, $args))",
                handler,
                1,
                null,
            )
            val parsed = Json.parseToJsonElement(Context.toString(result))
            // Existing iOS extensions may return either a JSON value or an encoded JSON string.
            if (parsed is JsonPrimitive && parsed.isString) {
                Json.parseToJsonElement(parsed.jsonPrimitive.content)
            } else {
                parsed
            }
        }
    }

    companion object {
        private val BOOTSTRAP = """
            var miyomi = {};
            ['getCapabilities','creatorCatalogue','requestNoRedirect','request',
             'base64Encode','base64Decode','extractRegex','queryAll','getPref','setPref','log'].forEach(function(name) {
                miyomi[name] = function() { return JSON.parse(__host(name, JSON.stringify(Array.prototype.slice.call(arguments)))); };
            });
            var console = { log: miyomi.log, warn: miyomi.log, error: miyomi.log };
        """.trimIndent()
    }
}
