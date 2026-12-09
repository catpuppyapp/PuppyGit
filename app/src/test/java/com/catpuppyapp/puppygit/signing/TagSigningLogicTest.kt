package com.catpuppyapp.puppygit.signing

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TagSigningLogicTest {
    private val signature = "-----BEGIN PGP SIGNATURE-----\n\nabc\n-----END PGP SIGNATURE-----"
    private val hex = "0123456789012345678901234567890123456789"

    private fun content(message: String, offsetMinutes: Int = 480) =
        buildTagContent(hex, "v1.0", "A B", "a@b.c", 1700000000L, offsetMinutes, message)

    @Test
    fun contentHasTheFormatOfGit() {
        assertEquals(
            "object $hex\ntype commit\ntag v1.0\ntagger A B <a@b.c> 1700000000 +0800\n\nrelease\n",
            content("release")
        )
    }

    @Test
    fun timeZoneKeepsSignAndMinutes() {
        assertEquals("tagger A B <a@b.c> 1700000000 -0330", content("m", -210).lines()[3])
        assertEquals("tagger A B <a@b.c> 1700000000 -0030", content("m", -30).lines()[3])
        assertEquals("tagger A B <a@b.c> 1700000000 +0000", content("m", 0).lines()[3])
    }

    @Test
    fun messageEndsWithExactlyOneNewline() {
        assertEquals(content("a\n\nb"), content("a\n\nb\n\n\n"))
    }

    @Test
    fun signedTagSplitsBackIntoTheSignedBytes() {
        // multi byte characters must not move the split position
        val content = content("版本 🎉")
        val data = splitSignedTag(appendTagSignature(content, signature))!!
        assertArrayEquals(content.toByteArray(Charsets.UTF_8), data.content)
        assertEquals(signature + "\n", String(data.signature, Charsets.UTF_8))
        assertEquals(TagSignatureType.OPENPGP, data.type)
    }

    @Test
    fun theLastSignatureCounts() {
        val content = content("quoted:\n$signature")
        val data = splitSignedTag(appendTagSignature(content, signature))!!
        assertArrayEquals(content.toByteArray(Charsets.UTF_8), data.content)
    }

    @Test
    fun unsignedTagHasNoSignature() {
        assertNull(splitSignedTag(content("release").toByteArray()))
        // only at the start of a line
        assertNull(findTagSignature("see -----BEGIN PGP SIGNATURE-----\n"))
        assertNull(findTagSignature(""))
    }

    @Test
    fun otherFormatsAreFoundButAreNotOpenPgp() {
        for ((type, begin) in listOf(
            TagSignatureType.SSH to "-----BEGIN SSH SIGNATURE-----",
            TagSignatureType.X509 to "-----BEGIN SIGNED MESSAGE-----",
        )) {
            val data = splitSignedTag("m\n$begin\nabc\n".toByteArray())!!
            assertEquals(type, data.type)
            assertNull(normalizeArmoredSignature(data.signature))
        }
    }

    @Test
    fun headerValuesComeFromTheHeaderOnly() {
        val content = content("tag fake")
        assertEquals("v1.0", tagHeaderValue(content, "tag"))
        assertEquals(hex, tagHeaderValue(content, "object"))
        assertNull(tagHeaderValue(content("object fake"), "missing"))
    }
}
