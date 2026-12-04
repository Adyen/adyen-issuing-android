package com.adyen.issuing.exampleapp.common

import com.adyen.issuing.exampleapp.R

/** Which SDK the example uses: the direct SDK, where your backend calls Adyen, or Sessions. */
enum class IntegrationVariant(val labelResource: Int) {
    SDK(R.string.sdk),
    SESSIONS(R.string.sessions)
}
