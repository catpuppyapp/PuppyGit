package com.catpuppyapp.puppygit.signing

import com.catpuppyapp.puppygit.settings.CommitSigningSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EffectiveSigningTest {
    private val provider = "org.sufficientlysecure.keychain"
    private val globalKey = CommitSigningSettings(enabled = true, providerPackage = provider, keyId = 0xAAL)
    private val noGlobalKey = CommitSigningSettings(enabled = false, providerPackage = provider, keyId = 0L)

    @Test
    fun followingGlobalUsesTheGlobalKey() {
        val effective = effectiveSigning(globalKey, RepoSigningChoice.FollowGlobal)

        assertTrue(effective.enabled)
        assertEquals(0xAAL, effective.keyId)
        assertEquals(SigningSource.GLOBAL, effective.source)
    }

    @Test
    fun aCustomKeyBeatsTheGlobalOne() {
        val effective = effectiveSigning(globalKey, RepoSigningChoice.Custom(0xBBL, "other.app"))

        assertTrue(effective.enabled)
        assertEquals(0xBBL, effective.keyId)
        assertEquals("other.app", effective.providerPackage)
        assertEquals(SigningSource.REPOSITORY, effective.source)
    }

    @Test
    fun aCustomKeyWorksWithoutAGlobalOne() {
        assertTrue(effectiveSigning(noGlobalKey, RepoSigningChoice.Custom(0xBBL, provider)).enabled)
    }

    @Test
    fun noKeyMeansNoSigning() {
        // no key anywhere
        assertFalse(effectiveSigning(noGlobalKey, RepoSigningChoice.FollowGlobal).enabled)
        // "None" for the repository, although there is a global key
        assertFalse(effectiveSigning(globalKey, RepoSigningChoice.Custom(0L, provider)).enabled)
        // a key without an app to sign with
        assertFalse(effectiveSigning(globalKey.copy(providerPackage = ""), RepoSigningChoice.FollowGlobal).enabled)
    }

    @Test
    fun aGlobalKeyWhichWasSwitchedOffStaysOff() {
        // the setting before "Sign commits" and the key were merged: key chosen, signing off
        val old = CommitSigningSettings(enabled = false, providerPackage = provider, keyId = 0xAAL)

        val effective = effectiveSigning(old, RepoSigningChoice.FollowGlobal)

        assertFalse(effective.enabled)
        assertEquals(0L, effective.keyId)
    }

    @Test
    fun readsTheRepositoryConfig() {
        assertEquals(RepoSigningChoice.FollowGlobal, parseRepoSigning("", ""))
        assertEquals(RepoSigningChoice.FollowGlobal, parseRepoSigning("   ", provider))
        assertEquals(RepoSigningChoice.Custom(0L, provider), parseRepoSigning("none", provider))
        assertEquals(RepoSigningChoice.Custom(0L, provider), parseRepoSigning("NONE", provider))
        assertEquals(RepoSigningChoice.Custom(0x0123456789ABCDEFL, provider), parseRepoSigning("0x0123456789ABCDEF", provider))
        assertEquals(RepoSigningChoice.Custom(0x0123456789ABCDEFL, provider), parseRepoSigning("0123456789abcdef", provider))
        // key ids use all 64 bits
        assertEquals(RepoSigningChoice.Custom(-1L, provider), parseRepoSigning("0xFFFFFFFFFFFFFFFF", provider))
    }

    @Test
    fun aGarbledEntryFollowsTheGlobalSettingInsteadOfGuessingAKey() {
        assertEquals(RepoSigningChoice.FollowGlobal, parseRepoSigning("not a key", provider))
        assertEquals(RepoSigningChoice.FollowGlobal, parseRepoSigning("0xZZZ", provider))
    }

    @Test
    fun whatIsWrittenIsReadBack() {
        for (keyId in listOf(0L, 0xAAL, -1L, 0x0123456789ABCDEFL)) {
            val text = repoSigningKeyText(keyId)

            assertEquals(RepoSigningChoice.Custom(keyId, provider), parseRepoSigning(text, provider))
        }
        assertEquals("none", repoSigningKeyText(0L))
    }
}
