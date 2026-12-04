/*
 * Copyright (c) 2025 Adyen N.V.
 *
 * This file is open source and available under the MIT license. See the LICENSE file for more info.
 *
 * Created by davidw on 8/5/2024.
 */

package com.adyen.issuing.exampleapp.provisioning.sdk.backend.model

/**
 * Application mapping of the backend activation-data response, not a Wallet eligibility result.
 * Do not log or persist opaque activation data.
 */
sealed interface CardActivationResult {
    /**
     * The backend supplied activation data; the SDK must still check Wallet eligibility.
     * @param sdkInput Base64-encoded activation data passed unchanged to `CardProvisioning.create`.
     */
    data class Active(val sdkInput: String) : CardActivationResult

    /**
     * The card is disabled or cannot be provisioned.
     */
    data object Disabled : CardActivationResult
}
