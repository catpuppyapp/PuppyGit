package com.catpuppyapp.puppygit.compose

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.catpuppyapp.puppygit.play.pro.R
import com.catpuppyapp.puppygit.settings.CommitSigningSettings
import com.catpuppyapp.puppygit.settings.SettingsUtil
import com.catpuppyapp.puppygit.signing.OpenPgpClient
import com.catpuppyapp.puppygit.utils.doJobThenOffLoading
import com.catpuppyapp.puppygit.utils.replaceStringResList

/**
 * The global commit signing key. Selecting a key turns signing on, "None" turns it off.
 * A repository can have its own key, see [RepoSigningDialog].
 */
@Composable
fun CommitSigningDialog(
    closeDialog: ()->Unit,
) {
    val context = LocalContext.current
    val saved = remember { SettingsUtil.getSettingsSnapshot().commitSigning }
    val providers = remember { OpenPgpClient.listProviders(context) }

    val providerPackage = rememberSaveable {
        // preselect the only provider
        mutableStateOf(saved.providerPackage.ifBlank { providers.singleOrNull()?.packageName ?: "" })
    }
    // a key which was selected but switched off, as older versions could do, counts as none
    val keyId = rememberSaveable { mutableLongStateOf(if (saved.enabled) saved.keyId else 0L) }

    ConfirmDialog3(
        title = stringResource(R.string.openpgp_signing_key_title),
        requireShowTextCompose = true,
        textCompose = {
            ScrollableColumn {
                // selectable, to copy it when the app isn't translated to the language of the user
                MySelectionContainer {
                    Column {
                        OpenPgpKeyChooser(providers, providerPackage, keyId)

                        if(keyId.longValue != 0L) {
                            Spacer(Modifier.height(10.dp))

                            Text(stringResource(R.string.commit_signing_note), fontWeight = FontWeight.Light)

                            Spacer(Modifier.height(20.dp))

                            SigningStatusText(keyId.longValue, providerPackage.value)
                        }
                    }
                }
            }
        },
        onCancel = closeDialog,
    ) {
        closeDialog()

        val newSettings = CommitSigningSettings(keyId.longValue != 0L, providerPackage.value, keyId.longValue)
        doJobThenOffLoading {
            SettingsUtil.update {
                it.commitSigning = newSettings
            }
        }
    }
}

/** whether commits are signed with the key, one line */
@Composable
private fun SigningStatusText(keyId: Long, providerPackage: String) {
    val signs = keyId != 0L && providerPackage.isNotBlank()
    Text(
        text = if (signs) replaceStringResList(stringResource(R.string.signing_status_on), listOf(signingKeyText(keyId))) else stringResource(R.string.signing_status_off),
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
    )
}
