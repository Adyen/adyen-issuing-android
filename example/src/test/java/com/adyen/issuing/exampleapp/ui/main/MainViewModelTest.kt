package com.adyen.issuing.exampleapp.ui.main

import android.app.Activity
import androidx.lifecycle.SavedStateHandle
import com.adyen.issuing.exampleapp.cardreveal.CardRevealRepository
import com.adyen.issuing.exampleapp.cardreveal.model.RevealResult
import com.adyen.issuing.exampleapp.common.IntegrationVariant
import com.adyen.issuing.exampleapp.common.ResumedActivityProvider
import com.adyen.issuing.exampleapp.provisioning.ProvisioningRepository
import com.adyen.issuing.exampleapp.provisioning.model.CardState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Demonstrates host coordination for Wallet and Card Reveal. When adapting the example, preserve
 * launch ordering, resumed-Activity ownership and immediate cross-feature session invalidation.
 * These unit tests cover state transitions; Activity navigation still needs device-level checks.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val sdkRepository = mockk<ProvisioningRepository>()
    private val sessionsRepository = mockk<ProvisioningRepository>()
    private val revealRepository = mockk<CardRevealRepository>()
    private val activity = mockk<Activity>()
    private val activityProvider = ResumedActivityProvider()
    private val invalidation = MutableStateFlow(false)
    private lateinit var viewModel: MainViewModel
    private lateinit var savedState: SavedStateHandle

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        coEvery { sessionsRepository.getCardState("PI-example") } returns CardState.NotAddedToWallet
        coEvery { sdkRepository.getCardState("PI-example") } returns CardState.AddedToWallet
        every { sessionsRepository.isSessionInvalidated } returns false
        every { sessionsRepository.sessionInvalidation } returns invalidation
        every { sdkRepository.isSessionInvalidated } returns false
        every { revealRepository.isSessionInvalidated } returns false
        savedState = SavedStateHandle()
        viewModel = createViewModel(savedState)
    }

    private fun createViewModel(savedState: SavedStateHandle) = MainViewModel(
        "PI-example",
        sdkRepository,
        sessionsRepository,
        activityProvider,
        revealRepository,
        revealRepository,
        savedState
    )

    private fun restoreViewModel() {
        savedState = SavedStateHandle(savedState.keys().associateWith { savedState.get<Any?>(it) })
        viewModel = createViewModel(savedState)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /**
     * Checks that each Wallet launch clears PIN entry and asks the host once to show the card screen. Google
     * requires a Wallet launch to land on the card that can be added, with nothing covering it.
     */
    @Test
    fun `Wallet launch clears sensitive state and requests the card screen once per launch`() = runTest {
        viewModel.cardReveal.enterDigit('1')
        viewModel.onLaunch(true)
        assertEquals(0, viewModel.cardReveal.state.value.pinLength)
        assertTrue(viewModel.showCardScreenRequested.value)
        viewModel.onCardScreenShown()
        assertTrue(!viewModel.showCardScreenRequested.value)
        viewModel.onLaunch(true)
        assertTrue(viewModel.showCardScreenRequested.value)
    }

    /**
     * Checks that recreating the Activity keeps the Wallet launch source without asking for the card screen
     * again. Rotation must not close a PIN screen the user opened, and success must still show the card as added.
     */
    @Test
    fun `recreation restores the Wallet source without requesting the card screen again`() = runTest {
        coEvery { sessionsRepository.provisionCard(any(), any(), any(), true) } returns CardState.AddedToWallet
        viewModel.onLaunch(true)
        viewModel.onCardScreenShown()
        viewModel.onRecreated(true)
        assertTrue(!viewModel.showCardScreenRequested.value)
        viewModel.onHostResumed(activity)
        runCurrent()
        viewModel.provisionCard()
        runCurrent()
        coVerify { sessionsRepository.provisionCard("PI-example", "Adyen Business Card", null, true) }
        assertEquals(CardState.AddedToWallet, viewModel.provisioning.state.value)
    }

    @Test
    fun `process restoration preserves a pending Wallet card-screen request`() = runTest {
        viewModel.onLaunch(true)
        restoreViewModel()
        viewModel.onRecreated(true)
        assertTrue(viewModel.showCardScreenRequested.value)
        viewModel.onCardScreenShown()
        assertTrue(!viewModel.showCardScreenRequested.value)
        coVerify(exactly = 0) { sessionsRepository.provisionCard(any(), any(), any(), any()) }
    }

    @Test
    fun `process restoration does not replay a consumed Wallet request`() = runTest {
        coEvery { sessionsRepository.provisionCard(any(), any(), any(), true) } returns CardState.AddedToWallet
        viewModel.onLaunch(true)
        viewModel.onCardScreenShown()
        restoreViewModel()
        viewModel.onRecreated(true)
        assertTrue(!viewModel.showCardScreenRequested.value)
        viewModel.onHostResumed(activity)
        runCurrent()
        viewModel.provisionCard()
        runCurrent()
        coVerify { sessionsRepository.provisionCard("PI-example", "Adyen Business Card", null, true) }
        viewModel.onLaunch(true)
        assertTrue(viewModel.showCardScreenRequested.value)
    }

    @Test
    fun `redelivered Wallet intent does not override saved normal launch state`() = runTest {
        coEvery { sessionsRepository.provisionCard(any(), any(), any(), false) } returns CardState.AddedToWallet
        viewModel.onLaunch(true)
        viewModel.onLaunch(false)
        restoreViewModel()
        viewModel.onRecreated(true)
        assertTrue(!viewModel.showCardScreenRequested.value)
        viewModel.onHostResumed(activity)
        runCurrent()
        viewModel.provisionCard()
        runCurrent()
        coVerify { sessionsRepository.provisionCard("PI-example", "Adyen Business Card", null, false) }
    }

    @Test
    fun `recreation without saved launch metadata treats Wallet intent as unhandled`() = runTest {
        viewModel.onRecreated(true)
        assertTrue(viewModel.showCardScreenRequested.value)
    }

    /**
     * Checks that launches during provisioning preserve the current attempt's outcome. A later Wallet launch
     * must not discard the confirmation that the card was added.
     */
    @Test
    fun `normal launch between Wallet launches preserves the in-flight confirmation`() = runTest {
        val result = CompletableDeferred<CardState>()
        coEvery { sessionsRepository.provisionCard(any(), any(), any(), true) } coAnswers { result.await() }
        viewModel.onLaunch(true)
        viewModel.onHostResumed(activity)
        runCurrent()
        viewModel.provisionCard()
        runCurrent()
        viewModel.onLaunch(false)
        viewModel.onLaunch(true)
        result.complete(CardState.AddedToWallet)
        runCurrent()
        assertEquals(CardState.AddedToWallet, viewModel.provisioning.state.value)
        coVerify { sessionsRepository.provisionCard("PI-example", "Adyen Business Card", null, true) }
    }

    /**
     * Checks that after a Wallet launch both integrations receive the bounce flag and show the card as added.
     * Google's bounce flow ends with confirmation in the issuer app.
     */
    @Test
    fun `bounce provisioning forwards true and shows confirmation for both integrations`() = runTest {
        for (variant in IntegrationVariant.entries) {
            coEvery { sdkRepository.getCardState(any()) } returns CardState.NotAddedToWallet
            coEvery { sdkRepository.provisionCard(any(), any(), any(), true) } returns CardState.AddedToWallet
            coEvery { sessionsRepository.provisionCard(any(), any(), any(), true) } returns CardState.AddedToWallet
            viewModel.onLaunch(false)
            viewModel.onHostResumed(activity)
            viewModel.onIntegrationVariantSelected(variant)
            viewModel.retry()
            runCurrent()
            viewModel.onLaunch(true)
            viewModel.provisionCard()
            runCurrent()
            val repository = if (variant == IntegrationVariant.SDK) sdkRepository else sessionsRepository
            coVerify { repository.provisionCard("PI-example", "Adyen Business Card", null, true) }
            assertEquals(CardState.AddedToWallet, viewModel.provisioning.state.value)
        }
    }

    /**
     * Checks that a normal launch after a Wallet launch sends the normal flag and keeps the app open after
     * provisioning. The most recent launch decides the flow.
     */
    @Test
    fun `normal launch forwards false and stays in the app after provisioning`() = runTest {
        coEvery { sessionsRepository.provisionCard(any(), any(), any(), false) } returns CardState.AddedToWallet
        viewModel.onLaunch(true)
        viewModel.onLaunch(false)
        viewModel.onHostResumed(activity)
        runCurrent()
        viewModel.provisionCard()
        runCurrent()
        coVerify { sessionsRepository.provisionCard("PI-example", "Adyen Business Card", null, false) }
        assertEquals(CardState.AddedToWallet, viewModel.provisioning.state.value)
    }

    /**
     * Checks that a normal launch during a Wallet-started attempt keeps that attempt's bounce flag and
     * confirmation. The flag describes how the attempt started, not a later launch.
     */
    @Test
    fun `new normal launch does not change the flag of an in-flight bounce attempt`() = runTest {
        val result = CompletableDeferred<CardState>()
        coEvery { sessionsRepository.provisionCard(any(), any(), any(), true) } coAnswers { result.await() }
        viewModel.onLaunch(true)
        viewModel.onHostResumed(activity)
        runCurrent()
        viewModel.provisionCard()
        runCurrent()
        viewModel.onLaunch(false)
        result.complete(CardState.AddedToWallet)
        runCurrent()
        coVerify { sessionsRepository.provisionCard("PI-example", "Adyen Business Card", null, true) }
        assertEquals(CardState.AddedToWallet, viewModel.provisioning.state.value)
    }

    /**
     * Checks that Sessions is the default integration and that the eligibility check waits until an Activity
     * has resumed. Google Wallet calls need a visible Activity.
     */
    @Test
    fun `sessions is selected by default and checking waits for a resumed Activity`() = runTest {
        runCurrent()
        coVerify(exactly = 0) { sessionsRepository.getCardState(any()) }
        viewModel.onHostResumed(activity)
        runCurrent()
        assertEquals(IntegrationVariant.SESSIONS, viewModel.integrationVariant.value)
        assertEquals(CardState.NotAddedToWallet, viewModel.provisioning.state.value)
        coVerify(exactly = 0) { sdkRepository.getCardState(any()) }
    }

    /**
     * Checks that rotation hands provisioning the new Activity, ignores the old one's late pause and does not
     * repeat the eligibility check. Holding the old Activity would leak it, and refetching on every rotation
     * would repeat backend calls.
     */
    @Test
    fun `rotation replaces the host without retaining or refetching the old Activity`() = runTest {
        viewModel.onHostResumed(activity)
        runCurrent()
        viewModel.onHostPaused(activity)
        val replacement = mockk<Activity>()
        viewModel.onHostResumed(replacement)
        viewModel.onHostPaused(activity)
        assertSame(replacement, activityProvider.requireActivity())
        coVerify(exactly = 1) { sessionsRepository.getCardState(any()) }
    }

    /**
     * Checks that repeated taps, switching integration and retry are ignored while provisioning runs. Only one
     * provisioning attempt should be active at a time.
     */
    @Test
    fun `duplicate taps mode switching and retry cannot interrupt active provisioning`() = runTest {
        val result = CompletableDeferred<CardState>()
        coEvery { sessionsRepository.provisionCard(any(), any(), any(), any()) } coAnswers { result.await() }
        viewModel.onHostResumed(activity)
        runCurrent()
        viewModel.provisionCard()
        runCurrent()
        assertEquals(CardState.Provisioning, viewModel.provisioning.state.value)
        viewModel.provisionCard()
        viewModel.onIntegrationVariantSelected(IntegrationVariant.SDK)
        viewModel.retry()
        runCurrent()
        assertEquals(IntegrationVariant.SESSIONS, viewModel.integrationVariant.value)
        coVerify(exactly = 1) { sessionsRepository.provisionCard("PI-example", "Adyen Business Card", any(), false) }
        result.complete(CardState.AddedToWallet)
        runCurrent()
        assertEquals(CardState.AddedToWallet, viewModel.provisioning.state.value)
    }

    /**
     * Checks that selecting the direct SDK integration reloads eligibility through the direct SDK repository.
     * Each integration must report its own view of the card.
     */
    @Test
    fun `switching to direct SDK checks state through its repository`() = runTest {
        viewModel.onHostResumed(activity)
        runCurrent()
        viewModel.onIntegrationVariantSelected(IntegrationVariant.SDK)
        runCurrent()
        assertEquals(CardState.AddedToWallet, viewModel.provisioning.state.value)
        coVerify(exactly = 1) { sdkRepository.getCardState("PI-example") }
    }

    /**
     * Checks that switching integration clears PIN entry. Digits entered for one integration must not be
     * submitted through another.
     */
    @Test
    fun `variant switch clears new PIN entry`() = runTest {
        viewModel.onHostResumed(activity)
        runCurrent()
        viewModel.cardReveal.enterDigit('1')
        assertEquals(1, viewModel.cardReveal.state.value.pinLength)
        viewModel.onIntegrationVariantSelected(IntegrationVariant.SDK)
        assertEquals(0, viewModel.cardReveal.state.value.pinLength)
        runCurrent()
    }

    /**
     * Checks that a tamper result from Card Reveal also blocks provisioning, retry, reveal and switching
     * integration. A compromised session must not stay usable through another feature.
     */
    @Test
    fun `Card Reveal tamper also blocks provisioning retry and variant switch`() = runTest {
        viewModel.onHostResumed(activity)
        runCurrent()
        every { revealRepository.isSessionInvalidated } returns true
        viewModel.onIntegrationVariantSelected(IntegrationVariant.SDK)
        viewModel.retry()
        viewModel.provisionCard()
        viewModel.revealCardDetails()
        runCurrent()
        assertEquals(IntegrationVariant.SESSIONS, viewModel.integrationVariant.value)
        coVerify(exactly = 0) { sessionsRepository.provisionCard(any(), any(), any(), any()) }
        coVerify(exactly = 0) { revealRepository.revealCardDetails(any()) }
        coVerify(exactly = 1) { sessionsRepository.getCardState(any()) }
    }

    /**
     * Checks that Card Reveal actions are ignored and PIN entry is cleared while provisioning runs. Running one
     * sensitive operation at a time avoids leaving revealed data behind the Google Wallet screens.
     */
    @Test
    fun `provisioning prevents Card Reveal operations and clears PIN entry`() = runTest {
        val result = CompletableDeferred<CardState>()
        coEvery { sessionsRepository.provisionCard(any(), any(), any(), any()) } coAnswers { result.await() }
        viewModel.onHostResumed(activity)
        runCurrent()
        "1234".forEach(viewModel.cardReveal::enterDigit)
        viewModel.provisionCard()
        viewModel.revealCardDetails()
        viewModel.revealPin()
        viewModel.changePin()
        runCurrent()
        assertEquals(0, viewModel.cardReveal.state.value.pinLength)
        coVerify(exactly = 0) { revealRepository.revealCardDetails(any()) }
        coVerify(exactly = 0) { revealRepository.revealPin(any()) }
        coVerify(exactly = 0) { revealRepository.changePin(any(), any()) }
        result.complete(CardState.AddedToWallet)
        runCurrent()
    }

    /**
     * Checks that after the eligibility check reports an invalidated session, retry, switching integration and
     * provisioning are all ignored. Only reauthentication should create a new usable session.
     */
    @Test
    fun `invalidated session cannot be retried or bypassed by switching SDKs`() = runTest {
        coEvery { sessionsRepository.getCardState("PI-example") } returns CardState.SessionInvalidated
        viewModel.onHostResumed(activity)
        runCurrent()
        viewModel.retry()
        viewModel.onIntegrationVariantSelected(IntegrationVariant.SDK)
        viewModel.provisionCard()
        runCurrent()
        assertEquals(CardState.SessionInvalidated, viewModel.provisioning.state.value)
        assertEquals(IntegrationVariant.SESSIONS, viewModel.integrationVariant.value)
        coVerify(exactly = 1) { sessionsRepository.getCardState(any()) }
        coVerify(exactly = 0) { sdkRepository.getCardState(any()) }
        coVerify(exactly = 0) { sessionsRepository.provisionCard(any(), any(), any(), any()) }
    }

    /**
     * Checks that switching integration and retry are blocked while backend revocation runs and the card state
     * is still loading. Otherwise, switching could cancel the check before the invalidated state is shown.
     */
    @Test
    fun `switching SDKs and retry are blocked while tamper invalidation is still revoking`() = runTest {
        var invalidated = false
        val revocation = CompletableDeferred<Unit>()
        every { sessionsRepository.isSessionInvalidated } answers { invalidated }
        coEvery { sessionsRepository.getCardState("PI-example") } coAnswers {
            invalidated = true
            revocation.await()
            CardState.SessionInvalidated
        }
        viewModel.onHostResumed(activity)
        runCurrent()
        assertEquals(CardState.Loading, viewModel.provisioning.state.value)
        viewModel.onIntegrationVariantSelected(IntegrationVariant.SDK)
        viewModel.retry()
        runCurrent()
        assertEquals(IntegrationVariant.SESSIONS, viewModel.integrationVariant.value)
        coVerify(exactly = 0) { sdkRepository.getCardState(any()) }
        revocation.complete(Unit)
        runCurrent()
        assertEquals(CardState.SessionInvalidated, viewModel.provisioning.state.value)
        coVerify(exactly = 1) { sessionsRepository.getCardState(any()) }
    }

    /**
     * Checks that provisioning invalidation clears and zeroes revealed card details and blocks PIN entry before
     * backend revocation finishes. Sensitive data on screen must go as soon as tamper is known.
     */
    @Test
    fun `provisioning invalidation wipes displayed details before revocation completes`() = runTest {
        val revoked = CompletableDeferred<Unit>()
        coEvery { sessionsRepository.getCardState(any()) } coAnswers {
            revoked.await()
            CardState.SessionInvalidated
        }
        val details = RevealResult.CardDetails("12345678".toCharArray(), "123".toCharArray(), "03", "2030")
        coEvery { revealRepository.revealCardDetails(any()) } returns details
        viewModel.onHostResumed(activity)
        viewModel.revealCardDetails()
        runCurrent()
        assertSame(details, viewModel.cardReveal.state.value.result)

        invalidation.value = true
        runCurrent()

        assertEquals(CardState.SessionInvalidated, viewModel.provisioning.state.value)
        assertNull(viewModel.cardReveal.state.value.result)
        assertArrayEquals(CharArray(8), details.pan)
        assertArrayEquals(CharArray(3), details.cvc)
        assertTrue(viewModel.cardReveal.isSessionInvalidated)
        viewModel.cardReveal.enterDigit('1')
        assertEquals(0, viewModel.cardReveal.state.value.pinLength)
        assertTrue(!revoked.isCompleted)
        revoked.complete(Unit)
        runCurrent()
    }

    /**
     * Checks that a PIN reveal still running when invalidation happens is wiped instead of shown. A late
     * response must not put sensitive data back on screen.
     */
    @Test
    fun `provisioning invalidation suppresses a pending reveal before revocation completes`() = runTest {
        val revoked = CompletableDeferred<Unit>()
        val response = CompletableDeferred<RevealResult>()
        coEvery { sessionsRepository.getCardState(any()) } coAnswers {
            revoked.await()
            CardState.SessionInvalidated
        }
        coEvery { revealRepository.revealPin(any()) } coAnswers { response.await() }
        viewModel.onHostResumed(activity)
        viewModel.revealPin()
        runCurrent()

        invalidation.value = true
        runCurrent()
        val pin = RevealResult.Pin("1234".toCharArray())
        response.complete(pin)
        runCurrent()

        assertEquals(CardState.SessionInvalidated, viewModel.provisioning.state.value)
        assertNull(viewModel.cardReveal.state.value.result)
        assertArrayEquals(CharArray(4), pin.pin)
        assertTrue(!revoked.isCompleted)
        revoked.complete(Unit)
        runCurrent()
    }
}
