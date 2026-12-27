package perfettolab

import java.math.BigInteger
import java.math.BigDecimal
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest

/** Small strict JSON codec for evidence contracts, not a JSON Schema implementation. */
object Json {
    fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    fun parse(bytes: ByteArray): Any? {
        require(bytes.size <= 5_000_000) { "Input exceeds 5 MB" }
        val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
        return Parser(text).parse()
    }
    private class Parser(val s: String) {
        var i = 0
        fun ws() { while (i < s.length && s[i] in " \r\n\t") i++ }
        fun take(c: Char): Boolean { ws(); return if (i < s.length && s[i] == c) { i++; true } else false }
        fun parse(): Any? { val result = value(0); ws(); require(i == s.length) { "Trailing JSON content" }; return result }
        fun value(depth: Int): Any? {
            require(depth <= 64) { "JSON nesting exceeds 64" }; ws(); require(i < s.length) { "Unexpected JSON end" }
            return when (s[i]) {
                '"' -> string()
                '{' -> { i++; val m = linkedMapOf<String, Any?>(); if (!take('}')) { do { ws(); require(i < s.length && s[i] == '"'); val k = string(); require(!m.containsKey(k)) { "Duplicate JSON key" }; require(take(':')); m[k] = value(depth+1) } while(take(',')); require(take('}')) }; m }
                '[' -> { i++; val a = mutableListOf<Any?>(); if (!take(']')) { do { a.add(value(depth+1)) } while(take(',')); require(take(']')) }; a }
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> { val start=i; while(i<s.length && s[i] in "-+0123456789.eE") i++; val n=s.substring(start,i); require(Regex("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?").matches(n)) { "Invalid JSON number" }; if(n.any { it in ".eE" }) BigDecimal(n) else BigInteger(n) }
            }
        }
        fun literal(word: String, result: Any?): Any? { require(s.startsWith(word,i)); i+=word.length; return result }
        fun string(): String {
            require(s[i++]=='"'); val b=StringBuilder()
            while(i<s.length) { val c=s[i++]; if(c=='"') { val result=b.toString(); validUnicode(result); return result }; require(c.code>=32)
                if(c!='\\') b.append(c) else { require(i<s.length); when(val e=s[i++]) {
                    '"','\\','/' -> b.append(e); 'b' -> b.append('\b'); 'f' -> b.append('\u000c'); 'n' -> b.append('\n'); 'r' -> b.append('\r'); 't' -> b.append('\t')
                    'u' -> { require(i+4<=s.length); val hex=s.substring(i,i+4); require(hex.all { it in "0123456789abcdefABCDEF" }); b.append(hex.toInt(16).toChar()); i+=4 }
                    else -> error("Invalid JSON escape")
                } }
            }; throw IllegalArgumentException("Unterminated JSON string")
        }
    }
    private fun validUnicode(s: String) { var i=0; while(i<s.length) { val c=s[i++]; if(c.isHighSurrogate()) { require(i<s.length && s[i].isLowSurrogate()) { "Unpaired surrogate" }; i++ } else require(!c.isLowSurrogate()) { "Unpaired surrogate" } } }
    private fun quote(s: String): String { validUnicode(s); return buildString { append('"'); for(c in s) when(c) { '"' -> append("\\\""); '\\' -> append("\\\\"); '\b' -> append("\\b"); '\u000c' -> append("\\f"); '\n' -> append("\\n"); '\r' -> append("\\r"); '\t' -> append("\\t"); else -> if(c.code<32) append("\\u%04x".format(c.code)) else append(c) }; append('"') } }
    private val codePointOrder = Comparator<String> { a,b ->
        val x=a.codePoints().toArray(); val y=b.codePoints().toArray(); var result=0
        for(i in 0 until minOf(x.size,y.size)) { if(x[i]!=y[i]) { result=x[i].compareTo(y[i]); break } }
        if(result==0) x.size.compareTo(y.size) else result
    }
    fun canonical(value: Any?): ByteArray = (write(value)+"\n").toByteArray(Charsets.UTF_8)
    private fun write(v: Any?): String = when(v) {
        null -> "null"; is String -> quote(v); is Boolean, is BigInteger, is Int, is Long -> v.toString()
        is Map<*,*> -> { require(v.keys.all { it is String }); v.keys.map { it as String }.sortedWith(codePointOrder).joinToString(",","{","}") { quote(it)+":"+write(v[it]) } }
        is List<*> -> v.joinToString(",","[","]") { write(it) }
        else -> throw IllegalArgumentException("Not a contract JSON value: ${v.javaClass.name}")
    }
}

internal fun Any?.obj(): Map<String, Any?> { require(this is Map<*,*> && keys.all { it is String }) { "Expected object" }; @Suppress("UNCHECKED_CAST") return this as Map<String,Any?> }
internal fun Map<String,Any?>.required(k: String): Any? { require(containsKey(k)) { "Missing field: $k" }; return get(k) }
internal fun Any?.str(): String { require(this is String) { "Expected string" }; return this }
internal fun Any?.arr(): List<Any?> { require(this is List<*>) { "Expected array" }; return this }
