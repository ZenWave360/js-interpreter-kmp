# Public API (package `io.zenwave360.js`)

Hand-written listing (J.021); everything else is `internal`. Semantics: KDoc, [host-contract.md](host-contract.md). Java names: Kotlin properties as getters/setters (`getMaxSteps`, `setLogger`, ...).

```kotlin
public class JsEngine {
    public constructor()
    public var maxSteps: Long            // >= 0, 0 = unlimited; per outermost eval/call
    public var timeoutMillis: Long       // >= 0, 0 = unlimited
    public var maxCallDepth: Int         // >= 0, default 100, 0 = platform stack only; RangeError past it
    public var logger: JsLogger?         // null = no `console` global
    @JvmOverloads public fun eval(source: String, sourceName: String = "<eval>"): Any?
    public fun call(name: String, vararg args: Any?): Any?
    public fun callHelper(name: String, vararg args: Any?): Any?
    public fun callWithThis(name: String, thisValue: Any?, vararg args: Any?): Any?        // fn.call(thisValue, ...args), result as call
    public fun callHelperWithThis(name: String, thisValue: Any?, vararg args: Any?): Any?  // result as callHelper
    public fun callRaw(name: String, vararg args: Any?): Any?                              // deep plain List/Map copies
    public fun callRawWithThis(name: String, thisValue: Any?, vararg args: Any?): Any?
    public fun functionNames(): List<String>
    public fun getFunction(name: String): JsFunctionHandle?                                // global function by reference
    @JvmOverloads public fun evalFunctions(source: String, sourceName: String = "<eval>"): Map<String, JsFunctionHandle>  // own scope per script
    public fun get(name: String): Any?
    public fun put(name: String, value: Any?)
    public fun remove(name: String)
}

public fun interface JsHostFunction { public fun call(args: List<Any?>): Any? }

public interface JsFunctionHandle : JsHostFunction {   // engine-implemented
    public val name: String
    public fun callWithThis(thisValue: Any?, vararg args: Any?): Any?
    public fun callHelper(vararg args: Any?): Any?
    public fun callHelperWithThis(thisValue: Any?, vararg args: Any?): Any?
    public fun callRaw(vararg args: Any?): Any?
    public fun callRawWithThis(thisValue: Any?, vararg args: Any?): Any?
}

public fun interface JsLogger { public fun log(message: String) }

public open class JsException : RuntimeException {   // constructor internal
    public val jsErrorName: String?
    public val jsMessage: String?
    public val sourceName: String?
    public val line: Int       // 1-based, 0 unknown
    public val column: Int     // 1-based, 0 unknown
}

public class JsBudgetExceededException : JsException   // constructor internal
```
