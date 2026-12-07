package com.catpuppyapp.puppygit.signing

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.core.content.IntentCompat
import com.catpuppyapp.puppygit.play.pro.R
import com.catpuppyapp.puppygit.utils.MyLog
import org.openintents.openpgp.IOpenPgpService2
import org.openintents.openpgp.OpenPgpError
import org.openintents.openpgp.OpenPgpSignatureResult
import org.openintents.openpgp.util.OpenPgpApi
import org.openintents.openpgp.util.OpenPgpServiceConnection
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val TAG = "OpenPgpClient"

data class OpenPgpProvider(val packageName: String, val label: String)

/**
 * Client of an app which implements the OpenPGP API, e.g. OpenKeychain.
 * All methods except [listProviders] block, never call them on the main thread.
 */
class OpenPgpClient(context: Context, private val providerPackage: String) {
    private val appContext = context.applicationContext

    companion object {
        private const val BIND_TIMEOUT_SECONDS = 10L

        fun listProviders(context: Context): List<OpenPgpProvider> {
            val pm = context.packageManager
            return pm.queryIntentServices(Intent(OpenPgpApi.SERVICE_INTENT_2), 0).mapNotNull {
                val info = it.serviceInfo ?: return@mapNotNull null
                OpenPgpProvider(info.packageName, info.applicationInfo.loadLabel(pm).toString())
            }.distinctBy { it.packageName }
        }
    }

    /** let the user pick a signing key in the provider, returns the key id */
    fun selectSignKeyId(): Long {
        val keyId = execute(
            Intent(OpenPgpApi.ACTION_GET_SIGN_KEY_ID),
            input = null,
            cancelledMessage = appContext.getString(R.string.canceled),
        ) {
            it.getLongExtra(OpenPgpApi.EXTRA_SIGN_KEY_ID, 0L)
        }

        if (keyId == 0L) {
            throw OpenPgpSigningException(appContext.getString(R.string.openpgp_no_key_selected))
        }

        return keyId
    }

    /** let the provider check a detached signature of [content] */
    fun verifyDetached(content: ByteArray, signature: ByteArray): OpenPgpSignatureResult {
        val request = Intent(OpenPgpApi.ACTION_DECRYPT_VERIFY).apply {
            putExtra(OpenPgpApi.EXTRA_DETACHED_SIGNATURE, signature)
        }

        val result = execute(
            request,
            input = { ByteArrayInputStream(content) },
            cancelledMessage = appContext.getString(R.string.canceled),
        ) {
            IntentCompat.getParcelableExtra(it, OpenPgpApi.RESULT_SIGNATURE, OpenPgpSignatureResult::class.java)
        }

        return result ?: throw OpenPgpSigningException("OpenPGP provider returned no verification result")
    }

    /** returns an ascii armored detached signature of [content] */
    fun detachedSign(
        content: ByteArray,
        keyId: Long,
        cancelledMessage: String = appContext.getString(R.string.openpgp_cancelled),
    ): String {
        val request = Intent(OpenPgpApi.ACTION_DETACHED_SIGN).apply {
            putExtra(OpenPgpApi.EXTRA_SIGN_KEY_ID, keyId)
            putExtra(OpenPgpApi.EXTRA_REQUEST_ASCII_ARMOR, true)
        }

        val signature = execute(
            request,
            input = { ByteArrayInputStream(content) },
            cancelledMessage = cancelledMessage,
            // e.g. OpenKeychain no longer allows this app to use the key, which selecting the key again fixes
            errorHint = appContext.getString(R.string.openpgp_sign_error_hint),
        ) {
            it.getByteArrayExtra(OpenPgpApi.RESULT_DETACHED_SIGNATURE)?.let(::normalizeArmoredSignature)
        }

        return signature ?: throw OpenPgpSigningException(appContext.getString(R.string.openpgp_invalid_signature))
    }

    private fun <R> execute(
        request: Intent,
        input: (() -> InputStream)?,
        cancelledMessage: String = appContext.getString(R.string.openpgp_cancelled),
        errorHint: String? = null,
        parse: (Intent) -> R,
    ): R {
        check(Looper.myLooper() != Looper.getMainLooper()) { "OpenPGP operations must not run on main thread" }

        return withService { api ->
            runOpenPgpRequest<Intent, R, PendingIntent>(
                initialRequest = request,
                execute = { data ->
                    // a new stream for every try, because the api closes it
                    val result = api.executeApi(data, input?.invoke(), null)
                    when (result.getIntExtra(OpenPgpApi.RESULT_CODE, OpenPgpApi.RESULT_CODE_ERROR)) {
                        OpenPgpApi.RESULT_CODE_SUCCESS -> OpenPgpReply.Success(parse(result))
                        OpenPgpApi.RESULT_CODE_USER_INTERACTION_REQUIRED -> {
                            val pi = IntentCompat.getParcelableExtra(result, OpenPgpApi.RESULT_INTENT, PendingIntent::class.java)
                            if (pi == null) OpenPgpReply.Failure("OpenPGP provider returned no PendingIntent") else OpenPgpReply.UserInteractionRequired(pi)
                        }
                        else -> {
                            val error = IntentCompat.getParcelableExtra(result, OpenPgpApi.RESULT_ERROR, OpenPgpError::class.java)
                            MyLog.e(TAG, "#execute: provider error: id=${error?.errorId}, msg=${error?.message}")
                            OpenPgpReply.Failure("OpenPGP: ${error?.message ?: "unknown error"}" + (errorHint?.let { "\n\n$it" } ?: ""))
                        }
                    }
                },
                interact = OpenPgpInteraction::await,
                cancelledMessage = cancelledMessage,
            )
        }
    }

    private fun <R> withService(block: (OpenPgpApi) -> R): R {
        val unavailableMessage = appContext.getString(R.string.openpgp_provider_unavailable)
        if (providerPackage.isBlank()) {
            throw OpenPgpSigningException(unavailableMessage)
        }

        val latch = CountDownLatch(1)
        var service: IOpenPgpService2? = null
        val connection = OpenPgpServiceConnection(appContext, providerPackage, object : OpenPgpServiceConnection.OnBound {
            override fun onBound(boundService: IOpenPgpService2) {
                service = boundService
                latch.countDown()
            }

            override fun onError(e: Exception) {
                MyLog.e(TAG, "#withService: bind to '$providerPackage' failed: ${e.stackTraceToString()}")
                latch.countDown()
            }
        })

        try {
            connection.bindToService()
            latch.await(BIND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            val bound = service ?: throw OpenPgpSigningException(unavailableMessage)
            return block(OpenPgpApi(appContext, bound))
        } finally {
            // throws if bind failed
            runCatching { connection.unbindFromService() }
        }
    }
}
