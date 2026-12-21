package com.docuflow.pdf

import com.docuflow.pdf.ai.AiException
import com.docuflow.pdf.ai.GeminiClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Checks the Gemini client against the real API. The online tests run only when a key is given:
 * GEMINI_API_KEY=... ./gradlew :app:testDebugUnitTest
 */
class GeminiClientTest {
    private val key = System.getenv("GEMINI_API_KEY").orEmpty()

    @Test fun answersFromTheDocument() {
        assumeTrue("GEMINI_API_KEY is not set", key.isNotBlank())
        val out = GeminiClient.generate(key, "You are a helpful document assistant. Answer in plain text.",
            "Summarize the document below in one sentence.\n\n<document>\nRevenue grew 12% to 4.2 million euros, " +
                "driven by the new mobile app. Costs rose 5%.\n</document>")
        assertTrue(out, out.contains("12") && out.contains("4.2"))
    }

    @Test fun badKeyGivesAClearMessage() {
        assumeTrue("GEMINI_API_KEY is not set", key.isNotBlank()) // needs the network, like the test above
        try {
            GeminiClient.generate("AIzaSyThisKeyIsNotValid000000000000000", "Be brief.", "Hello")
            fail("an invalid key was accepted")
        } catch (e: AiException) {
            assertTrue(e.message, e.message!!.contains("not valid"))
        }
    }

    @Test fun markdownBecomesPlainText() {
        assertEquals("Title\n- one\n  - two bold", GeminiClient.plain("## Title\n* one\n  * two **bold**"))
    }
}
