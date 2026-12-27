package org.perfettolab.foundation

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test

class PersistentAttemptGateTest {
    private fun memoryPrefs(): SharedPreferences {
        val data=mutableMapOf<String,String>()
        val editor=Proxy.newProxyInstance(SharedPreferences.Editor::class.java.classLoader,arrayOf(SharedPreferences.Editor::class.java)) { proxy, method, args ->
            when(method.name) {
                "putString" -> { data[args!![0] as String]=args[1] as String; proxy }
                "remove" -> { data.remove(args!![0] as String); proxy }
                "commit" -> true
                else -> error("Unexpected editor call: ${method.name}")
            }
        } as SharedPreferences.Editor
        return Proxy.newProxyInstance(SharedPreferences::class.java.classLoader,arrayOf(SharedPreferences::class.java)) { _, method, args ->
            when(method.name) {
                "contains" -> data.containsKey(args!![0] as String)
                "getString" -> data[args!![0] as String] ?: args[1]
                "edit" -> editor
                else -> error("Unexpected preferences call: ${method.name}")
            }
        } as SharedPreferences
    }
    @Test fun staleOwnerCannotClearOrOverlap() {
        val prefs=memoryPrefs()
        assertTrue(PersistentAttemptGate.claim(prefs,"first")); assertFalse(PersistentAttemptGate.claim(prefs,"second"))
        assertFalse(PersistentAttemptGate.release(prefs,"second")); assertFalse(PersistentAttemptGate.claim(prefs,"second"))
        assertTrue(PersistentAttemptGate.release(prefs,"first")); assertTrue(PersistentAttemptGate.claim(prefs,"second"))
    }
}
