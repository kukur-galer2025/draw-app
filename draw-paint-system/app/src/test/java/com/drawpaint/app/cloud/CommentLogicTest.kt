package com.drawpaint.app.cloud

import com.drawpaint.app.data.cloud.CloudRole
import com.drawpaint.app.data.cloud.Comments
import com.drawpaint.app.data.cloud.NoteComment
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CommentLogicTest {
    private fun c(id: String, page: String = "p1", parent: String? = null, x: Float = 0f, y: Float = 0f, user: Long = 1, resolved: Boolean = false) =
        NoteComment(id, page, parent, "isi $id", x, y, user, "U$user", "#4F46E5", resolved, "2026-12-23T10:00:00Z")

    @Test
    fun threadsGroupRepliesUnderTheirRoot() {
        val t = Comments.threads(listOf(c("a"), c("r1", parent = "a"), c("b", page = "p2"), c("r2", parent = "a")))
        assertEquals(listOf("a", "b"), t.map { it.root.id })
        assertEquals(listOf("r1", "r2"), t[0].replies.map { it.id })
        assertTrue(t[1].replies.isEmpty())
    }

    @Test
    fun hitPicksTheNearestVisiblePinOnThisPage() {
        val t = Comments.threads(listOf(c("a", x = 100f, y = 100f), c("b", x = 130f, y = 100f), c("done", x = 200f, y = 200f, resolved = true),
            c("other", page = "p2", x = 100f, y = 100f)))
        assertEquals("b", Comments.hit(t, "p1", 125f, 102f, 20f, false)?.root?.id)
        assertNull(Comments.hit(t, "p1", 300f, 300f, 20f, false))
        assertNull(Comments.hit(t, "p1", 200f, 200f, 20f, false))
        assertEquals("done", Comments.hit(t, "p1", 200f, 200f, 20f, true)?.root?.id)
    }

    @Test
    fun permissionsFollowAuthorAndRole() {
        val mine = c("a", user = 1)
        val reply = c("r", parent = "a", user = 2)
        assertTrue(Comments.canEdit(mine, 1)); assertFalse(Comments.canEdit(mine, 2))
        assertTrue(Comments.canResolve(mine, 2, CloudRole.EDITOR))
        assertFalse(Comments.canResolve(mine, 2, CloudRole.VIEWER))
        assertFalse(Comments.canResolve(reply, 2, CloudRole.OWNER))
        assertTrue(Comments.canDelete(reply, 9, CloudRole.OWNER))
        assertFalse(Comments.canDelete(reply, 9, CloudRole.EDITOR))
    }

    @Test
    fun parsingSkipsCommentsOnPagesNotOnThisDevice() {
        val o = JSONObject().put("id", "c1").put("page_id", "remote1").put("parent_id", JSONObject.NULL).put("body", "Halo")
            .put("x", 12.5).put("y", 30).put("user", JSONObject.NULL).put("resolved_at", JSONObject.NULL).put("created_at", "2026-12-23T10:00:00Z")
        val parsed = NoteComment.from(o) { if (it == "remote1") "local1" else null }!!
        assertEquals("local1", parsed.pageId)
        assertTrue(parsed.isRoot)
        assertEquals("Anggota terhapus", parsed.userName)
        assertFalse(parsed.resolved)
        assertNull(NoteComment.from(o.put("page_id", "unknown")) { null })
    }
}
