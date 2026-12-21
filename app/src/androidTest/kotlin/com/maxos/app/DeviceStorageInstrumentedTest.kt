package com.maxos.app

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.maxos.app.access.MaxOsAccessibilityService
import com.maxos.app.observer.ObserverRetention
import com.maxos.app.storage.ConversationStore
import com.maxos.app.storage.MemoryStore
import com.maxos.app.storage.SecureApiKeyStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DeviceStorageInstrumentedTest {
    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun apiKeyIsEncryptedAtRestAndCleared() {
        val store = SecureApiKeyStore(context)
        val key = "test-key-1234567890-abcdef"
        try {
            store.set(key)
            assertEquals(key, SecureApiKeyStore(context).get())
            val raw = context.getSharedPreferences("maxos_secure", Context.MODE_PRIVATE).all.values.joinToString(" ")
            assertFalse("plaintext key leaked into prefs", raw.contains(key))
            store.clear()
            assertNull(SecureApiKeyStore(context).get())
        } finally {
            store.clear()
        }
    }

    @Test fun conversationStorePersistsEncryptedAndClears() {
        ConversationStore.open(context).clear()
        val store = ConversationStore.open(context)
        try {
            assertTrue(store.append(true, "hello emulator test").isEmpty())
            val raw = context.getSharedPreferences("maxos_conversation", Context.MODE_PRIVATE).all.values.joinToString(" ")
            assertFalse("plaintext turn leaked into prefs", raw.contains("hello emulator test"))
            assertEquals(listOf("hello emulator test"), ConversationStore.open(context).turns().map { it.text })
        } finally {
            store.clear()
        }
        assertTrue(ConversationStore.open(context).turns().isEmpty())
    }

    @Test fun observerRetentionPersistsChoice() {
        val policy = ObserverRetention.open(context)
        val original = policy.days()
        try {
            policy.setDays(90)
            assertEquals(90, ObserverRetention.open(context).days())
            policy.setDays(ObserverRetention.KEEP_ALL)
            assertEquals(ObserverRetention.KEEP_ALL, ObserverRetention.open(context).days())
        } finally {
            policy.setDays(original)
        }
    }

    @Test fun memoryStoreEncryptsNotesAndForgetsThem() {
        val memory = MemoryStore.open(context)
        val marker = "note-${System.nanoTime()}"
        memory.forgetEverything()
        try {
            assertTrue(memory.remember(marker))
            assertFalse(memory.remember("my password is hunter2"))
            val raw = context.getSharedPreferences("maxos_memory", Context.MODE_PRIVATE).all.values.joinToString(" ")
            assertFalse("plaintext note leaked into prefs", raw.contains(marker))
            assertTrue(MemoryStore.open(context).facts.any { it.text == marker })
        } finally {
            memory.forgetEverything()
        }
        assertTrue(MemoryStore.open(context).facts.none { it.text == marker })
    }

    @Test fun debugBuildDeclaresAccessibilityServiceAndPhoneControl() {
        assertTrue(BuildConfig.PHONE_CONTROL)
        val services = context.packageManager.queryIntentServices(
            Intent("android.accessibilityservice.AccessibilityService").setPackage(context.packageName),
            PackageManager.GET_META_DATA
        )
        assertTrue(
            "debug build must register the accessibility service",
            services.any { it.serviceInfo.name == MaxOsAccessibilityService::class.java.name }
        )
    }
}
