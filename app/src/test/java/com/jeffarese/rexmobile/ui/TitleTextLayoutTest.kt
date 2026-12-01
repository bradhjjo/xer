package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.layout
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TitleTextLayoutTest {
    @get:Rule val compose = createComposeRule()

    @Test fun brailleDoesNotChangeLineHeightOrBaseline() {
        val titles = listOf("π > probe", "π ⠙ probe", "π ⠀ probe", "π ⣿ probe", "> probe", "⠙ probe", ">", "⣿")
        val metrics = mutableMapOf<String, Pair<Int, Int>>()
        compose.setContent {
            MaterialTheme {
                Column {
                    for (title in titles) {
                        TitleText(title, Modifier.layout { measurable, constraints ->
                            val text = measurable.measure(constraints)
                            metrics[title] = text.height to text[FirstBaseline]
                            layout(text.width, text.height) { text.placeRelative(0, 0) }
                        }, fontSize = 16.sp, maxLines = 1)
                    }
                }
            }
        }
        compose.runOnIdle {
            assertEquals(titles.toSet(), metrics.keys)
            val (height, baseline) = metrics.getValue(titles.first())
            assertTrue(height > 0 && baseline != AlignmentLine.Unspecified)
            assertEquals(listOf(height to baseline), metrics.values.distinct())
        }
    }
}
