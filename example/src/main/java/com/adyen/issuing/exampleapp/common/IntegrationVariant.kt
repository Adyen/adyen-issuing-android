package com.adyen.issuing.exampleapp.common

import com.adyen.issuing.exampleapp.R

/**
 * Example-only comparison switch. Sessions is the default and recommended for new integrations;
 * a production app normally wires one integration without this selector.
 */
enum class IntegrationVariant(val labelResource: Int) {
    SDK(R.string.sdk),
    SESSIONS(R.string.sessions)
}
