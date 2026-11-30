package com.flue.launcher.surface.publicsettings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.flue.launcher.R
import com.flue.launcher.ui.theme.WatchLauncherTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** R17：下拖起手成功后，关于页只剩系统版本号和返回按钮能点，滑动全部被吞掉。 */
@RunWith(AndroidJUnit4::class)
class ResetCountingLockTest {
    @get:Rule
    val compose = createComposeRule()

    private val buildNumber: String
        get() = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.about_field_build_number)

    @Test
    fun swipesDoNothingWhileCountingButTapsStillCount() {
        var backs = 0
        var taps = 0
        compose.setContent {
            WatchLauncherTheme {
                Box(Modifier.fillMaxSize().testTag("page")) {
                    DeviceAboutPage(onBack = { backs++ }, onBuildNumberTap = { taps++ }, resetCounting = true)
                }
            }
        }
        compose.onNodeWithTag("page").performTouchInput { swipeRight() }
        compose.onNodeWithTag("page").performTouchInput { swipeUp() }
        compose.onNodeWithTag("page").performTouchInput { swipeDown() }
        compose.onNodeWithText(buildNumber).performClick()
        compose.onNodeWithText(buildNumber).performClick()
        compose.runOnIdle {
            assertEquals(0, backs)
            assertEquals(2, taps)
        }
    }

    @Test
    fun withoutCountingSwipeRightStillGoesBack() {
        var backs = 0
        compose.setContent {
            WatchLauncherTheme {
                Box(Modifier.fillMaxSize().testTag("page")) {
                    DeviceAboutPage(onBack = { backs++ }, onBuildNumberTap = {})
                }
            }
        }
        compose.onNodeWithTag("page").performTouchInput { swipeRight() }
        compose.runOnIdle { assertEquals(1, backs) }
    }

    @Test
    fun swallowedSwipesNeitherScrollNorClickButTapsGoThrough() {
        var clicks = 0
        val list = LazyListState()
        var locked by mutableStateOf(true)
        compose.setContent {
            Box(Modifier.fillMaxSize().swallowSwipes(locked)) {
                LazyColumn(Modifier.fillMaxSize().testTag("list"), state = remember { list }) {
                    items(40) { index ->
                        Text(
                            "row $index",
                            Modifier.fillMaxWidth().height(48.dp).testTag("row$index").clickable { clicks++ },
                        )
                    }
                }
            }
        }
        compose.onNodeWithTag("list").performTouchInput { swipeUp() }
        compose.runOnIdle {
            assertEquals(0, list.firstVisibleItemIndex)
            assertEquals(0, clicks)
        }
        compose.onNodeWithTag("row1").performClick()
        compose.runOnIdle { assertEquals(1, clicks) }

        locked = false
        compose.onNodeWithTag("list").performTouchInput { swipeUp() }
        compose.runOnIdle { assertTrue(list.firstVisibleItemIndex > 0) }
    }
}
