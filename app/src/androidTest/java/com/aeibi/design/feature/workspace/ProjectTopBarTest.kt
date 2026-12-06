package com.aeibi.design.feature.workspace

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.aeibi.design.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ProjectTopBarTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun longProjectNameIsEllipsizedAndActionsRemainClickable() {
        val name = "LongProjectNameWithoutSpaces".repeat(8)
        val clicked = mutableListOf<Int>()
        composeTestRule.setContent {
            Box(Modifier.width(360.dp)) {
                ProjectTopBar(
                    projectName = name,
                    onBackClick = { clicked.add(R.string.workspace_cd_back_home) },
                    onSessionsClick = { clicked.add(R.string.workspace_cd_sessions) },
                    onPreviewClick = { clicked.add(R.string.workspace_cd_preview) },
                    onMoreClick = { clicked.add(R.string.workspace_cd_actions) }
                )
            }
        }

        val layouts = mutableListOf<TextLayoutResult>()
        composeTestRule.onNodeWithText(name).assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { getLayouts ->
                assertTrue(getLayouts(layouts))
            }
        val titleLayout = layouts.single()
        assertEquals(1, titleLayout.lineCount)
        assertTrue(titleLayout.isLineEllipsized(0))

        val actions = listOf(
            R.string.workspace_cd_back_home,
            R.string.workspace_cd_sessions,
            R.string.workspace_cd_preview,
            R.string.workspace_cd_actions
        )
        actions.forEach { action ->
            composeTestRule.onNodeWithContentDescription(composeTestRule.activity.getString(action))
                .assertIsDisplayed()
                .performTouchInput { click() }
        }
        assertEquals(actions, clicked)
    }
}
