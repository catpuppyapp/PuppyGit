package com.catpuppyapp.puppygit.compose

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import com.catpuppyapp.puppygit.play.pro.R
import com.catpuppyapp.puppygit.settings.CommitSigningSettings
import com.catpuppyapp.puppygit.settings.SettingsUtil
import com.catpuppyapp.puppygit.signing.OpenPgpClient
import com.catpuppyapp.puppygit.signing.formatKeyId
import com.catpuppyapp.puppygit.style.MyStyleKt
import com.catpuppyapp.puppygit.utils.Msg
import com.catpuppyapp.puppygit.utils.MyLog
import com.catpuppyapp.puppygit.utils.doJobThenOffLoading

private const val TAG = "CommitSigningDialog"

@Composable
fun CommitSigningDialog(
    closeDialog: ()->Unit,
) {
    val context = LocalContext.current
    val saved = remember { SettingsUtil.getSettingsSnapshot().commitSigning }
    val providers = remember { OpenPgpClient.listProviders(context) }

    val enabled = rememberSaveable { mutableStateOf(saved.enabled) }
    val providerPackage = rememberSaveable {
        // preselect the only provider
        mutableStateOf(saved.providerPackage.ifBlank { providers.singleOrNull()?.packageName ?: "" })
    }
    val keyId = rememberSaveable { mutableLongStateOf(saved.keyId) }
    val selectingKey = remember { mutableStateOf(false) }

    val providerInstalled = providers.any { it.packageName == providerPackage.value }

    ConfirmDialog3(
        title = stringResource(R.string.commit_signing),
        requireShowTextCompose = true,
        textCompose = {
            ScrollableColumn {
                MyCheckBox(text = stringResource(R.string.sign_commits), value = enabled)

                Spacer(Modifier.height(10.dp))

                if(providers.isEmpty()) {
                    Text(stringResource(R.string.openpgp_no_provider))
                }else {
                    Text(stringResource(R.string.openpgp_provider), fontWeight = FontWeight.Bold)

                    providers.forEach { provider ->
                        val selected = provider.packageName == providerPackage.value
                        Text(
                            text = (if(selected) "● " else "○ ") + "${provider.label} (${provider.packageName})",
                            modifier = Modifier.clickable {
                                if(!selected) {
                                    providerPackage.value = provider.packageName
                                    // key ids belong to the provider
                                    keyId.longValue = 0L
                                }
                            }.padding(vertical = 8.dp),
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    val keyText = if(keyId.longValue == 0L) stringResource(R.string.openpgp_no_key_selected) else formatKeyId(keyId.longValue)
                    Text(stringResource(R.string.signing_key) + ": " + keyText)

                    Text(
                        text = stringResource(R.string.select_key),
                        fontWeight = FontWeight.Bold,
                        color = MyStyleKt.ClickableText.getColor(),
                        modifier = Modifier.clickable {
                            if(providerInstalled && !selectingKey.value) {
                                selectingKey.value = true
                                val targetProvider = providerPackage.value

                                doJobThenOffLoading {
                                    try {
                                        val newKeyId = OpenPgpClient(context, targetProvider).selectSignKeyId()
                                        if(targetProvider == providerPackage.value) {
                                            keyId.longValue = newKeyId
                                        }
                                    }catch (e: Exception) {
                                        MyLog.e(TAG, "#selectSignKeyId err: ${e.stackTraceToString()}")
                                        Msg.requireShowLongDuration(e.message ?: "select key failed")
                                    }finally {
                                        selectingKey.value = false
                                    }
                                }
                            }
                        }.padding(vertical = 8.dp),
                    )
                }

                Spacer(Modifier.height(10.dp))

                Text(stringResource(R.string.commit_signing_note), fontWeight = FontWeight.Light)
            }
        },
        // disabling is always allowed, enabling requires a usable provider and a key
        okBtnEnabled = !selectingKey.value && (!enabled.value || (providerInstalled && keyId.longValue != 0L)),
        onCancel = closeDialog,
    ) {
        closeDialog()

        val newSettings = CommitSigningSettings(enabled.value, providerPackage.value, keyId.longValue)
        doJobThenOffLoading {
            SettingsUtil.update {
                it.commitSigning = newSettings
            }
        }
    }
}
