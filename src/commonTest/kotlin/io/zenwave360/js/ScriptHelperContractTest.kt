// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js

import kotlin.test.Ignore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Script-helper conformance (J.019, D101, `docs/host-contract.md`): the two consumers, driven through the
 * public API the way their adapters would.
 *
 * (a) ZenWave SDK: a `.hbs` carries a `{{{{js}}}}` raw block; the block is evaluated in a fresh engine per
 * template file, every non-`_` top-level function becomes a helper of that file, called by handlebars.java
 * with the params then an `options` map (`hash`, `data.root`, `name`). [InlineBlock] mimics that adapter.
 * (b) handlebars-kmp: `helpers/` scripts of a template set loaded into one engine; a name clash with a
 * built-in helper is a load error. [HelperSet] mimics that adapter.
 *
 * Model values are host `Map` / `List` graphs (cyclic, as ZenWave models are: entity <-> relationship).
 * Regex-based helpers are `@Ignore`d pending J.014 (RegExp).
 */
class ScriptHelperContractTest {

    //=== consumer adapters (test-side, as the hosts would write them) =================================================

    /** ZenWave SDK: one `.hbs` file, its `{{{{js}}}}` block, its helpers. */
    private class InlineBlock(hbs: String, val fileName: String, configure: (JsEngine) -> Unit = {}) {
        val engine = JsEngine().also(configure)
        val helpers: List<String>

        init {
            val start = hbs.indexOf(OPEN)
            val end = hbs.indexOf(CLOSE)
            val body = hbs.substring(start + OPEN.length, end)
            // pad with the newlines before the block: error lines are `.hbs` lines
            val linesBefore = hbs.substring(0, start).count { it == '\n' }
            engine.eval("\n".repeat(linesBefore) + body, fileName)
            helpers = engine.functionNames().filter { !it.startsWith("_") }
        }

        fun call(name: String, params: List<Any?>, hash: Map<String, Any?> = emptyMap(), root: Any? = null): Any? {
            require(name in helpers) { "not a helper: $name" }
            val options = mapOf("hash" to hash, "data" to mapOf("root" to root), "name" to name)
            return engine.callHelper(name, *(params + listOf(options)).toTypedArray())
        }

        companion object {
            const val OPEN = "{{{{js}}}}"
            const val CLOSE = "{{{{/js}}}}"
        }
    }

    /** handlebars-kmp: `helpers/` scripts of one template set in one engine; clash with a built-in = load error. */
    private class HelperSet(val builtIns: Set<String>, files: List<Pair<String, String>>, configure: (JsEngine) -> Unit = {}) {
        val engine = JsEngine().also(configure)
        val owner = LinkedHashMap<String, String>()

        init {
            for ((file, source) in files) {
                val before = engine.functionNames().toSet()
                engine.eval(source, file)
                for (name in engine.functionNames()) {
                    if (name.startsWith("_")) continue
                    if (name in builtIns) throw IllegalStateException("$file: helper '$name' clashes with a built-in helper")
                    if (name !in before) owner[name] = file
                }
            }
        }

        fun call(name: String, vararg params: Any?, hash: Map<String, Any?> = emptyMap(), root: Any? = null): Any? {
            val options = mapOf("hash" to hash, "data" to mapOf("root" to root), "name" to name)
            return engine.callHelper(name, *params, options)
        }
    }

    //=== model fixtures ===============================================================================================

    /** entity <-> relationship cycle: Order.customer -> Customer, Customer.orders[0] -> Order. */
    private fun cyclicModel(): Map<String, Any?> {
        val order = LinkedHashMap<String, Any?>()
        val customer = LinkedHashMap<String, Any?>()
        val line = LinkedHashMap<String, Any?>()
        order["name"] = "Order"
        order["fields"] = linkedMapOf<String, Any?>("id" to mapOf("type" to "Long"), "total" to mapOf("type" to "BigDecimal"), "customer" to mapOf("type" to "Customer"))
        order["children"] = listOf(customer, line)
        customer["name"] = "Customer"
        customer["fields"] = linkedMapOf<String, Any?>("id" to mapOf("type" to "Long"), "email" to mapOf("type" to "String"))
        customer["children"] = listOf(order)
        line["name"] = "OrderLine"
        line["fields"] = linkedMapOf<String, Any?>("qty" to mapOf("type" to "Integer"))
        line["children"] = listOf(order, line)
        return linkedMapOf("style" to "reactive", "basePackage" to "io.example", "entities" to listOf(order, customer, line))
    }

    //=== (a) ZenWave SDK inline block =================================================================================

    private val serviceTemplate = """
        {{!-- service test double --}}
        {{{{js}}}}
        function _cap(s) { return s.charAt(0).toUpperCase() + s.slice(1); }
        function testDoubleName(name, options) { return _cap(name) + (options.hash.suffix || "Service") + "TestDouble"; }
        function isReactive(options) { return options.data.root.style === "reactive"; }
        function helperName(options) { return options.name; }
        function packagePath(options) { return options.data.root.basePackage.split(".").join("/"); }
        {{{{/js}}}}
        public class {{testDoubleName serviceName suffix="Consumer"}} { {{#if (isReactive)}}...{{/if}} }
    """.trimIndent()

    @Test
    fun inlineBlockRegistersPublicFunctionsInDeclarationOrder() {
        val block = InlineBlock(serviceTemplate, "OrderService.java.hbs")
        assertEquals(listOf("testDoubleName", "isReactive", "helperName", "packagePath"), block.helpers)
        // private functions stay callable from helpers, never registered
        assertEquals(listOf("_cap", "testDoubleName", "isReactive", "helperName", "packagePath"), block.engine.functionNames())
    }

    @Test
    fun inlineBlockHelpersGetParamsHashAndRoot() {
        val block = InlineBlock(serviceTemplate, "OrderService.java.hbs")
        val root = cyclicModel()
        assertEquals("OrderConsumerTestDouble", block.call("testDoubleName", listOf("order"), hash = mapOf("suffix" to "Consumer"), root = root))
        assertEquals("OrderServiceTestDouble", block.call("testDoubleName", listOf("order"), root = root))
        assertEquals(true, block.call("isReactive", emptyList(), root = root))
        assertEquals(false, block.call("isReactive", emptyList(), root = mapOf("style" to "imperative")))
        assertEquals("helperName", block.call("helperName", emptyList()))
        assertEquals("io/example", block.call("packagePath", emptyList(), root = root))
    }

    @Test
    fun blocksAreFileScoped() {
        val a = InlineBlock(serviceTemplate, "A.hbs")
        val b = InlineBlock("x\n{{{{js}}}}\nfunction other() { return typeof testDoubleName; }\n{{{{/js}}}}", "B.hbs")
        assertEquals(listOf("other"), b.helpers)
        assertEquals("undefined", b.call("other", emptyList()))
        assertEquals(4, a.helpers.size)
    }

    @Test
    fun inlineBlockErrorsReportHbsLines() {
        val hbs = """
            line 1
            line 2
            {{{{js}}}}
            function entityLabel(entity, options) {
              var label = entity.label;
              if (!label) {
                throw new Error("entity " + entity.name + " has no label");
              }
              return label.trim();
            }
            function broken(options) {
              return options.data.root.missing.name;
            }
            {{{{/js}}}}
        """.trimIndent()
        val block = InlineBlock(hbs, "Entity.java.hbs")
        assertEquals("Order", block.call("entityLabel", listOf(mapOf("name" to "o", "label" to " Order "))))
        val thrown = assertFailsWith<JsException> { block.call("entityLabel", listOf(mapOf("name" to "Order"))) }
        assertEquals("Error", thrown.jsErrorName)
        assertEquals("entity Order has no label", thrown.jsMessage)
        assertEquals("Entity.java.hbs", thrown.sourceName)
        assertEquals(7, thrown.line)
        assertEquals(5, thrown.column)
        val te = assertFailsWith<JsException> { block.call("broken", emptyList(), root = mapOf<String, Any?>()) }
        assertEquals("TypeError", te.jsErrorName)
        assertEquals("Entity.java.hbs", te.sourceName)
        assertEquals(12, te.line)
        assertEquals(3, te.column)
        assertTrue(te.jsMessage!!.contains("'name'"), te.jsMessage)
    }

    @Test
    fun inlineBlockSyntaxErrorReportsHbsLine() {
        val hbs = "a\nb\n{{{{js}}}}\nfunction ok() { return 1; }\nfunction bad( { }\n{{{{/js}}}}"
        val e = assertFailsWith<JsException> { InlineBlock(hbs, "Bad.hbs") }
        assertEquals("SyntaxError", e.jsErrorName)
        assertEquals("Bad.hbs", e.sourceName)
        assertEquals(5, e.line)
        assertTrue(e.column > 0)
    }

    //=== (b) handlebars-kmp helpers/*.js ==============================================================================

    private val stringsJs = """
        function _isUpper(c) { return c >= "A" && c <= "Z"; }
        function kebabCase(s) {
          var out = "";
          for (var i = 0; i < s.length; i++) {
            var c = s.charAt(i);
            if (_isUpper(c)) {
              if (i > 0) out += "-";
              out += c.toLowerCase();
            } else {
              out += c;
            }
          }
          return out;
        }
        function camelCase(s) {
          return s.split("-").map(function (p, i) { return i === 0 ? p : p.charAt(0).toUpperCase() + p.slice(1); }).join("");
        }
        function snakeUpper(s) { return kebabCase(s).replaceAll("-", "_").toUpperCase(); }
        function padLeft(s, options) { return String(s).padStart(options.hash.width || 4, options.hash.fill || " "); }
        function defaultValue(v, fallback) { return v == null ? fallback : v; }
        function plural(word) { return word.endsWith("y") ? word.substring(0, word.length - 1) + "ies" : word + "s"; }
    """.trimIndent()

    private val modelJs = """
        function fieldNames(entity) { return Object.keys(entity.fields).join(", "); }
        function fieldTypes(entity) {
          var out = [];
          for (var name in entity.fields) out.push(name + ":" + entity.fields[name].type);
          return out.join(" ");
        }
        function entityNames(options) {
          return options.data.root.entities.map(function (e) { return e.name; }).filter(function (n) { return n !== "OrderLine"; }).join("|");
        }
        function sortedEntityNames(options) {
          return options.data.root.entities.slice().sort(function (a, b) { return a.name < b.name ? -1 : 1; }).map(function (e) { return kebabCase(e.name); }).join(",");
        }
        function hasEntities(options) { return options.data.root.entities.length > 0; }
        function countFields(options) {
          var n = 0;
          for (const e of options.data.root.entities) n += Object.entries(e.fields).length;
          return n;
        }
        function avgFields(options) { return countFields(options) / options.data.root.entities.length; }
        function nothing(options) {}
        function nullResult(options) { return null; }
    """.trimIndent()

    private fun set(configure: (JsEngine) -> Unit = {}) =
        HelperSet(setOf("if", "each", "eq", "json"), listOf("helpers/strings.js" to stringsJs, "helpers/model.js" to modelJs), configure)

    @Test
    fun helperSetLoadsFilesIntoOneEngine() {
        val s = set()
        assertEquals("helpers/strings.js", s.owner["kebabCase"])
        assertEquals("helpers/model.js", s.owner["fieldNames"])
        assertTrue("_isUpper" !in s.owner)
        assertEquals("order-line", s.call("kebabCase", "OrderLine"))
        assertEquals("orderLineItem", s.call("camelCase", "order-line-item"))
        assertEquals("ORDER_LINE", s.call("snakeUpper", "OrderLine"))
        assertEquals("0042", s.call("padLeft", 42, hash = mapOf("width" to 4, "fill" to "0")))
        assertEquals("   7", s.call("padLeft", 7))
        assertEquals("x", s.call("defaultValue", null, "x"))
        assertEquals("categories", s.call("plural", "category"))
    }

    @Test
    fun builtInClashIsALoadError() {
        val e = assertFailsWith<IllegalStateException> {
            HelperSet(setOf("eq"), listOf("helpers/a.js" to "function ok() {}", "helpers/cmp.js" to "function eq(a, b) { return a === b; }"))
        }
        assertEquals("helpers/cmp.js: helper 'eq' clashes with a built-in helper", e.message)
        // a private function may shadow a built-in name: it is not a helper
        HelperSet(setOf("eq"), listOf("helpers/a.js" to "function _eq(a, b) { return a === b; }"))
    }

    @Test
    fun helpersIterateLiveModelMapsAndLists() {
        val s = set()
        val root = cyclicModel()
        @Suppress("UNCHECKED_CAST")
        val order = (root["entities"] as List<Map<String, Any?>>)[0]
        assertEquals("id, total, customer", s.call("fieldNames", order))
        assertEquals("id:Long total:BigDecimal customer:Customer", s.call("fieldTypes", order))
        assertEquals("Order|Customer", s.call("entityNames", root = root))
        assertEquals("customer,order,order-line", s.call("sortedEntityNames", root = root))
        assertEquals(true, s.call("hasEntities", root = root))
        assertEquals(6, s.call("countFields", root = root))
        assertEquals(2, s.call("avgFields", root = root))
        // live: the host mutates its model between calls, no copy was taken
        val entities = ArrayList(root["entities"] as List<*>)
        val live = LinkedHashMap(root).also { it["entities"] = entities }
        assertEquals("customer,order,order-line", s.call("sortedEntityNames", root = live))
        entities.removeAt(2)
        assertEquals("customer,order", s.call("sortedEntityNames", root = live))
    }

    @Test
    fun returnConversions() {
        val s = HelperSet(
            emptySet(),
            listOf(
                "helpers/ret.js" to """
                    function str() { return "<b>raw</b>"; }
                    function yes() { return true; }
                    function int() { return 1 + 2; }
                    function frac() { return 1 / 4; }
                    function undef() {}
                    function nul() { return null; }
                    function arr() { return ["a", 1, true]; }
                    function obj() { return { a: 1 }; }
                    function custom() { return { toString: function () { return "custom!"; } }; }
                    function badToString() { return { toString: function () { throw new TypeError("no string"); } }; }
                    function model(options) { return options.data.root; }
                    function modelList(options) { return options.data.root.tags; }
                    function fn() { return function named() {}; }
                    function boxed() { return new String("boxed"); }
                """.trimIndent(),
            ),
        )
        val root = mapOf("tags" to listOf("x", "y"))
        assertEquals("<b>raw</b>", s.call("str"))
        assertEquals(true, s.call("yes"))
        assertEquals(3, s.call("int"))
        assertEquals(0.25, s.call("frac"))
        assertNull(s.call("undef"))
        assertNull(s.call("nul"))
        assertEquals("a,1,true", s.call("arr"))
        assertEquals("[object Object]", s.call("obj"))
        assertEquals("custom!", s.call("custom"))
        assertEquals("[object Object]", s.call("model", root = root))
        assertEquals("x,y", s.call("modelList", root = root))
        assertTrue((s.call("fn") as String).startsWith("function named"))
        assertEquals("boxed", s.call("boxed"))
        val e = assertFailsWith<JsException> { s.call("badToString") }
        assertEquals("TypeError", e.jsErrorName)
        assertEquals("no string", e.jsMessage)
        // plain `call` keeps structured results (views, handles) for non-template hosts
        assertEquals(listOf("a", 1, true), s.engine.call("arr").plain())
        assertEquals(mapOf("a" to 1), s.engine.call("obj").plain())
    }

    @Test
    fun hostViewsAreReadOnlyInsideHelpers() {
        val s = HelperSet(
            emptySet(),
            listOf(
                "helpers/mut.js" to """
                    function setHash(options) {
                      options.hash.extra = 1;
                    }
                    function pushRoot(options) {
                      options.data.root.tags.push("z");
                    }
                    function sortInPlace(options) { return options.data.root.tags.sort().join(); }
                    function sortCopy(options) { return options.data.root.tags.slice().sort().join(); }
                    function strictDelete(options) { "use strict"; delete options.data.root.tags; }
                """.trimIndent(),
            ),
        )
        val tags = listOf("b", "a")
        val root = mapOf("tags" to tags)
        val e = assertFailsWith<JsException> { s.call("setHash", hash = mapOf("a" to 1)) }
        assertEquals("TypeError", e.jsErrorName)
        assertEquals("helpers/mut.js", e.sourceName)
        assertEquals(2, e.line)
        assertEquals("TypeError", assertFailsWith<JsException> { s.call("pushRoot", root = root) }.jsErrorName)
        assertEquals("TypeError", assertFailsWith<JsException> { s.call("sortInPlace", root = root) }.jsErrorName)
        assertEquals("TypeError", assertFailsWith<JsException> { s.call("strictDelete", root = root) }.jsErrorName)
        assertEquals("a,b", s.call("sortCopy", root = root))
        assertEquals(listOf("b", "a"), tags)
    }

    //=== cyclic model graphs ==========================================================================================

    private val graphJs = """
        function _walk(node, seen, out, depth) {
          if (seen.indexOf(node) >= 0) {
            out.push("  ".repeat(depth) + node.name + " (cycle)");
            return;
          }
          seen.push(node);
          out.push("  ".repeat(depth) + node.name);
          var kids = node.children || [];
          for (var i = 0; i < kids.length; i++) _walk(kids[i], seen, out, depth + 1);
        }
        function entityTree(entity) {
          var out = [];
          _walk(entity, [], out, 0);
          return out.join("\n");
        }
        function unguarded(node) {
          var n = 1;
          for (var i = 0; i < node.children.length; i++) n += unguarded(node.children[i]);
          return n;
        }
        function selfRef(options) {
          var e = options.data.root.entities[0];
          return e.children[0].children[0] === e;
        }
        function toJson(options) {
          try {
            return JSON.stringify(options.data.root);
          } catch (err) {
            return err.name + ": cyclic";
          }
        }
        function safeJson(entity) {
          return JSON.stringify(entity, function (k, v) { return k === "children" ? v.map(function (c) { return c.name; }) : v; });
        }
    """.trimIndent()

    @Test
    fun helpersGuardRecursionOverCyclicGraphs() {
        val s = HelperSet(emptySet(), listOf("helpers/graph.js" to graphJs))
        val root = cyclicModel()
        val order = (root["entities"] as List<*>)[0]
        assertEquals(
            "Order\n  Customer\n    Order (cycle)\n  OrderLine\n    Order (cycle)\n    OrderLine (cycle)",
            s.call("entityTree", order),
        )
        // identity: the same host map is the same JS object within one call
        assertEquals(true, s.call("selfRef", root = root))
        assertEquals("TypeError: cyclic", s.call("toJson", root = root))
        assertEquals(
            """{"name":"Order","fields":{"id":{"type":"Long"},"total":{"type":"BigDecimal"},"customer":{"type":"Customer"}},"children":["Customer","OrderLine"]}""",
            s.call("safeJson", order),
        )
    }

    @Test
    fun unguardedRecursionHitsTheBudget() {
        val s = HelperSet(emptySet(), listOf("helpers/graph.js" to graphJs)) { it.maxSteps = 500 }
        val order = (cyclicModel()["entities"] as List<*>)[0]
        assertFailsWith<JsBudgetExceededException> { s.call("unguarded", order) }
        // the engine stays usable, each call gets a fresh budget
        assertTrue((s.call("entityTree", order) as String).startsWith("Order\n"))
    }

    //=== budget =======================================================================================================

    @Test
    fun runawayHelpersHitTheStepBudget() {
        val block = InlineBlock(
            "{{{{js}}}}\nfunction spin(options) { while (true) {} }\nfunction fine(n) { var s = 0; for (var i = 0; i < n; i++) s += i; return s; }\n{{{{/js}}}}",
            "Spin.hbs",
        ) { it.maxSteps = 10_000 }
        val spin = assertFailsWith<JsBudgetExceededException> { block.call("spin", emptyList()) }
        // located at the statement running when the budget ran out
        assertEquals("Spin.hbs", spin.sourceName)
        assertEquals(2, spin.line)
        assertEquals(26, spin.column)
        assertEquals(4950, block.call("fine", listOf(100)))
        val e = assertFailsWith<JsBudgetExceededException> { block.call("fine", listOf(1_000_000)) }
        // still a JsException: hosts may catch one type
        assertTrue(e is JsException)
    }

    @Test
    fun runawayHelpersHitTheTimeBudget() {
        val s = HelperSet(emptySet(), listOf("helpers/spin.js" to "function spin() { for (;;) {} }")) { it.timeoutMillis = 50 }
        assertFailsWith<JsBudgetExceededException> { s.call("spin") }
    }

    @Test
    fun budgetIsNotCatchableByTheHelper() {
        val s = HelperSet(emptySet(), listOf("helpers/spin.js" to "function spin() { try { while (true) {} } catch (e) { return 'caught'; } }")) {
            it.maxSteps = 1_000
        }
        assertFailsWith<JsBudgetExceededException> { s.call("spin") }
    }

    //=== misc =========================================================================================================

    @Test
    fun helpersUseJsonAndHostFunctions() {
        val s = HelperSet(
            emptySet(),
            listOf(
                "helpers/json.js" to """
                    function prettyHash(options) { return JSON.stringify(options.hash, null, 2); }
                    function parseConfig(text, options) { var c = JSON.parse(text); return c.retries * 2; }
                    function viaHost(name) { return hostUpper(name) + "!"; }
                    function log(msg) { console.log("helper:", msg); return ""; }
                """.trimIndent(),
            ),
        ) {
            it.put("hostUpper", JsHostFunction { args -> (args[0] as String).uppercase() })
        }
        val lines = ArrayList<String>()
        s.engine.logger = JsLogger { lines.add(it) }
        assertEquals("{\n  \"a\": 1,\n  \"b\": [\n    true,\n    null\n  ]\n}", s.call("prettyHash", hash = linkedMapOf("a" to 1, "b" to listOf(true, null))))
        assertEquals(6, s.call("parseConfig", """{"retries": 3}"""))
        assertEquals("ORDER!", s.call("viaHost", "order"))
        assertEquals("", s.call("log", "hi"))
        assertEquals(listOf("helper: hi"), lines)
    }

    @Test
    fun templateLiteralsAndStringMethods() {
        val s = HelperSet(
            emptySet(),
            listOf(
                "helpers/t.js" to "function getter(field) { var n = field.charAt(0).toUpperCase() + field.substring(1); return `get${'$'}{n}()`; }\n" +
                    "function indent(text, options) { var pad = \" \".repeat(options.hash.n || 2); return text.split(\"\\n\").map(function (l) { return l.length ? pad + l : l; }).join(\"\\n\"); }",
            ),
        )
        assertEquals("getTotal()", s.call("getter", "total"))
        assertEquals("    a\n\n    b", s.call("indent", "a\n\nb", hash = mapOf("n" to 4)))
    }

    @Test
    fun callingANonHelperIsATypeError() {
        val s = set()
        val e = assertFailsWith<JsException> { s.engine.callHelper("noSuchHelper") }
        assertEquals("TypeError", e.jsErrorName)
    }

    @Ignore // pending J.014 (RegExp)
    @Test
    fun regexHelpers() {
        val s = HelperSet(
            emptySet(),
            listOf(
                "helpers/re.js" to """
                    function snake(s) { return s.replace(/([a-z0-9])([A-Z])/g, "${'$'}1_${'$'}2").toLowerCase(); }
                    function isSemver(v) { return /^\d+\.\d+\.\d+${'$'}/.test(v); }
                    function words(s) { return s.split(/[\s,]+/).join("|"); }
                """.trimIndent(),
            ),
        )
        assertEquals("order_line_item", s.call("snake", "orderLineItem"))
        assertEquals(true, s.call("isSemver", "1.2.3"))
        assertEquals(false, s.call("isSemver", "1.2"))
        assertEquals("a|b|c", s.call("words", "a, b  c"))
    }
}
