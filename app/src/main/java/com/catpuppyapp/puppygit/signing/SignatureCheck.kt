package com.catpuppyapp.puppygit.signing

import android.content.Context
import com.catpuppyapp.puppygit.play.pro.R
import com.github.git24j.core.Repository
import org.openintents.openpgp.OpenPgpSignatureResult

/** Shared by checking commit and tag signatures */
object SignatureCheck {
    /**
     * Ask the OpenPGP provider to check a detached signature.
     * Blocks, never call it on the main thread.
     *
     * @return a text for the user: status, key id and user id of the signing key
     */
    fun report(context: Context, repo: Repository, content: ByteArray, armoredSignature: ByteArray): String {
        val providerPackage = CommitSigner.settingsFor(repo).providerPackage.ifBlank {
            OpenPgpClient.listProviders(context).singleOrNull()?.packageName ?: ""
        }

        val result = OpenPgpClient(context, providerPackage).verifyDetached(content, armoredSignature)

        val status = context.getString(
            when (result.result) {
                OpenPgpSignatureResult.RESULT_VALID_CONFIRMED -> R.string.signature_valid_confirmed
                OpenPgpSignatureResult.RESULT_VALID_UNCONFIRMED -> R.string.signature_valid_unconfirmed
                OpenPgpSignatureResult.RESULT_KEY_MISSING -> R.string.signature_key_missing
                OpenPgpSignatureResult.RESULT_INVALID_KEY_REVOKED -> R.string.signature_key_revoked
                OpenPgpSignatureResult.RESULT_INVALID_KEY_EXPIRED -> R.string.signature_key_expired
                OpenPgpSignatureResult.RESULT_INVALID_INSECURE -> R.string.signature_insecure
                // unknown results must never look valid
                else -> R.string.signature_invalid
            }
        )

        return buildString {
            append(status)
            if (result.keyId != 0L) {
                append("\n\n").append(context.getString(R.string.key_id)).append(": ").append(formatKeyId(result.keyId))
            }
            result.primaryUserId?.let {
                append("\n\n").append(context.getString(R.string.key_user_id)).append(": ").append(it)
            }
        }
    }
}
