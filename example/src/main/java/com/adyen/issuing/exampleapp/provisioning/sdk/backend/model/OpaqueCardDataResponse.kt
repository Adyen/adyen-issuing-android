/*
 * Copyright (c) 2025 Adyen N.V.
 *
 * This file is open source and available under the MIT license. See the LICENSE file for more info.
 *
 * Created by davidw on 8/5/2024.
 */

package com.adyen.issuing.exampleapp.provisioning.sdk.backend.model

/**
 * Response from the backend containing the Opaque Payment Card (OPC) data.
 * Pass this payload unchanged to the OPC callback for the matching SDK request.
 * Do not decode, persist or log it.
 *
 * @param sdkInput The base64-encoded OPC string returned by the backend exchange.
 */
data class OpaqueCardDataResponse(val sdkInput: String)
