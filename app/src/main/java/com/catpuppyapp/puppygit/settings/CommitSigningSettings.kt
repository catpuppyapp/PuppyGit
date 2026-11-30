package com.catpuppyapp.puppygit.settings

import kotlinx.serialization.Serializable

@Serializable
data class CommitSigningSettings(
    val enabled: Boolean = false,
    /** package name of the OpenPGP provider app */
    val providerPackage: String = "",
    /** master key id of the signing key, 0 means not selected */
    val keyId: Long = 0L,
)
