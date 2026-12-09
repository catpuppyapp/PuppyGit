package com.catpuppyapp.puppygit.signing

import kotlin.math.abs

/*
 * Pure logic of tag signing, no Android or libgit2 dependencies, so it can be unit tested.
 *
 * Unlike a commit, which holds its signature in a header, an annotated tag has the signature appended
 * to its message, and it signs every byte before the signature.
 */

enum class TagSignatureType(val beginLine: String) {
    OPENPGP("-----BEGIN PGP SIGNATURE-----"),
    OPENPGP_MESSAGE("-----BEGIN PGP MESSAGE-----"),
    SSH("-----BEGIN SSH SIGNATURE-----"),
    X509("-----BEGIN SIGNED MESSAGE-----"),
}

/** Where the signature starts and what it is: like git, the last line which begins a signature */
fun findTagSignature(text: String): Pair<Int, TagSignatureType>? {
    var found: Pair<Int, TagSignatureType>? = null
    var lineStart = 0
    while (lineStart < text.length) {
        TagSignatureType.entries.firstOrNull { text.startsWith(it.beginLine, lineStart) }?.let {
            found = lineStart to it
        }
        val lineEnd = text.indexOf('\n', lineStart)
        if (lineEnd < 0) break
        lineStart = lineEnd + 1
    }

    return found
}

/** The signed bytes of a tag object and its detached signature */
class SignedTagData(val content: ByteArray, val signature: ByteArray, val type: TagSignatureType)

/** @return null if the tag object has no signature */
fun splitSignedTag(raw: ByteArray): SignedTagData? {
    // one char per byte, so indexes are byte offsets, whatever the encoding of the tag is
    val (start, type) = findTagSignature(String(raw, Charsets.ISO_8859_1)) ?: return null
    return SignedTagData(raw.copyOfRange(0, start), raw.copyOfRange(start, raw.size), type)
}

/**
 * Content of an annotated tag object which points to a commit, this is what gets signed.
 * The message ends with a newline, so the signature starts on its own line.
 *
 * @param offsetMinutes time zone of the tagger, minutes east of UTC
 */
fun buildTagContent(
    targetCommitHex: String,
    tagName: String,
    taggerName: String,
    taggerEmail: String,
    epochSeconds: Long,
    offsetMinutes: Int,
    message: String,
): String {
    val sign = if (offsetMinutes < 0) "-" else "+"
    val offset = abs(offsetMinutes)
    val timeZone = sign + (offset / 60).toString().padStart(2, '0') + (offset % 60).toString().padStart(2, '0')

    return "object $targetCommitHex\n" +
            "type commit\n" +
            "tag $tagName\n" +
            "tagger $taggerName <$taggerEmail> $epochSeconds $timeZone\n" +
            "\n" +
            message.trimEnd() + "\n"
}

/** the tag object: signed content with the signature appended */
fun appendTagSignature(content: String, armoredSignature: String): ByteArray =
    (content + armoredSignature.trimEnd() + "\n").toByteArray(Charsets.UTF_8)

/** value of a header line of a tag object, e.g. "tag" or "object" */
fun tagHeaderValue(content: String, key: String): String? =
    content.substringBefore("\n\n").lineSequence()
        .firstOrNull { it.startsWith("$key ") }
        ?.substring(key.length + 1)
