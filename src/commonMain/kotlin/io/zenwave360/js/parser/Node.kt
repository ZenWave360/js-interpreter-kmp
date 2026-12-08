// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.parser

import kotlin.concurrent.Volatile

/**
 * A node of the parse tree: either a [TokenType]-carrying leaf ([NodeType.TOKEN]) or an inner node with
 * ordered children. Not a data class: identity semantics, never structural `equals`/`hashCode`, never
 * keyed in hash collections (use `IdentityMap`).
 *
 * Parsed trees are shared (one parse, many evaluations, possibly across threads), so a node is read-only
 * once parsing returned. [add], [addFirst] and [removeFirst] belong to tree construction; nobody may call
 * them afterwards (convention, not enforced). [text] caches lazily: benign race, every thread computes the
 * same string. Any other lazily assigned field must be `@Volatile` and read once into a local, like [meta].
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/parser/Node.java (no `async`/`generator` flags: those
 * syntaxes are out; `slot` is an `Int`; `getParent`/`getFirst`/... are properties/functions).
 */
internal class Node private constructor(val type: NodeType, val token: Token) {

    /** Inner node of [type]. */
    constructor(type: NodeType) : this(type, Token.EMPTY)

    /** Leaf wrapping [token]. */
    constructor(token: Token) : this(NodeType.TOKEN, token)

    private var children: ArrayList<Node>? = if (type.expectedChildren > 0) ArrayList(type.expectedChildren) else null
    private var cachedText: String? = null

    /**
     * Slot-frame annotation, assigned lazily by the interpreter's per-function symbol analysis (J.007/J.008).
     * A stale -1 only means the slower name-keyed path is taken.
     */
    var slot: Int = -1

    /**
     * Interpreter cache owned by the node type: function-definition / PROGRAM nodes hold their slot table,
     * BLOCK / FOR_STMT / SWITCH_STMT their lexically declared names. Volatile: read once into a local.
     */
    @Volatile
    var meta: Any? = null

    var parent: Node? = null
        private set

    val isToken: Boolean get() = type == NodeType.TOKEN

    val isEof: Boolean get() = type == NodeType.TOKEN && token.type == TokenType.EOF

    /** Number of children. */
    val size: Int get() = children?.size ?: 0

    fun isEmpty(): Boolean = size == 0

    val firstToken: Token
        get() {
            if (isToken) return token
            val list = children
            if (list.isNullOrEmpty()) return Token.EMPTY
            return list[0].firstToken
        }

    val lastToken: Token
        get() {
            if (isToken) return token
            val list = children
            if (list.isNullOrEmpty()) return Token.EMPTY
            return list[list.size - 1].lastToken
        }

    /** Primary-token text concatenated (no whitespace or comments). */
    val text: String
        get() {
            cachedText?.let { return it }
            val result = if (isToken) {
                token.text
            } else {
                val list = children
                when {
                    list == null || list.isEmpty() -> ""
                    list.size == 1 -> list[0].text
                    else -> buildString { for (child in list) append(child.text) }
                }
            }
            cachedText = result
            return result
        }

    /** Source slice from the first to the last token, whitespace and comments included. */
    val textIncludingWhitespace: String
        get() {
            if (isToken) return token.text
            val first = firstToken
            val last = lastToken
            return last.source.text.substring(first.pos, last.pos + last.length)
        }

    /** [message] with its source position, for runtime errors. */
    fun toStringError(message: String): String {
        val first = firstToken
        if (first === Token.EMPTY) return message
        return "$message\n    at ${first.source.name}:${first.positionDisplay}"
    }

    /** Debug form only (token text, or type + source slice); not a structural identity. */
    override fun toString(): String = if (isToken) token.text else "[$type] $textIncludingWhitespace"

    /** Child [index]; throws [IndexOutOfBoundsException] when out of range. */
    operator fun get(index: Int): Node {
        val list = children
        if (list == null || index < 0 || index >= list.size) throw IndexOutOfBoundsException("$index")
        return list[index]
    }

    fun first(): Node {
        val list = children
        if (list.isNullOrEmpty()) throw NoSuchElementException()
        return list[0]
    }

    fun last(): Node {
        val list = children
        if (list.isNullOrEmpty()) throw NoSuchElementException()
        return list[list.size - 1]
    }

    fun add(child: Node) {
        child.parent = this
        (children ?: ArrayList<Node>(INITIAL_CAPACITY).also { children = it }).add(child)
    }

    fun addFirst(child: Node) {
        child.parent = this
        (children ?: ArrayList<Node>(INITIAL_CAPACITY).also { children = it }).add(0, child)
    }

    fun removeFirst(): Node {
        val list = children
        if (list.isNullOrEmpty()) throw NoSuchElementException()
        return list.removeAt(0)
    }

    /** Depth-first, first descendant (not self) of [type]. */
    fun findFirstChild(type: NodeType): Node? {
        val list = children ?: return null
        for (child in list) {
            if (child.type == type) return child
            child.findFirstChild(type)?.let { return it }
        }
        return null
    }

    /** Depth-first, first descendant (not self) that is a leaf of token type [token]. */
    // QUIRK Q204 (fixed): upstream also matched inner nodes (their `token` is EMPTY, type EOF) for EOF.
    fun findFirstChild(token: TokenType): Node? {
        val list = children ?: return null
        for (child in list) {
            if (child.isToken && child.token.type == token) return child
            child.findFirstChild(token)?.let { return it }
        }
        return null
    }

    /** All descendants (not self) of [type], depth-first pre-order. */
    fun findAll(type: NodeType): List<Node> = ArrayList<Node>().also { findAll(type, it) }

    private fun findAll(type: NodeType, results: MutableList<Node>) {
        val list = children ?: return
        for (child in list) {
            if (child.type == type) results += child
            child.findAll(type, results)
        }
    }

    /** Nearest ancestor of [type]. */
    fun findParent(type: NodeType): Node? {
        var temp = parent
        while (temp != null && temp.type != type) temp = temp.parent
        return temp
    }

    fun findImmediateChildren(type: NodeType): List<Node> = children?.filter { it.type == type } ?: emptyList()

    /** Leaf descendants of token type [token]. */
    fun findChildren(token: TokenType): List<Node> = ArrayList<Node>().also { findChildren(token, it) }

    private fun findChildren(token: TokenType, results: MutableList<Node>) {
        val list = children ?: return
        for (child in list) {
            if (!child.isToken) child.findChildren(token, results) else if (child.token.type == token) results += child
        }
    }

    private companion object {
        const val INITIAL_CAPACITY = 4
    }
}
