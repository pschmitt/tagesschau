package dev.pschmitt.tagesschau

import io.sentry.SentryEvent
import io.sentry.protocol.SentryException
import io.sentry.protocol.SentryStackFrame
import io.sentry.protocol.SentryStackTrace
import io.sentry.protocol.SentryThread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class SentryEventScrubberTest {
    @Test
    fun scrubRemovesTextFromExceptionAndThreadStackData() {
        val exceptionFrame = sensitiveFrame()
        val threadFrame = sensitiveFrame()
        val exceptionTrace =
            SentryStackTrace(mutableListOf(exceptionFrame)).apply {
                registers = mutableMapOf("secret-register" to "private value")
                unknown = mutableMapOf<String, Any>("private-extra" to "private value")
            }
        val threadTrace =
            SentryStackTrace(mutableListOf(threadFrame)).apply {
                registers = mutableMapOf("secret-register" to "private value")
                unknown = mutableMapOf<String, Any>("private-extra" to "private value")
            }
        val exception =
            SentryException().apply {
                value = "private exception text"
                stacktrace = exceptionTrace
                unknown = mutableMapOf<String, Any>("private-extra" to "private value")
            }
        val thread =
            SentryThread().apply {
                name = "private thread name"
                stacktrace = threadTrace
                unknown = mutableMapOf<String, Any>("private-extra" to "private value")
            }
        val event =
            SentryEvent().apply {
                exceptions = listOf(exception)
                threads = listOf(thread)
                unknown = mutableMapOf<String, Any>("private-extra" to "private value")
                tags = mutableMapOf("device" to "private device")
                contexts["private-context"] = "private context"
            }

        assertSame(event, SentryEventScrubber.scrub(event))

        assertEquals("[redacted]", exception.value)
        assertNull(event.unknown)
        assertEquals(emptyMap<String, String>(), event.tags)
        assertEquals(true, event.contexts.isEmpty())
        assertNull(exception.unknown)
        assertNull(thread.name)
        assertNull(thread.unknown)
        listOf(exceptionTrace, threadTrace).forEach { trace ->
            assertNull(trace.registers)
            assertNull(trace.unknown)
        }
        listOf(exceptionFrame, threadFrame).forEach { frame ->
            assertNull(frame.vars)
            assertNull(frame.contextLine)
            assertNull(frame.preContext)
            assertNull(frame.postContext)
            assertNull(frame.unknown)
        }
    }

    private fun sensitiveFrame() =
        SentryStackFrame().apply {
            vars = mutableMapOf<String, Any>("private-value" to "account@example.test")
            contextLine = "private source line"
            preContext = mutableListOf("private preceding source")
            postContext = mutableListOf("private following source")
            unknown = mutableMapOf<String, Any>("private-extra" to "private value")
        }
}
