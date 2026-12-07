package com.asyncapi.kmp.jsinterpreter.parser

/**
 * Immutable set of [TokenType] with O(1) membership (bitmap by ordinal); replaces upstream's
 * `EnumSet<TokenType>` / pre-allocated `TokenType[]` overloads.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/parser/BaseParser.java (EnumSet overloads)
 */
internal class TokenSet private constructor(private val bits: BooleanArray) {

    operator fun contains(type: TokenType): Boolean = bits[type.ordinal]

    companion object {
        fun of(vararg types: TokenType): TokenSet {
            val bits = BooleanArray(TokenType.entries.size)
            for (t in types) bits[t.ordinal] = true
            return TokenSet(bits)
        }
    }
}

internal fun tokenSetOf(vararg types: TokenType): TokenSet = TokenSet.of(*types)
