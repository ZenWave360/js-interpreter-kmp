// Copyright (c) 2025 Karate Labs; (c) 2026 ZenWave's Authors and Contributors. MIT, see LICENSE and NOTICE.
package io.zenwave360.js.runtime

/**
 * JavaScript Array exotic object (§10.4.2). Elements live in the dense [list] prefix (holes are
 * [HOLE]); elements far beyond the dense prefix (`a[4294967294] = 1`, `new Array(1e9)`, `length =
 * 2**32 - 1`) live in a sparse side table so no storage is allocated for the gap. Index descriptors
 * (accessors, non-default attributes) and named properties live in [namedProps] under their canonical
 * string key; for an index with a data slot the slot value is authoritative. `length` is derived
 * ([length]) with its writable bit stored apart.
 *
 * Upstream: karate-js/src/main/java/io/karatelabs/js/JsArray.java. Dropped: the `List<Object>`
 * implementation and `JsCallable` (Java interop, J.017 owns the host bridge). The array no longer
 * doubles as the `Array` constructor (that is [JsArrayConstructor]).
 * QUIRK Q507 (fixed): indices above `Int.MAX_VALUE` were ordinary named properties and writes far
 * past the end threw a RangeError (`DENSE_PAD_LIMIT`); now sparse storage with a full 2^32-1 length.
 * QUIRK Q508 (fixed): `length` assignment on a non-extensible array was rejected (spec: no property
 * is created); `length` coercion order and the RangeError for values above `Int.MAX_VALUE`.
 */
internal open class JsArray(val list: MutableList<Any?> = ArrayList()) : ObjectLike {

    override var prototype: ObjectLike? = JsArrayPrototype

    /** Named (non-index) properties plus index descriptors, by canonical key, insertion order. */
    private var namedProps: LinkedHashMap<String, PropertySlot>? = null

    /** Elements at index >= `list.size` (sparse mode); values may be JS `null`. */
    private var sparse: HashMap<Long, Any?>? = null

    /** Logical length when it exceeds `list.size` (sparse mode), else 0. */
    private var sparseLength = 0L

    private var lengthWritable = true
    private var nonExtensible = false
    private var sealed = false
    private var frozen = false

    // ---- length and storage

    /** Spec array length (`0..2^32-1`). */
    val length: Long get() = maxOf(list.size.toLong(), sparseLength)

    /** [length] clamped to the `Int` range (host views). */
    val size: Int get() = minOf(length, Int.MAX_VALUE.toLong()).toInt()

    /** True when elements may live outside the dense [list] (a huge length or far writes). */
    val isSparse: Boolean get() = sparseLength > list.size || !sparse.isNullOrEmpty()

    fun lengthValue(): Number = numberOf(length)

    private fun rawAt(i: Long): Any? {
        if (i < list.size) return list[i.toInt()]
        val s = sparse ?: return HOLE
        return if (s.containsKey(i)) s[i] else HOLE
    }

    private fun storeElem(i: Long, v: Any?) {
        val n = list.size
        if (i < n) {
            list[i.toInt()] = v
            return
        }
        if (!isSparse && i - n <= DENSE_GAP) {
            for (j in n until i.toInt()) list.add(HOLE)
            list.add(v)
            return
        }
        val s = sparse ?: HashMap<Long, Any?>().also { sparse = it }
        s[i] = v
        if (i + 1 > sparseLength) sparseLength = i + 1
    }

    private fun removeElem(i: Long) {
        if (i < list.size) list[i.toInt()] = HOLE else sparse?.remove(i)
    }

    /** Own element write without any checks (host / literal / result-building back door). */
    fun createIndex(i: Long, v: Any?) {
        storeElem(i, v)
    }

    private fun normalize() {
        if (sparse?.isEmpty() == true) sparse = null
        if (sparse == null && sparseLength <= list.size) sparseLength = 0
    }

    /** Grows [length] to [newLen] (no elements are created). */
    private fun extendTo(newLen: Long) {
        if (newLen <= length) return
        if (!isSparse && newLen - list.size <= DENSE_GAP) {
            for (j in list.size until newLen.toInt()) list.add(HOLE)
        } else {
            sparseLength = newLen
        }
    }

    private fun truncateTo(newLen: Long) {
        if (newLen < list.size) list.subList(newLen.toInt(), list.size).clear()
        sparse?.let { s ->
            val it = s.keys.iterator()
            while (it.hasNext()) if (it.next() >= newLen) it.remove()
        }
        if (sparseLength > newLen) sparseLength = newLen
        namedProps?.let { m ->
            val it = m.keys.iterator()
            while (it.hasNext()) {
                val idx = parseArrayIndex(it.next())
                if (idx >= newLen) it.remove()
            }
        }
        normalize()
    }

    /**
     * ArraySetLength application (§10.4.2.4 steps 12-19) for an already coerced [newLen]: `false` when
     * `length` is not writable (and differs) or a non-configurable element blocked the truncation (the
     * array is then cut right after the blocker).
     */
    fun setLength(newLen: Long): Boolean {
        val old = length
        if (!lengthWritable) return newLen == old
        if (newLen >= old) {
            extendTo(newLen)
            return true
        }
        var blocker = -1L
        if (sealed || frozen) {
            for (i in list.size - 1 downTo 0) {
                if (i < newLen) break
                if (list[i] !== HOLE) {
                    blocker = i.toLong()
                    break
                }
            }
            sparse?.keys?.forEach { if (it >= newLen && it > blocker) blocker = it }
        }
        namedProps?.forEach { (k, s) ->
            val idx = parseArrayIndex(k)
            if (idx >= newLen && !s.isConfigurable && idx > blocker) blocker = idx
        }
        if (blocker >= newLen) {
            truncateTo(blocker + 1)
            return false
        }
        truncateTo(newLen)
        return true
    }

    /** ToUint32 + ToNumber of an assigned length (§10.4.2.4 steps 3-5); RangeError on a mismatch. */
    fun coerceLength(value: Any?, ctx: CoreContext?): Long? {
        val first = Terms.toNumberCoerce(value, ctx)
        if (ctx != null && ctx.isError()) return null
        val u32 = Terms.toUint32(first)
        val second = Terms.toNumberCoerce(value, ctx)
        if (ctx != null && ctx.isError()) return null
        if (second.toDouble() != u32.toDouble()) throw JsErrorException.rangeError("Invalid array length")
        return u32
    }

    /**
     * `arr.length = value`: coerces then applies. `false` for a non-writable length / blocked
     * truncation (the caller throws in strict mode); also `false` with an error pending on [ctx].
     */
    fun handleLengthAssign(value: Any?, ctx: CoreContext?): Boolean {
        val len = coerceLength(value, ctx) ?: return false
        return setLength(len)
    }

    /** Sets the writable bit of `length` (Object.defineProperty / freeze). */
    fun setLengthWritable(writable: Boolean) {
        lengthWritable = writable
    }

    val isLengthWritable: Boolean get() = lengthWritable

    // ---- reads

    /** `[[Get]]` of an index: own descriptor / element, else the prototype chain; `undefined` when absent. */
    fun getIndexedValue(index: Int, receiver: Any?, ctx: CoreContext?): Any? =
        getIndexedValue(index.toLong(), receiver, ctx)

    fun getIndexedValue(index: Long, receiver: Any?, ctx: CoreContext?): Any? {
        if (index < 0) return JsUndefined
        val np = namedProps
        if (np != null) {
            val s = np[index.toString()]
            if (s != null) return s.read(receiver, ctx)
        }
        val v = rawAt(index)
        if (v !== HOLE) return v
        val p = prototype ?: return JsUndefined
        return p.getMember(index.toString(), receiver, ctx) ?: JsUndefined
    }

    /** JS-semantic named read used by property access: own, then chain; `undefined` when absent (a stored `null` is kept). */
    fun getProp(name: String, receiver: Any?, ctx: CoreContext?): Any? {
        namedProps?.get(name)?.let { return it.read(receiver, ctx) }
        if (name == "length") return lengthValue()
        if (name == PROTO) return prototype ?: JsUndefined
        val idx = parseArrayIndex(name)
        if (idx >= 0) {
            val v = rawAt(idx)
            if (v !== HOLE) return v
        }
        return prototype?.getMember(name, receiver, ctx) ?: JsUndefined
    }

    override fun getMember(name: String): Any? {
        namedProps?.get(name)?.let { return (it as? DataSlot)?.value }
        if (name == "length") return lengthValue()
        if (name == PROTO) return prototype
        val idx = parseArrayIndex(name)
        if (idx >= 0) {
            val v = rawAt(idx)
            if (v !== HOLE) return v
        }
        return prototype?.getMember(name)
    }

    override fun getMember(name: String, receiver: Any?, ctx: CoreContext?): Any? {
        namedProps?.get(name)?.let { return it.read(receiver, ctx) }
        if (name == "length") return lengthValue()
        if (name == PROTO) return prototype
        val idx = parseArrayIndex(name)
        if (idx >= 0) {
            val v = rawAt(idx)
            if (v !== HOLE) return v
        }
        return prototype?.getMember(name, receiver, ctx)
    }

    /** Own slot (named property or index descriptor); `null` for plain elements and `length`. */
    fun getOwnSlot(name: String): PropertySlot? = namedProps?.get(name)

    /** True iff an own element (data) is stored at [index]. */
    fun hasOwnIndexedSlot(index: Long): Boolean = index >= 0 && rawAt(index) !== HOLE

    /** True iff a descriptor (accessor / attributed data) is installed at [index]. */
    fun hasIndexedDescriptor(index: Int): Boolean {
        val np = namedProps ?: return false
        return index >= 0 && np.containsKey(index.toString())
    }

    /** True iff any named property or index descriptor exists. */
    fun hasAnyDescriptor(): Boolean = !namedProps.isNullOrEmpty()

    override fun isOwnProperty(name: String): Boolean {
        if (name == "length") return true
        if (namedProps?.containsKey(name) == true) return true
        val idx = parseArrayIndex(name)
        return idx >= 0 && rawAt(idx) !== HOLE
    }

    // ---- writes

    override fun putMember(name: String, value: Any?) = putMember(name, value, null, false)

    override fun putMember(name: String, value: Any?, ctx: CoreContext?, strict: Boolean) {
        if (name == PROTO) {
            if (value is ObjectLike || value == null) setPrototypeChecked(value as ObjectLike?)
            return
        }
        if (name == "length") {
            if (frozen || !lengthWritable) {
                if (strict) JsObject.failReadOnly(name)
                return
            }
            val ok = handleLengthAssign(value, ctx)
            if (!ok && strict && ctx?.isError() != true) JsObject.failReadOnly(name)
            return
        }
        val existing = namedProps?.get(name)
        if (existing is AccessorSlot) {
            existing.write(this, value, ctx, strict)
            return
        }
        if (frozen) {
            if (strict) JsObject.failReadOnly(name)
            return
        }
        if (existing != null && !existing.isWritable) {
            if (strict) JsObject.failReadOnly(name)
            return
        }
        val idx = parseArrayIndex(name)
        if (idx >= 0) {
            if (existing == null) {
                if (rawAt(idx) === HOLE) {
                    if (nonExtensible) {
                        if (strict) JsObject.failNotExtensible(name)
                        return
                    }
                    if (idx >= length && !lengthWritable) {
                        if (strict) JsObject.failReadOnly("length")
                        return
                    }
                }
            } else {
                (existing as DataSlot).value = value
            }
            storeElem(idx, value)
            return
        }
        if (existing is DataSlot) {
            existing.value = value
            return
        }
        if (nonExtensible) {
            if (strict) JsObject.failNotExtensible(name)
            return
        }
        (namedProps ?: LinkedHashMap<String, PropertySlot>().also { namedProps = it })[name] = DataSlot(name, value)
    }

    /**
     * `arr[i] = value` for an in-range int index: the dense fast path when nothing can intervene,
     * else the full `[[Set]]` (inherited setters, integrity levels, descriptors).
     */
    fun setIndexed(i: Int, value: Any?, ctx: CoreContext) {
        if (!trySetDense(i, value)) PropertyAccess.setByName(this, i.toString(), value, ctx)
    }

    /** True while nothing can intervene in a plain element write or append (no descriptors, standard chain). */
    val isPlainDense: Boolean
        get() = namedProps == null && !nonExtensible && lengthWritable && !isSparse &&
            prototype === JsArrayPrototype && !Prototype.isNumericPropPolluted()

    /** Dense write of an existing element or the next append; `false` when the full `[[Set]]` is needed. */
    fun trySetDense(i: Int, value: Any?): Boolean {
        if (!isPlainDense) return false
        val n = list.size
        if (i < n) {
            list[i] = value
            return true
        }
        if (i == n) {
            list.add(value)
            return true
        }
        return false
    }

    /** Dense append of [items] when [isPlainDense]; `false` otherwise. */
    fun tryAppendDense(items: Array<Any?>): Boolean {
        if (!isPlainDense) return false
        for (v in items) list.add(v)
        return true
    }

    private fun setPrototypeChecked(proto: ObjectLike?) {
        if (proto === prototype) return
        if (nonExtensible) throw JsErrorException.typeError("#<Array> is not extensible")
        var p = proto
        while (p != null) {
            if (p === this) throw JsErrorException.typeError("Cyclic __proto__ value")
            p = p.prototype
        }
        prototype = proto
    }

    /**
     * Data-descriptor write (`Object.defineProperty` seam): the caller validated extensibility and
     * configurability. An index grows `length`; attributes are kept only when non-default.
     */
    fun defineOwn(name: String, value: Any?, attrs: Int) {
        if (name == "length") {
            setLength(Terms.toUint32(value))
            lengthWritable = (attrs and Attrs.WRITABLE) != 0
            return
        }
        val idx = parseArrayIndex(name)
        if (idx >= 0) {
            storeElem(idx, value)
            if (attrs != Attrs.DEFAULT) {
                val np = namedProps ?: LinkedHashMap<String, PropertySlot>().also { namedProps = it }
                np[name] = DataSlot(name, value).also { it.attrs = attrs }
            } else {
                namedProps?.remove(name)
            }
            return
        }
        val np = namedProps ?: LinkedHashMap<String, PropertySlot>().also { namedProps = it }
        val s = np[name] as? DataSlot ?: DataSlot(name).also { np[name] = it }
        s.value = value
        s.attrs = attrs
    }

    /** Accessor-descriptor write; an index at or past `length` grows it. */
    fun defineOwnAccessor(name: String, getter: JsCallable?, setter: JsCallable?, attrs: Int) {
        val idx = parseArrayIndex(name)
        if (idx >= 0) {
            removeElem(idx)
            if (idx >= length) extendTo(idx + 1)
        }
        val np = namedProps ?: LinkedHashMap<String, PropertySlot>().also { namedProps = it }
        val s = np[name] as? AccessorSlot ?: AccessorSlot(name).also { np[name] = it }
        s.getter = getter
        s.setter = setter
        s.attrs = attrs
    }

    /** Attribute bits of an own property: `length` {writable}, slots, elements by integrity level. */
    fun getOwnAttrs(name: String): Int {
        if (name == "length") return if (lengthWritable) Attrs.WRITABLE else 0
        namedProps?.get(name)?.let { return it.attrs }
        val idx = parseArrayIndex(name)
        if (idx >= 0 && rawAt(idx) !== HOLE) {
            var attrs = Attrs.DEFAULT
            if (frozen) attrs = attrs and (Attrs.WRITABLE or Attrs.CONFIGURABLE).inv()
            else if (sealed) attrs = attrs and Attrs.CONFIGURABLE.inv()
            return attrs
        }
        return Attrs.DEFAULT
    }

    override fun removeMember(name: String) = removeMember(name, null, false)

    override fun removeMember(name: String, ctx: CoreContext?, strict: Boolean) {
        if (name == "length") {
            if (strict) JsObject.failNotConfigurable(name)
            return
        }
        val s = namedProps?.get(name)
        val idx = parseArrayIndex(name)
        val present = idx >= 0 && rawAt(idx) !== HOLE
        if (s == null && !present) return
        val attrs = if (s != null) s.attrs else getOwnAttrs(name)
        if ((attrs and Attrs.CONFIGURABLE) == 0) {
            if (strict) JsObject.failNotConfigurable(name)
            return
        }
        namedProps?.remove(name)
        // deleting never shrinks the array: the element position becomes a hole
        if (present) removeElem(idx)
        if (sparse?.isEmpty() == true) normalize()
    }

    // ---- enumeration

    /** Own index keys ascending: elements plus accessor-only descriptors. */
    fun ownIndices(): List<Long> {
        val out = ArrayList<Long>()
        val np = namedProps
        for (i in list.indices) {
            if (list[i] !== HOLE || (np != null && np.containsKey(i.toString()))) out.add(i.toLong())
        }
        val high = HashSet<Long>()
        sparse?.keys?.let { high.addAll(it) }
        np?.keys?.forEach { k ->
            val idx = parseArrayIndex(k)
            if (idx >= list.size) high.add(idx)
        }
        out.addAll(high.sorted())
        return out
    }

    /** Own string keys in spec order: indices, `length`, then named properties. */
    fun ownKeysList(): List<String> {
        val out = ArrayList<String>()
        for (i in ownIndices()) out.add(i.toString())
        out.add("length")
        namedProps?.keys?.forEach { if (parseArrayIndex(it) < 0) out.add(it) }
        return out
    }

    /** Data snapshot of the present elements and named properties (accessors read as `null`). */
    override fun toMap(): Map<String, Any?> {
        val m = LinkedHashMap<String, Any?>()
        for (i in ownIndices()) {
            val k = i.toString()
            val slot = namedProps?.get(k)
            m[k] = if (slot != null) (slot as? DataSlot)?.value else rawAt(i)
        }
        namedProps?.forEach { (k, s) -> if (parseArrayIndex(k) < 0) m[k] = (s as? DataSlot)?.value }
        return m
    }

    /**
     * Enumerable own entries (elements ascending, then named properties); holes are skipped. With a
     * [ctx], accessors run their getters. Values are read at yield time.
     */
    fun jsEntries(ctx: CoreContext?): Iterable<KeyValue> = Iterable {
        object : Iterator<KeyValue> {
            var index = 0
            var high: List<Long>? = null
            var highPos = 0
            var named: Iterator<PropertySlot>? = null
            var peeked: KeyValue? = null
            var yielded = 0

            private fun entryAt(i: Long): KeyValue? {
                val key = i.toString()
                val s = namedProps?.get(key)
                if (s != null) {
                    if (!s.isEnumerable) return null
                    val v = if (ctx != null) s.read(this@JsArray, ctx) else (s as? DataSlot)?.value
                    return KeyValue(this@JsArray, yielded++, key, v)
                }
                val v = rawAt(i)
                if (v === HOLE) return null
                return KeyValue(this@JsArray, yielded++, key, v)
            }

            private fun advance(): Boolean {
                while (index < list.size) {
                    val e = entryAt(index++.toLong())
                    if (e != null) {
                        peeked = e
                        return true
                    }
                }
                var h = high
                if (h == null) {
                    val keys = HashSet<Long>()
                    sparse?.keys?.let { keys.addAll(it) }
                    namedProps?.keys?.forEach { k ->
                        val idx = parseArrayIndex(k)
                        if (idx >= list.size) keys.add(idx)
                    }
                    h = keys.sorted()
                    high = h
                }
                while (highPos < h.size) {
                    val e = entryAt(h[highPos++])
                    if (e != null) {
                        peeked = e
                        return true
                    }
                }
                var n = named
                if (n == null) {
                    n = (namedProps?.values?.toList() ?: emptyList()).iterator()
                    named = n
                }
                while (n.hasNext()) {
                    val s = n.next()
                    if (!s.isEnumerable || parseArrayIndex(s.name) >= 0) continue
                    val v = if (ctx != null) s.read(this@JsArray, ctx) else (s as? DataSlot)?.value
                    peeked = KeyValue(this@JsArray, yielded++, s.name, v)
                    return true
                }
                peeked = null
                return false
            }

            override fun hasNext(): Boolean = peeked != null || advance()

            override fun next(): KeyValue {
                if (peeked == null && !advance()) throw NoSuchElementException()
                val e = peeked!!
                peeked = null
                return e
            }
        }
    }

    /** `Array.prototype.values` over this array: live length, holes read as `undefined`. */
    fun valuesIterator(ctx: CoreContext? = null): JsIterator = object : JsIterator {
        var i = 0L

        override fun hasNext(): Boolean = i < length

        override fun next(): Any? {
            if (i >= length) throw NoSuchElementException()
            return getIndexedValue(i++, this@JsArray, ctx)
        }
    }

    // ---- integrity levels

    override val isExtensible: Boolean get() = !nonExtensible

    override val isSealed: Boolean get() = sealed || frozen

    override val isFrozen: Boolean get() = frozen

    override fun setExtensible(extensible: Boolean) {
        if (!extensible) nonExtensible = true
    }

    override fun setSealed(sealed: Boolean) {
        if (!sealed) return
        nonExtensible = true
        this.sealed = true
        namedProps?.values?.forEach { it.attrs = it.attrs and Attrs.CONFIGURABLE.inv() }
    }

    override fun setFrozen(frozen: Boolean) {
        if (!frozen) return
        nonExtensible = true
        sealed = true
        this.frozen = true
        lengthWritable = false
        namedProps?.values?.forEach {
            it.attrs = it.attrs and Attrs.CONFIGURABLE.inv()
            if (it is DataSlot) it.attrs = it.attrs and Attrs.WRITABLE.inv()
        }
    }

    companion object {
        /** Sentinel for an absent element. */
        val HOLE: Any = object {
            override fun toString(): String = "<<hole>>"
        }

        /** Largest gap a write or `length` growth fills with holes before switching to sparse storage. */
        const val DENSE_GAP = 8192

        const val MAX_LENGTH = 4294967295L

        private const val PROTO = "__proto__"

        fun unwrapHole(v: Any?): Any? = if (v === HOLE) JsUndefined else v

        fun numberOf(l: Long): Number = if (l <= Int.MAX_VALUE) l.toInt() else l.toDouble()

        /** `Array(n)`-style array of [length] holes (RangeError above 2^32-1). */
        fun ofLength(length: Long): JsArray {
            if (length < 0 || length > MAX_LENGTH) throw JsErrorException.rangeError("Invalid array length")
            return JsArray().also { it.extendTo(length) }
        }
    }
}
