package com.catpuppyapp.puppygit.settings

import kotlinx.serialization.Serializable

@Serializable
data class CommitSigningSettings(
    /** package name of the OpenPGP provider app */
    val providerPackage: String = "",
    /** master key id of the signing key, 0 means not selected */
    val keyId: Long = 0L,
) {
    fun isEnabled() : Boolean {
        return keyId != 0L && providerPackage.isNotBlank()
    }
}
