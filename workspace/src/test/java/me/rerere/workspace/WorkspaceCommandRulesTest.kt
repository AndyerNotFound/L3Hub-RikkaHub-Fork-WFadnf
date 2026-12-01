package me.rerere.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceCommandRulesTest {
    @Test
    fun `bare wildcard blocks matching segment`() {
        val rules = WorkspaceCommandRules.parse("rm -rf *\n# comment\n\n")
        val match = WorkspaceCommandRules.findBlocked("echo ok; RM -RF /", rules)
        assertEquals(1, match?.line)
        assertEquals("RM -RF /", match?.segment)
    }

    @Test
    fun `glob prefix and regex prefix are supported`() {
        val rules = WorkspaceCommandRules.parse(
            """
            glob:git push *
            regex:\bsudo\s+apt\b
            """.trimIndent()
        )
        assertEquals(1, WorkspaceCommandRules.findBlocked("git push origin main", rules)?.line)
        assertEquals(2, WorkspaceCommandRules.findBlocked("sudo apt install curl", rules)?.line)
        assertNull(WorkspaceCommandRules.findBlocked("git status", rules))
    }

    @Test
    fun `quoted operators are not split into executable segments`() {
        val rules = WorkspaceCommandRules.parse("glob:a;b")
        assertNull(WorkspaceCommandRules.findBlocked("echo 'a;b'", rules))
    }

    @Test
    fun `invalid regex reports its line`() {
        val error = assertThrows(IllegalArgumentException::class.java) {
            WorkspaceCommandRules.parse("regex:[")
        }
        assertTrue(error.message.orEmpty().contains("line 1"))
    }

    @Test
    fun `disabled interception does not parse rules`() {
        WorkspaceCommandRules.requireAllowed("anything", enabled = false, rulesText = "regex:[")
    }

    @Test
    fun `enabled interception rejects a matching command`() {
        val error = assertThrows(WorkspaceCommandBlockedException::class.java) {
            WorkspaceCommandRules.requireAllowed(
                command = "echo ok && curl example.com",
                enabled = true,
                rulesText = "glob:curl *",
            )
        }
        assertEquals("curl example.com", error.match.segment)
    }

    @Test
    fun `empty or comment only rules block nothing`() {
        assertEquals(0, WorkspaceCommandRules.validate("# only a comment\n   \n"))
        val rules = WorkspaceCommandRules.parse("# only a comment\n   \n")
        assertTrue(rules.isEmpty())
        assertNull(WorkspaceCommandRules.findBlocked("rm -rf /", rules))
    }

    @Test
    fun `backslash newline continuation is joined like the shell does`() {
        val rules = WorkspaceCommandRules.parse("glob:rm -rf /\nregex:\\brm\\s+-rf\\b")
        val match = WorkspaceCommandRules.findBlocked("rm -r\\\nf /", rules)
        assertEquals(1, match?.line)
        assertEquals("rm -rf /", match?.segment)
    }

    @Test
    fun `escaped and doubled backslashes outside a continuation are kept`() {
        val rules = WorkspaceCommandRules.parse("glob:echo a\\b\n glob:echo c\\\\d")
        assertEquals("echo a\\b", WorkspaceCommandRules.findBlocked("echo a\\b", rules)?.segment)
        assertEquals("echo c\\\\d", WorkspaceCommandRules.findBlocked("echo c\\\\d", rules)?.segment)
    }

    @Test
    fun `regex rule reaches commands wrapped in quotes`() {
        val rules = WorkspaceCommandRules.parse("regex:\\brm\\s+-rf\\b")
        assertEquals("sh -c 'rm -rf /'", WorkspaceCommandRules.findBlocked("sh -c 'rm -rf /'", rules)?.segment)
    }
}
