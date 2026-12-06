package com.catpuppyapp.puppygit.signing

/*
 * Pure logic of commit signing, no Android or libgit2 dependencies, so it can be unit tested.
 */

private const val PGP_SIGNATURE_BEGIN = "-----BEGIN PGP SIGNATURE-----"
private const val PGP_SIGNATURE_END = "-----END PGP SIGNATURE-----"

class OpenPgpSigningException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/**
 * Convert a detached signature returned by an OpenPGP provider to the value of the `gpgsig` commit header.
 * Line endings become LF and there is no trailing newline, because libgit2 adds one itself.
 *
 * @return null if [signature] is not an ascii armored PGP signature
 */
fun normalizeArmoredSignature(signature: ByteArray): String? {
    val text = String(signature, Charsets.UTF_8).replace("\r", "").trim()
    return if (text.startsWith(PGP_SIGNATURE_BEGIN) && text.endsWith(PGP_SIGNATURE_END)) text else null
}

/** The signed data of a commit and its detached signature */
class SignedCommitData(val content: String, val signature: String)

/**
 * Split a commit object back into the content which was signed and the value of its `gpgsig` header.
 *
 * @param rawHeader header lines of the commit, each one ends with "\n"
 * @param rawMessage everything after the blank line which ends the header
 * @return null if the commit has no signature
 */
fun splitSignedCommit(rawHeader: String, rawMessage: String): SignedCommitData? {
    val header = StringBuilder()
    val signature = mutableListOf<String>()
    var inSignature = false

    for (line in rawHeader.removeSuffix("\n").split("\n")) {
        if (line.startsWith("gpgsig ")) {
            inSignature = true
            signature.add(line.removePrefix("gpgsig "))
        } else if (inSignature && line.startsWith(" ")) {
            // continuation line of a multi-line header value
            signature.add(line.substring(1))
        } else {
            inSignature = false
            header.append(line).append('\n')
        }
    }

    if (signature.isEmpty()) {
        return null
    }

    return SignedCommitData("$header\n$rawMessage", signature.joinToString("\n") + "\n")
}

/** an OpenPGP key id, formatted the way gpg and OpenKeychain show it */
fun formatKeyId(keyId: Long): String = "0x" + java.lang.Long.toHexString(keyId).uppercase().padStart(16, '0')

/**
 * Which commits must be recreated when [target] gets signed: [target] and everything built on top of it,
 * because a new commit id changes the parents of its children, which changes their ids too.
 *
 * @param commits commit ids with their parent ids, parents come before children
 * @return ids in the same order, empty if [target] is not in [commits]
 */
fun <T> commitsToRewrite(commits: List<Pair<T, List<T>>>, target: T): List<T> {
    val rewrite = LinkedHashSet<T>()
    for ((id, parents) in commits) {
        if (id == target || parents.any { it in rewrite }) {
            rewrite.add(id)
        }
    }

    return rewrite.toList()
}

/**
 * Commit messages are read and written as UTF-8, a commit with another encoding can't be restored byte by byte,
 * so it must not be recreated or verified.
 *
 * @param encoding value of the `encoding` commit header, null if the commit has none
 */
fun isUtf8Encoding(encoding: String?): Boolean =
    encoding == null || encoding.equals("UTF-8", ignoreCase = true) || encoding.equals("UTF8", ignoreCase = true)

/** Reflog message, same format as git and libgit2 use */
fun commitReflogMessage(message: String, amend: Boolean, parentCount: Int): String {
    val kind = when {
        amend -> " (amend)"
        parentCount == 0 -> " (initial)"
        parentCount > 1 -> " (merge)"
        else -> ""
    }

    return "commit$kind: ${message.trim().substringBefore('\n').trim()}"
}

/** One reply of an OpenPGP provider */
sealed class OpenPgpReply<out R, out P> {
    data class Success<R>(val value: R) : OpenPgpReply<R, Nothing>()
    data class UserInteractionRequired<P>(val pendingIntent: P) : OpenPgpReply<Nothing, P>()
    data class Failure(val message: String) : OpenPgpReply<Nothing, Nothing>()
}

/**
 * The request loop of the OpenPGP API: execute, and while the provider asks for user interaction,
 * run it and execute again with the request which the interaction returned.
 *
 * @param interact returns the request to retry with, or null if the user cancelled
 */
fun <Q, R, P> runOpenPgpRequest(
    initialRequest: Q,
    execute: (Q) -> OpenPgpReply<R, P>,
    interact: (pendingIntent: P, lastRequest: Q) -> Q?,
    cancelledMessage: String,
    maxInteractions: Int = 5,
): R {
    var request = initialRequest
    var interactions = 0
    while (true) {
        when (val reply = execute(request)) {
            is OpenPgpReply.Success -> return reply.value
            is OpenPgpReply.Failure -> throw OpenPgpSigningException(reply.message)
            is OpenPgpReply.UserInteractionRequired -> {
                if (++interactions > maxInteractions) {
                    throw OpenPgpSigningException("OpenPGP provider asked for user interaction too many times")
                }
                request = interact(reply.pendingIntent, request) ?: throw OpenPgpSigningException(cancelledMessage)
            }
        }
    }
}
