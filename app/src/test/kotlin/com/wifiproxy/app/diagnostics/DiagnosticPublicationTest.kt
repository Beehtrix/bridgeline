package com.wifiproxy.app.diagnostics

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.*

class DiagnosticPublicationTest {
    @Test fun `revocation after preflight prevents publication of sensitive attachment`() {
        var now = 0L
        val capture = AdvancedCapture({ now }, { 0L })
        capture.start()
        capture.setIncludeDestinations(true)
        val snapshot = capture.snapshot(true)
        assertTrue(capture.authorizes(snapshot))
        // URI/intent preparation can run after this preflight and before publication.
        now = AdvancedCapture.DURATION_MS
        var published = false
        assertFalse(capture.publish(snapshot) { published = true })
        assertFalse(published)
    }

    @Test fun `revocation cannot interleave final authorization and publication`() {
        val capture = AdvancedCapture({ 0L }, { 0L })
        capture.start()
        capture.setIncludeDestinations(true)
        val snapshot = capture.snapshot(true)
        val insidePublication = CountDownLatch(1)
        val continuePublication = CountDownLatch(1)
        val revokeStarted = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)
        try {
            val publication = executor.submit<Boolean> {
                capture.publish(snapshot) {
                    insidePublication.countDown()
                    check(continuePublication.await(5, TimeUnit.SECONDS))
                    assertTrue(capture.authorizes(snapshot))
                }
            }
            assertTrue(insidePublication.await(5, TimeUnit.SECONDS))
            val revocation = executor.submit {
                revokeStarted.countDown()
                capture.stop()
            }
            assertTrue(revokeStarted.await(5, TimeUnit.SECONDS))
            assertFalse(revocation.isDone)
            continuePublication.countDown()
            assertTrue(publication.get(5, TimeUnit.SECONDS))
            revocation.get(5, TimeUnit.SECONDS)
            assertFalse(capture.authorizes(snapshot))
        } finally {
            continuePublication.countDown()
            executor.shutdownNow()
        }
    }
}
