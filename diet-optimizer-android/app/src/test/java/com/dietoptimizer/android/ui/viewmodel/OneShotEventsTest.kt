package com.dietoptimizer.android.ui.viewmodel

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OneShotEventsTest {

    @Test
    fun listeningScreenGetsTheMessageOnce() = runBlocking {
        val events = OneShotEvents<String>()
        val received = async(start = CoroutineStart.UNDISPATCHED) { events.events.take(1).toList() }
        assertTrue(events.send("Страву успішно замінено, кошик перераховано"))
        assertEquals(listOf("Страву успішно замінено, кошик перераховано"), received.await())

        // Подія вже показана: новий слухач (інший екран) її не отримує
        val later = withTimeoutOrNull(200) { events.events.first() }
        assertNull(later)
    }

    @Test
    fun messageWithoutListenerIsDroppedNotShownLater() = runBlocking {
        val events = OneShotEvents<String>()
        assertFalse(events.send("Страву успішно замінено, кошик перераховано"))

        val later = withTimeoutOrNull(200) { events.events.first() }
        assertNull(later)
    }
}
