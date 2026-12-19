package com.maxos.app.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryStoreTest {
    private val disk = HashMap<String, String?>()
    private var time = 0L
    private fun store() = MemoryStore(disk::get, disk::set) { time }

    @Test
    fun factsSurviveARestartAndCanBeForgotten() {
        store().remember("The user's name is Ana.")
        store().remember("the user's name is ana.")
        store().remember("Likes window seats.")
        assertEquals(listOf(1, 2), store().facts.map { it.id })
        assertTrue("window seats" in store().notes()!!)
        assertTrue(store().forget(1))
        assertFalse(store().forget(1))
        assertEquals(listOf("Likes window seats."), store().facts.map { it.text })
    }

    @Test
    fun secretsAreNeverWritten() {
        val m = store()
        assertFalse(m.remember("My password is hunter2"))
        assertFalse(m.remember("Card 4111 1111 1111 1111"))
        m.addTurn(true, "the OTP is 99 12")
        m.addTurn(true, "call 0917 555 1234")
        val all = disk.values.joinToString()
        listOf("hunter2", "4111", "99 12", "555").forEach { assertFalse(it, it in all) }
    }

    @Test
    fun lastConversationIsCarriedIntoTheNextSession() {
        store().beginSession()
        store().addTurn(true, "Let's plan Cebu")
        store().addTurn(false, "Beach first?")
        assertEquals("User: Let's plan Cebu\nYou: Beach first?", store().currentTalk())
        time = 2 * 3_600_000
        store().beginSession()
        assertEquals("", store().currentTalk())
        assertTrue(store().notes()!!.contains("2 hours ago:\nUser: Let's plan Cebu"))
        time = 8 * 86_400_000L
        assertNull(store().notes())
    }

    @Test
    fun switchedOffMemoryIsNeitherWrittenNorUsed() {
        store().remember("Likes tea.")
        store().enabled = false
        store().addTurn(true, "hello")
        assertEquals("", store().currentTalk())
        assertNull(store().notes())
        store().forgetEverything()
        assertTrue(store().facts.isEmpty())
    }
}
