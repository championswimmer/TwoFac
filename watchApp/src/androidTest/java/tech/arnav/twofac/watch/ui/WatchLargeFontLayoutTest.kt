package tech.arnav.twofac.watch.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import tech.arnav.twofac.lib.storage.StoredAccount
import tech.arnav.twofac.lib.theme.AccountColorTag
import tech.arnav.twofac.watch.otp.WatchOtpEntry
import tech.arnav.twofac.watch.presentation.theme.TwofacTheme
import kotlin.math.hypot
import kotlin.math.min

class WatchLargeFontLayoutTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun emptyState_syncButton_staysWithinRoundBoundsAtLargeFont() {
        var clicked = 0
        var isRound = false
        var densityValue = 1f

        composeRule.setContent {
            val baseDensity = LocalDensity.current
            densityValue = baseDensity.density
            isRound = LocalConfiguration.current.isScreenRound
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.3f)
            ) {
                TwofacTheme {
                    EmptyStateContent(
                        isInitializing = false,
                        initMessage = null,
                        onSyncClick = { clicked++ },
                    )
                }
            }
        }

        val rootBounds = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        val buttonNode = composeRule.onNodeWithTag("watch_sync_button")

        // If the button is initially visible in the viewport, verify it is not clipped.
        val initialBounds = buttonNode.fetchSemanticsNode().boundsInRoot
        val buttonInitiallyVisible = initialBounds.top < rootBounds.bottom && initialBounds.bottom > rootBounds.top
        if (buttonInitiallyVisible) {
            assertContainedInScreen(
                label = "watch_sync_button (initial)",
                child = initialBounds,
                root = rootBounds,
                isRound = isRound,
                density = densityValue,
            )
        }

        buttonNode.performScrollTo()
        buttonNode.assertIsDisplayed()
        val scrolledBounds = buttonNode.fetchSemanticsNode().boundsInRoot
        assertContainedInScreen(
            label = "watch_sync_button (scrolled)",
            child = scrolledBounds,
            root = rootBounds,
            isRound = isRound,
            density = densityValue,
        )

        buttonNode.performClick()
        assertEquals(1, clicked)
    }

    @Test
    fun emptyState_withInitMessage_scrollsAndDisplaysWithoutClippingAtLargeFont() {
        val statusMessage = "Phone not reachable."
        var isRound = false
        var densityValue = 1f

        composeRule.setContent {
            val baseDensity = LocalDensity.current
            densityValue = baseDensity.density
            isRound = LocalConfiguration.current.isScreenRound
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.3f)
            ) {
                TwofacTheme {
                    EmptyStateContent(
                        isInitializing = false,
                        initMessage = statusMessage,
                        onSyncClick = {},
                    )
                }
            }
        }

        val rootBounds = composeRule.onRoot().fetchSemanticsNode().boundsInRoot

        val buttonNode = composeRule.onNodeWithTag("watch_sync_button")
        buttonNode.performScrollTo()
        buttonNode.assertIsDisplayed()
        assertContainedInScreen(
            label = "watch_sync_button (with message)",
            child = buttonNode.fetchSemanticsNode().boundsInRoot,
            root = rootBounds,
            isRound = isRound,
            density = densityValue,
        )

        composeRule.onNodeWithTag("watch_empty_list").performTouchInput { swipeUp() }
        val messageNode = composeRule.onNodeWithText(statusMessage)
        messageNode.assertIsDisplayed()
        assertContainedInScreen(
            label = "init_message",
            child = messageNode.fetchSemanticsNode().boundsInRoot,
            root = rootBounds,
            isRound = isRound,
            density = densityValue,
        )
    }

    @Test
    fun otpAccountScreen_sixDigitCode_staysWithinBoundsAtLargeFont() {
        verifyOtpCodeFits("123456")
    }

    @Test
    fun otpAccountScreen_eightDigitCode_staysWithinBoundsAtLargeFont() {
        verifyOtpCodeFits("12345678")
    }

    private fun verifyOtpCodeFits(otpCode: String) {
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.3f)
            ) {
                TwofacTheme {
                    OtpAccountScreen(
                        entry = WatchOtpEntry.Valid(
                            account = StoredAccount.DisplayAccount(
                                accountID = "test-account-$otpCode",
                                accountLabel = "very.long.email.address@example.com",
                                issuer = "Very Long Issuer Name For Testing",
                                color = AccountColorTag.PURPLE,
                            ),
                            issuer = "Very Long Issuer Name For Testing",
                            otpCode = otpCode,
                            nextRefreshAtEpochSec = 1_762_304_840L,
                            periodSec = 30L,
                        ),
                        currentEpochMillis = 1_762_304_820_000L,
                    )
                }
            }
        }

        val rootBounds = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        val codeNode = composeRule.onNodeWithTag("watch_otp_code")
        codeNode.assertIsDisplayed()
        val codeBounds = codeNode.fetchSemanticsNode().boundsInRoot
        val dpRect: DpRect = codeNode.getUnclippedBoundsInRoot()

        assertTrue(
            "OTP code '$otpCode' bounds $codeBounds should fit within root $rootBounds (dpRect=$dpRect)",
            codeBounds.left >= rootBounds.left - 1f &&
                codeBounds.right <= rootBounds.right + 1f &&
                codeBounds.top >= rootBounds.top - 1f &&
                codeBounds.bottom <= rootBounds.bottom + 1f,
        )
    }

    private fun assertContainedInScreen(
        label: String,
        child: Rect,
        root: Rect,
        isRound: Boolean,
        density: Float,
    ) {
        assertTrue(
            "$label rectangular bounds $child exceed root $root",
            child.left >= root.left - 1f &&
                child.right <= root.right + 1f &&
                child.top >= root.top - 1f &&
                child.bottom <= root.bottom + 1f,
        )
        if (isRound) {
            val cx = (root.left + root.right) / 2f
            val cy = (root.top + root.bottom) / 2f
            val radius = min(root.width, root.height) / 2f
            val tolerancePx = 1f * density
            val corners = listOf(
                child.left to child.top,
                child.right to child.top,
                child.left to child.bottom,
                child.right to child.bottom,
            )
            for ((x, y) in corners) {
                val dist = hypot((x - cx).toDouble(), (y - cy).toDouble()).toFloat()
                assertTrue(
                    "$label corner ($x, $y) is outside round screen radius=$radius (dist=$dist, center=($cx, $cy), child=$child, root=$root)",
                    dist <= radius + tolerancePx,
                )
            }
        }
    }
}
