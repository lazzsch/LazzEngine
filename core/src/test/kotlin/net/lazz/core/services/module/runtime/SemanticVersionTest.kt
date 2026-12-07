package net.lazz.core.services.module.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SemanticVersionTest {

    @Test
    fun `parses and orders semantic versions`() {
        assertEquals(SemanticVersion(1, 2, 3), SemanticVersion.parse("1.2.3"))
        assertEquals(SemanticVersion(1, 2, 0), SemanticVersion.parse("1.2"))
        assertEquals(SemanticVersion(1, 0, 0), SemanticVersion.parse("v1"))
        assertTrue(SemanticVersion.parse("1.2.3") > SemanticVersion.parse("1.2.2"))
        assertTrue(SemanticVersion.parse("2.0.0") > SemanticVersion.parse("1.99.99"))
        assertTrue(SemanticVersion.parse("1.0.0") > SemanticVersion.parse("1.0.0-rc.1"))
    }

    @Test
    fun `rejects invalid versions`() {
        assertFalse(SemanticVersion.parseOrNull("abc") != null)
        assertFalse(SemanticVersion.parseOrNull("1.x.3") != null)
    }

    @Test
    fun `constraints support exact ranges caret tilde and any`() {
        assertTrue(VersionConstraint.parse("*").accepts("9.9.9"))
        assertTrue(VersionConstraint.parse("").accepts("9.9.9"))
        assertTrue(VersionConstraint.parse("1.2.3").accepts("1.2.3"))
        assertFalse(VersionConstraint.parse("1.2.3").accepts("1.2.4"))
        assertTrue(VersionConstraint.parse(">=2.0.0 <3.0.0").accepts("2.5.0"))
        assertFalse(VersionConstraint.parse(">=2.0.0 <3.0.0").accepts("3.0.0"))
        assertTrue(VersionConstraint.parse("^2.1.0").accepts("2.9.0"))
        assertFalse(VersionConstraint.parse("^2.1.0").accepts("3.0.0"))
        assertTrue(VersionConstraint.parse("~2.1.0").accepts("2.1.9"))
        assertFalse(VersionConstraint.parse("~2.1.0").accepts("2.2.0"))
        assertTrue(VersionConstraint.parse(">=3.0.0 || <1.0.0").accepts("0.5.0"))
    }

    @Test
    fun `required and optional version checks`() {
        val requirement = DependencyRequirement("LazzPvP", VersionConstraint.parse(">=2.0.0 <3.0.0"))

        assertTrue(VersionCompatibility.check(requirement, "2.4.0") is VersionCheck.Compatible)
        assertTrue(VersionCompatibility.check(requirement, "1.9.9") is VersionCheck.Incompatible)
        assertTrue(VersionCompatibility.check(requirement, "not-a-version") is VersionCheck.UnknownVersion)
    }
}
