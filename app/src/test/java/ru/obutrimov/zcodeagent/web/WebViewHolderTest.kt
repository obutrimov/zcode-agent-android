package ru.obutrimov.zcodeagent.web

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebViewHolderTest {

    @After
    fun noActivityLeft() {
        while (WebViewHolder.activityAlive) WebViewHolder.activityDestroyed()
    }

    @Test
    fun activityIsNotAliveBeforeCreate() {
        assertFalse(WebViewHolder.activityAlive)
    }

    @Test
    fun activityIsAliveBetweenCreateAndDestroy() {
        WebViewHolder.activityCreated()
        assertTrue(WebViewHolder.activityAlive)
        WebViewHolder.activityDestroyed()
        assertFalse(WebViewHolder.activityAlive)
    }

    @Test
    fun extraDestroyKeepsCounterAtZero() {
        WebViewHolder.activityDestroyed()
        WebViewHolder.activityCreated()
        assertTrue(WebViewHolder.activityAlive)
        WebViewHolder.activityDestroyed()
        assertFalse(WebViewHolder.activityAlive)
    }
}
