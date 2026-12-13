package com.familyhealth.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.familyhealth.app.ui.design.HealthTheme
import com.familyhealth.app.ui.design.KitGallery
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** DESIGN-V3 slice 1: the kit speaks its state and keeps key text whole at large font scales. */
@RunWith(AndroidJUnit4::class)
class DesignKitTest {
    @get:Rule val compose = createComposeRule()

    private fun showKit(fontScale: Float) = compose.setContent {
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
            HealthTheme { Box(Modifier.verticalScroll(rememberScrollState())) { KitGallery() } }
        }
    }

    private fun assertNotTruncated(text: String) {
        val node = compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
        val layout = layouts.single()
        // hasVisualOverflow compares against the full paragraph width (the constraint), so it also fires for
        // a short line in a wide box. Truncation means a line runs past the box, height is cut, or an ellipsis.
        val lastLine = layout.lineCount - 1
        val lineOutside = (0..lastLine).any { layout.getLineRight(it) > layout.size.width + 1f }
        assertFalse(
            "\"$text\" is cut off (lineOutside=$lineOutside, height=${layout.didOverflowHeight}, ellipsized=${layout.isLineEllipsized(lastLine)}, size=${layout.size})",
            lineOutside || layout.didOverflowHeight || layout.isLineEllipsized(lastLine),
        )
    }

    @Test fun kitAnnouncesStatesPeopleAndIconActions() {
        showKit(1f)
        compose.onNodeWithContentDescription("Showing Everyone. Change person").assertExists()
        compose.onNodeWithContentDescription("Capture a document").assertExists()
        compose.onNodeWithContentDescription("Settings").assertExists()
        compose.onNodeWithContentDescription("High-alert medicine: Once a week · Mondays only").assertExists()
        compose.onNodeWithContentDescription("Alert: High").assertExists()
        compose.onNodeWithContentDescription("Needs review: Check this").assertExists()
        compose.onNodeWithContentDescription("38 is above the range 0 to 20").assertExists()
        compose.onNodeWithContentDescription("Records, 1 to review").assertExists()
        compose.onNodeWithContentDescription("Done: Normal").assertExists()
    }

    @Test fun disabledPrimaryShowsItsReason() {
        showKit(1f)
        compose.onNode(hasText("Confirm 1 of 2") and hasClickAction()).assertIsNotEnabled()
        compose.onNodeWithText("Check the highlighted field to confirm.").assertExists()
    }

    @Test fun keyTextStaysWholeAtFontScaleOnePointThree() {
        showKit(1.3f)
        listOf("Methotrexate 15 mg", "Dr Kumar", "3 of 4 tests ready", "Refill before Friday", "Taken", "Anaya Rao", "Sat 5 Dec", "9:30 pm").forEach(::assertNotTruncated)
    }

    @Test fun keyTextStaysWholeAtFontScaleTwo() {
        showKit(2f)
        listOf("Methotrexate 15 mg", "Dr Kumar", "Wed 4 Nov", "3 of 4 tests ready", "Refill before Friday", "Taken", "Anaya Rao", "Sat 5 Dec", "9:30 pm", "C-reactive protein · 1 Dec 2026").forEach(::assertNotTruncated)
    }

    @Test fun aRowHeaderBadgeDropsUnderALongHeaderAtFontScaleTwo() {
        showKit(2f)
        val rootWidth = compose.onRoot().fetchSemanticsNode().size.width
        val title = "C-reactive protein · 1 Dec 2026"
        compose.onNodeWithText(title, useUnmergedTree = true).performScrollTo()
        // boundsInRoot is clipped to the visible area; position and size are not.
        val text = compose.onNodeWithText(title, useUnmergedTree = true).fetchSemanticsNode()
        val badge = compose.onNodeWithContentDescription("Warning: Slightly high").fetchSemanticsNode()
        val textBottom = text.positionInRoot.y + text.size.height
        val badgeRight = badge.positionInRoot.x + badge.size.width
        assertTrue("badge did not drop below the header text: text=${text.positionInRoot} ${text.size}, badge=${badge.positionInRoot}", badge.positionInRoot.y >= textBottom)
        assertTrue("badge runs off screen: $badgeRight > $rootWidth", badgeRight <= rootWidth)    }

    @Test fun badgesWrapOntoNewLinesInsteadOfRunningOffScreen() {
        showKit(2f)
        val rootWidth = compose.onRoot().fetchSemanticsNode().size.width
        compose.onNodeWithContentDescription("Alert: High").performScrollTo()
        // boundsInRoot is clipped to the visible area; position and size are not.
        val first = compose.onNodeWithContentDescription("Alert: High").fetchSemanticsNode().positionInRoot
        val lastNode = compose.onNodeWithContentDescription("Note: Due 17 Nov").fetchSemanticsNode()
        val lastRight = lastNode.positionInRoot.x + lastNode.size.width
        assertTrue("last badge runs off screen: $lastRight > $rootWidth", lastRight <= rootWidth)
        assertTrue("badges did not wrap onto a new line: first=$first last=${lastNode.positionInRoot}", lastNode.positionInRoot.y > first.y)
    }
}
