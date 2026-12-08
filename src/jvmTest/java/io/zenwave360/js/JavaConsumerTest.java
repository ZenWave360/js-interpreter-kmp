// Copyright (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Test;

/** J.020: the library used from plain Java 17 exactly as ZenWave SDK / handlebars.java would. */
public class JavaConsumerTest {

    @Test
    public void evalAndPutModels() {
        JsEngine engine = new JsEngine();
        assertEquals(3, engine.eval("1 + 2"));
        assertEquals(3, engine.eval("1 + 2", "inline.js"));

        Map<String, Object> model = new HashMap<>();
        List<Object> items = new ArrayList<>();
        items.add("a");
        items.add(2);
        model.put("items", items);
        model.put("name", "Order");
        model.put("self", model); // cyclic
        engine.put("model", model);
        assertEquals("Order", engine.eval("model.name"));
        assertEquals(2, engine.eval("model.items[1]"));
        assertEquals("Order", engine.eval("model.self.self.name"));
        assertEquals(2, engine.eval("model.items.length"));
        assertSame(model, engine.get("model"));
    }

    @Test
    public void callHelperWithParamsAndOptions() {
        JsEngine engine = new JsEngine();
        engine.eval("function upper(s, options) { return s.toUpperCase() + options.hash.suffix + options.data.root.x; }"
                + "function _hidden() { return 1; }"
                + "function isBig(n) { return n > 10; }"
                + "function obj() { return {a: 1}; }", "helpers.js");
        Map<String, Object> hash = new HashMap<>();
        hash.put("suffix", "!");
        Map<String, Object> root = new HashMap<>();
        root.put("x", 7);
        Map<String, Object> data = new HashMap<>();
        data.put("root", root);
        Map<String, Object> options = new HashMap<>();
        options.put("hash", hash);
        options.put("data", data);
        options.put("name", "upper");

        assertEquals("ABC!7", engine.callHelper("upper", "abc", options));
        assertEquals("ABC!7", engine.call("upper", "abc", options));
        assertEquals(Boolean.TRUE, engine.callHelper("isBig", 11));
        assertEquals("[object Object]", engine.callHelper("obj"));
        assertEquals(Arrays.asList("upper", "_hidden", "isBig", "obj"), engine.functionNames());
        Object r = engine.call("obj");
        assertTrue(r instanceof Map);
        assertEquals(1, ((Map<?, ?>) r).get("a"));
        // handlebars.java passes an Object[] of params
        Object[] params = new Object[] {"abc", options};
        assertEquals("ABC!7", engine.callHelper("upper", params));
    }

    @Test
    public void hostFunctionsAndLogger() {
        JsEngine engine = new JsEngine();
        List<String> logs = new ArrayList<>();
        engine.setLogger(logs::add);
        engine.put("twice", (JsHostFunction) args -> ((Number) args.get(0)).intValue() * 2);
        engine.put("lib", Map.of("greet", (JsHostFunction) args -> "hi " + args.get(0)));
        assertEquals(8, engine.eval("twice(4)"));
        assertEquals("hi bob", engine.eval("lib.greet('bob')"));
        engine.eval("console.log('a', 1)");
        assertEquals(List.of("a 1"), logs);
        engine.setLogger(null);
        assertNull(engine.getLogger());

        engine.put("boom", (JsHostFunction) args -> {
            throw new IllegalStateException("nope");
        });
        assertEquals("nope", engine.eval("try { boom() } catch (e) { e.message }"));
        try {
            engine.eval("boom()");
            fail();
        } catch (JsException e) {
            assertTrue(e.getCause() != null);
        }

        JsFunctionHandle fn = (JsFunctionHandle) engine.eval("(function f(a) { return a + 1; })");
        assertEquals("f", fn.getName());
        assertEquals(6, fn.call(List.of(5)));
    }

    @Test
    public void exceptions() {
        JsEngine engine = new JsEngine();
        try {
            engine.eval("var a = 1;\n  throw new TypeError('bad');", "t.js");
            fail();
        } catch (JsException e) {
            assertEquals("TypeError", e.getJsErrorName());
            assertEquals("bad", e.getJsMessage());
            assertEquals("t.js", e.getSourceName());
            assertEquals(2, e.getLine());
            assertTrue(e.getColumn() > 0);
        }
        try {
            engine.eval("var = ;", "s.js");
            fail();
        } catch (JsException e) {
            assertEquals("SyntaxError", e.getJsErrorName());
            assertEquals("s.js", e.getSourceName());
        }
        try {
            engine.call("missing");
            fail();
        } catch (JsException e) {
            assertTrue(e.getMessage() != null);
        }
    }

    @Test
    public void budgets() {
        JsEngine engine = new JsEngine();
        engine.setMaxSteps(1000);
        assertEquals(1000L, engine.getMaxSteps());
        try {
            engine.eval("while (true) {}", "loop.js");
            fail();
        } catch (JsBudgetExceededException e) {
            assertEquals("loop.js", e.getSourceName());
            assertTrue(e.getLine() >= 1);
        }
        engine.setMaxSteps(0);
        engine.setTimeoutMillis(50);
        assertEquals(50L, engine.getTimeoutMillis());
        try {
            engine.eval("while (true) {}");
            fail();
        } catch (JsBudgetExceededException e) {
            // expected
        }
    }

    @Test
    public void cyclicResultsInHashCollections() {
        JsEngine engine = new JsEngine();
        Object a = engine.eval("var o = {n: 1}; o.self = o; o");
        Object b = engine.eval("o");
        Object arr = engine.eval("var xs = [1]; xs.push(xs); xs");
        Set<Object> set = new HashSet<>();
        set.add(a);
        set.add(arr);
        assertTrue(set.contains(b)); // same JS object read again
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertTrue(set.contains(engine.eval("xs")));
        Map<Object, String> m = new HashMap<>();
        m.put(a, "x");
        assertEquals("x", m.get(b));
        assertTrue(!a.equals(engine.eval("({n: 1})")));
        assertTrue(a.toString().contains("n"));
    }

    @Test
    public void numberConversions() {
        JsEngine engine = new JsEngine();
        assertEquals(1, engine.eval("1"));
        assertEquals(1.5, engine.eval("1.5"));
        assertEquals(10000000000L, engine.eval("1e10"));
        assertNull(engine.eval("undefined"));
        engine.put("big", 5L);
        engine.put("dec", new java.math.BigDecimal("2.5"));
        assertEquals(7.5, engine.eval("big + dec"));
    }
}
