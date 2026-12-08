// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.parser

import kotlin.test.Test

/** Upstream: karate-js/src/test/java/io/karatelabs/js/NodeUtilsTest.java */
class NodeUtilsTest {

    @Test
    fun testConversion() {
        val node = Node(NodeType.EXPR)
        val c1 = Node(NodeType.LIT_EXPR)
        node.add(c1)
        val text = "1"
        val buffer = TokenBuffer(Source(text))
        val token = Token(buffer, TokenType.NUMBER, 0, 0, 0, text.length)
        c1.add(Node(token))
        NodeUtils.assertEquals(text, node, "1")
    }
}
