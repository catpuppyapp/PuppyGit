package com.catpuppyapp.puppygit.compose

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.catpuppyapp.puppygit.data.entity.RepoEntity
import com.catpuppyapp.puppygit.play.pro.R
import com.catpuppyapp.puppygit.signing.CommitSigner
import com.catpuppyapp.puppygit.signing.OpenPgpClient
import com.catpuppyapp.puppygit.signing.RepoSigningChoice
import com.catpuppyapp.puppygit.signing.RepoSigningConfig
import com.catpuppyapp.puppygit.signing.effectiveSigning
import com.catpuppyapp.puppygit.utils.Msg
import com.catpuppyapp.puppygit.utils.MyLog
import com.catpuppyapp.puppygit.utils.doJobThenOffLoading
import com.catpuppyapp.puppygit.utils.replaceStringResList
import com.github.git24j.core.Repository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TAG = "RepoSigningDialog"

/**
 * The signing key of one repository: follow the global setting (the default), or a key of its own.
 * Shows which key is effective and whether signing is on.
 */
@Composable
fun RepoSigningDialog(
    repo: RepoEntity,
    closeDialog: ()->Unit,
) {
    val context = LocalContext.current
    val providers = remember { OpenPgpClient.listProviders(context) }
    val global = remember { CommitSigner.globalSettings() }

    val loaded = rememberSaveable { mutableStateOf(false) }
    val loadFailed = rememberSaveable { mutableStateOf(false) }
    val custom = rememberSaveable { mutableStateOf(false) }
    val providerPackage = rememberSaveable { mutableStateOf("") }
    val keyId = rememberSaveable { mutableLongStateOf(0L) }

    LaunchedEffect(repo.id) {
        if (loaded.value) return@LaunchedEffect

        try {
            val choice = withContext(Dispatchers.IO) { Repository.open(repo.fullSavePath).use { RepoSigningConfig.read(it) } }
            when (choice) {
                RepoSigningChoice.FollowGlobal -> {
                    // for when the user switches to custom
                    providerPackage.value = global.providerPackage.ifBlank { providers.singleOrNull()?.packageName ?: "" }
                }

                is RepoSigningChoice.Custom -> {
                    custom.value = true
                    providerPackage.value = choice.providerPackage.ifBlank { global.providerPackage }
                    keyId.longValue = choice.keyId
                }
            }
            loaded.value = true
        } catch (e: Exception) {
            MyLog.e(TAG, "load err: ${e.stackTraceToString()}")
            Msg.requireShowLongDuration(e.localizedMessage ?: "load signing key failed")
            loadFailed.value = true
        }
    }

    val choice = if (custom.value) RepoSigningChoice.Custom(keyId.longValue, providerPackage.value) else RepoSigningChoice.FollowGlobal
    val effective = effectiveSigning(global, choice)

    ConfirmDialog3(
        title = stringResource(R.string.repo_signing_key),
        requireShowTextCompose = true,
        textCompose = {
            ScrollableColumn {
                MySelectionContainer {
                    Column {
                        Text(stringResource(R.string.repo)+": "+repo.repoName)

                        Spacer(Modifier.height(10.dp))

                        if (loadFailed.value) {
                            Text(stringResource(R.string.repo_signing_load_failed))
                        } else if (!loaded.value) {
                            Text(stringResource(R.string.loading))
                        } else {
                            ModeRow(stringResource(R.string.follow_global_settings), selected = !custom.value) { custom.value = false }

                            if (!custom.value) {
                                Text(
                                    text = replaceStringResList(stringResource(R.string.repo_signing_global_key), listOf(signingKeyText(if (global.enabled) global.keyId else 0L))),
                                    fontWeight = FontWeight.Light,
                                )
                            }

                            ModeRow(stringResource(R.string.custom), selected = custom.value) { custom.value = true }

                            if (custom.value) {
                                Spacer(Modifier.height(10.dp))

                                OpenPgpKeyChooser(providers, providerPackage, keyId)
                            }

                            if(keyId.longValue != 0L) {
                                Spacer(Modifier.height(20.dp))

                                val signSource = stringResource(if (custom.value) R.string.repo_signing_source_repo else R.string.repo_signing_source_global)
                                // the answer to "will my commits be signed, and with what?"
                                Text(
                                    text = if (effective.enabled) replaceStringResList(stringResource(R.string.repo_signing_effective_on), listOf(signingKeyText(effective.keyId), signSource))
                                    else replaceStringResList(stringResource(R.string.repo_signing_effective_off), listOf(signSource)),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 18.sp,
                                )
                            }
                        }
                    }
                }
            }
        },
        okBtnEnabled = loaded.value,
        onCancel = closeDialog,
    ) {
        closeDialog()

        doJobThenOffLoading {
            try {
                Repository.open(repo.fullSavePath).use { RepoSigningConfig.write(it, choice) }
                Msg.requireShow(context.getString(R.string.saved))
            } catch (e: Exception) {
                MyLog.e(TAG, "save err: ${e.stackTraceToString()}")
                Msg.requireShowLongDuration(e.localizedMessage ?: "save signing key failed")
            }
        }
    }
}

@Composable
private fun ModeRow(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text = (if (selected) "● " else "○ ") + text,
        fontWeight = if (selected) FontWeight.Bold else null,
        modifier = Modifier.clickable { onClick() }.padding(vertical = 8.dp),
    )
}
