package dev.venus.embr

import dev.venus.embr.data.HeadlessMessenger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The messenger wraps its list in response.conversations; that nesting cost a round trip. */
class MessageCountTest {

    @Test
    fun sumsUnreadAcrossConversations() {
        val body = """
            {"meta":{"status":200,"msg":"OK"},"response":{"conversations":[
              {"id":1,"unread_messages_count":2},
              {"id":2,"unread_messages_count":0},
              {"id":3,"unread_messages_count":1}
            ]}}
        """.trimIndent()
        val reply = """{"status":200,"body":${'"' + body.replace("\"", "\\\"").replace("\n", "\\n") + '"'}}"""
        assertEquals(3, HeadlessMessenger.parseUnread(reply))
    }

    @Test
    fun emptyListIsZeroUnread() {
        val body = """{"meta":{"status":200},"response":{"conversations":[]}}"""
        val reply = """{"status":200,"body":${'"' + body.replace("\"", "\\\"") + '"'}}"""
        assertEquals(0, HeadlessMessenger.parseUnread(reply))
    }

    @Test
    fun refusalIsNotACount() {
        assertNull(HeadlessMessenger.parseUnread("""{"status":401,"body":"nope"}"""))
    }
}
