package com.catpuppyapp.puppygit.signing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SigningLogicTest {
    private val armored = "-----BEGIN PGP SIGNATURE-----\n\niQEzBAABCgAd\n=abcd\n-----END PGP SIGNATURE-----"

    @Test
    fun signatureUsesLfAndHasNoTrailingNewline() {
        val fromProvider = (armored.replace("\n", "\r\n") + "\r\n").toByteArray()

        assertEquals(armored, normalizeArmoredSignature(fromProvider))
    }

    @Test
    fun signatureWhichIsNotArmoredIsRejected() {
        assertNull(normalizeArmoredSignature(ByteArray(0)))
        assertNull(normalizeArmoredSignature(byteArrayOf(0x89.toByte(), 1, 2)))
        assertNull(normalizeArmoredSignature("-----BEGIN PGP SIGNATURE-----\ntruncated".toByteArray()))
    }

    @Test
    fun splitsSignedCommitIntoContentAndSignature() {
        val header = "tree 1234\nparent 5678\nauthor a <a@b> 1 +0000\ncommitter a <a@b> 1 +0000\n"
        val signedHeader = header + "gpgsig " + armored.replace("\n", "\n ") + "\n"

        val data = splitSignedCommit(signedHeader, "subject\n\nbody\n")!!

        assertEquals("$header\nsubject\n\nbody\n", data.content)
        assertEquals(armored + "\n", data.signature)
    }

    @Test
    fun keepsOtherMultiLineHeaders() {
        val mergeTag = "mergetag object 1\n type commit\n"
        val data = splitSignedCommit("tree 1\ngpgsig a\n b\n$mergeTag", "m")!!

        assertEquals("tree 1\n$mergeTag\nm", data.content)
        assertEquals("a\nb\n", data.signature)
    }

    @Test
    fun unsignedCommitHasNoSignature() {
        assertNull(splitSignedCommit("tree 1234\n", "subject"))
    }

    @Test
    fun keyIdIsPaddedHex() {
        assertEquals("0x00000000000000FF", formatKeyId(255L))
        assertEquals("0xFFFFFFFFFFFFFFFF", formatKeyId(-1L))
    }

    @Test
    fun rewritesTargetAndEverythingBuiltOnIt() {
        // a - b - c - m(c, side), side is based on a
        val commits = listOf("b" to listOf("a"), "side" to listOf("a"), "c" to listOf("b"), "m" to listOf("c", "side"))

        assertEquals(listOf("b", "c", "m"), commitsToRewrite(commits, "b"))
        assertEquals(listOf("side", "m"), commitsToRewrite(commits, "side"))
        assertEquals(listOf("m"), commitsToRewrite(commits, "m"))
        assertEquals(emptyList<String>(), commitsToRewrite(commits, "other"))
    }

    @Test
    fun onlyUtf8MessagesCanBeReused() {
        assertTrue(isUtf8Encoding(null))
        assertTrue(isUtf8Encoding("utf-8"))
        assertTrue(isUtf8Encoding("UTF8"))
        assertFalse(isUtf8Encoding("ISO-8859-1"))
    }

    @Test
    fun reflogMessage() {
        assertEquals("commit: subject", commitReflogMessage("subject\n\nbody", amend = false, parentCount = 1))
        assertEquals("commit (initial): subject", commitReflogMessage("subject", amend = false, parentCount = 0))
        assertEquals("commit (merge): subject", commitReflogMessage("subject", amend = false, parentCount = 2))
        assertEquals("commit (amend): subject", commitReflogMessage("subject", amend = true, parentCount = 2))
    }

    @Test
    fun retriesWithTheRequestReturnedByUserInteraction() {
        val executed = mutableListOf<String>()

        val result = runOpenPgpRequest<String, String, String>(
            initialRequest = "first",
            execute = {
                executed.add(it)
                if (it == "first") OpenPgpReply.UserInteractionRequired("passphrase") else OpenPgpReply.Success("signature")
            },
            interact = { pendingIntent, lastRequest -> "$lastRequest+$pendingIntent" },
            cancelledMessage = "cancelled",
        )

        assertEquals("signature", result)
        assertEquals(listOf("first", "first+passphrase"), executed)
    }

    @Test
    fun cancelledUserInteractionFails() {
        val e = assertThrows(OpenPgpSigningException::class.java) {
            runOpenPgpRequest<String, String, String>(
                initialRequest = "first",
                execute = { OpenPgpReply.UserInteractionRequired("passphrase") },
                interact = { _, _ -> null },
                cancelledMessage = "cancelled",
            )
        }

        assertEquals("cancelled", e.message)
    }

    @Test
    fun providerErrorFails() {
        val e = assertThrows(OpenPgpSigningException::class.java) {
            runOpenPgpRequest<String, String, String>(
                initialRequest = "first",
                execute = { OpenPgpReply.Failure("key revoked") },
                interact = { _, last -> last },
                cancelledMessage = "cancelled",
            )
        }

        assertEquals("key revoked", e.message)
    }

    @Test
    fun endlessUserInteractionIsStopped() {
        var interactions = 0

        assertThrows(OpenPgpSigningException::class.java) {
            runOpenPgpRequest<String, String, String>(
                initialRequest = "first",
                execute = { OpenPgpReply.UserInteractionRequired("again") },
                interact = { _, last -> interactions++; last },
                cancelledMessage = "cancelled",
                maxInteractions = 3,
            )
        }

        assertEquals(3, interactions)
    }
}
