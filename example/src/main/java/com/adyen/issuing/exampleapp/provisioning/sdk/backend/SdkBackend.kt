/*
 * Copyright (c) 2025 Adyen N.V.
 *
 * This file is open source and available under the MIT license. See the LICENSE file for more info.
 *
 * Created by davidw on 8/5/2024.
 */

package com.adyen.issuing.exampleapp.provisioning.sdk.backend

import com.adyen.issuing.exampleapp.provisioning.sdk.backend.model.CardActivationResult
import com.adyen.issuing.exampleapp.provisioning.sdk.backend.model.OpaqueCardDataResponse

/**
 * Application backend contract for the direct provisioning exchange.
 *
 * Implement authenticated calls to your banking backend. The endpoint descriptions below refer
 * to calls your backend makes to Adyen, not calls the Android app should make itself.
 * Keep Adyen API keys server-side and authorize the user's access to each payment instrument.
 * Pass activation and OPC payloads unchanged; do not decode, persist or log them.
 */
interface SdkBackend {

    /**
     * Asks your backend for activation data. The backend makes a **GET** request to Adyen's
     * `paymentInstruments/{paymentInstrumentId}/networkTokenActivationData` endpoint.
     *
     * Return the base64-encoded `sdkInput` unchanged to initialize the SDK, or
     * [CardActivationResult.Disabled] when your backend determines the card is unavailable.
     */
    suspend fun requestCardActivation(paymentInstrumentId: String): CardActivationResult

    /**
     * Asks your backend to exchange [sdkOutput] for opaque payment card data. The backend makes
     * a **POST** request to Adyen's
     * `paymentInstruments/{paymentInstrumentId}/networkTokenActivationData` endpoint with that value
     * in the body.
     *
     * Return the matching response's `sdkInput` unchanged. Complete the SDK callback within
     * 20 seconds, do not retry a single-use [sdkOutput], and throw if the exchange fails.
     */
    suspend fun requestOpaquePaymentCardData(paymentInstrumentId: String, sdkOutput: String): OpaqueCardDataResponse
}
