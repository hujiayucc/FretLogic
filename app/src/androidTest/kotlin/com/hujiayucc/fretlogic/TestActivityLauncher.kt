package com.hujiayucc.fretlogic

import android.app.Activity
import android.app.Application
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.By
import com.hujiayucc.fretlogic.application.AppContainer
import com.hujiayucc.fretlogic.data.WorkbenchPreferences
import com.hujiayucc.fretlogic.ui.theme.FretLogicTheme
import com.hujiayucc.fretlogic.ui.theme.FretLogicThemeTokens
import com.hujiayucc.fretlogic.workbench.WorkbenchPage
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertTrue
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

internal const val testDisplayArgs = "--es debug_lang system --es debug_theme default --es debug_dark_mode system"
private val testDefaults = WorkbenchPreferences()

@Composable
internal fun DefaultTestTheme(
    content: @Composable (FretLogicThemeTokens) -> Unit
) {
    FretLogicTheme(
        testDefaults.theme, testDefaults.darkMode, testDefaults.performance, testDefaults.glassMotion, content
    )
}

internal fun scrollVertically(device: UiDevice, packageName: String, direction: Direction, distance: Float = 0.65f): Boolean {
    val target = device.findObjects(By.pkg(packageName).scrollable(true))
        .mapNotNull { view ->
            try {
                val bounds = view.visibleBounds
                (view to bounds).takeIf { bounds.height() > bounds.width() * 0.25f }
            } catch (_: StaleObjectException) {
                null
            }
        }
        .minByOrNull { it.second.height() }
        ?.first ?: return false
    return try {
        target.scroll(direction, distance)
    } catch (_: StaleObjectException) {
        false
    }
}

internal class ScoresActivityLaunch(
    val activity: MainActivity,
    private val container: AppContainer,
    private val preferences: WorkbenchPreferences,
    private val page: WorkbenchPage
) {
    fun close(instrumentation: android.app.Instrumentation) {
        val destroyed = CountDownLatch(1)
        val application = activity.application as Application
        val callbacks = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityDestroyed(candidate: Activity) {
                if (candidate === activity) destroyed.countDown()
            }

            override fun onActivityCreated(activity: Activity, state: android.os.Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: android.os.Bundle) = Unit
        }
        application.registerActivityLifecycleCallbacks(callbacks)
        try {
            instrumentation.runOnMainSync {
                container.applyPreviewPreferences { preferences }
                container.appliedDebugConfig = null
                container.session.page = page
                if (activity.isDestroyed) destroyed.countDown() else activity.finish()
            }
            assertTrue("Scores Activity did not finish", destroyed.await(10, TimeUnit.SECONDS))
        } finally {
            application.unregisterActivityLifecycleCallbacks(callbacks)
        }
    }
}

internal fun launchScoresActivity(
    context: Context,
    instrumentation: android.app.Instrumentation,
    tab: String = "scores"
): ScoresActivityLaunch {
    val application = context.applicationContext as Application
    val fretLogicApplication = application as FretLogicApplication
    val container = fretLogicApplication.container
    val preferences = container.preferences
    val page = container.session.page
    val resumedActivity = AtomicReference<MainActivity?>()
    val resumed = CountDownLatch(1)
    val callbacks = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityResumed(activity: Activity) {
            if (activity is MainActivity) {
                resumedActivity.set(activity)
                resumed.countDown()
            }
        }

        override fun onActivityCreated(activity: Activity, state: android.os.Bundle?) = Unit
        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, state: android.os.Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }
    application.registerActivityLifecycleCallbacks(callbacks)
    try {
        container.appliedDebugConfig = null
        instrumentation.uiAutomation.executeShellCommand("cmd statusbar collapse").close()
        instrumentation.uiAutomation.executeShellCommand("input keyevent 224").close()
        val result = instrumentation.uiAutomation.executeShellCommand(
            "am start -W --activity-clear-top --activity-single-top " +
                "-n ${context.packageName}/.MainActivity " +
                "--es debug_tab $tab $testDisplayArgs"
        )
        val output = android.os.ParcelFileDescriptor.AutoCloseInputStream(result)
            .bufferedReader().use { it.readText() }
        assertTrue("Scores Activity failed to launch: $output", output.contains("Status: ok"))

        val alreadyResumed = AtomicReference<MainActivity?>()
        instrumentation.runOnMainSync {
            alreadyResumed.set(
                ActivityLifecycleMonitorRegistry.getInstance()
                    .getActivitiesInStage(Stage.RESUMED)
                    .filterIsInstance<MainActivity>()
                    .lastOrNull()
            )
        }
        alreadyResumed.get()?.let { return ScoresActivityLaunch(it, container, preferences, page) }
        assertTrue("Scores Activity did not resume", resumed.await(10, TimeUnit.SECONDS))
        return ScoresActivityLaunch(requireNotNull(resumedActivity.get()), container, preferences, page)
    } finally {
        application.unregisterActivityLifecycleCallbacks(callbacks)
    }
}

class ScoresActivityHostRule : TestRule {
    internal var launch: ScoresActivityLaunch? = null
        private set

    override fun apply(base: Statement, description: Description): Statement = object : Statement() {
        override fun evaluate() {
            val instrumentation = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
            val started = launchScoresActivity(instrumentation.targetContext, instrumentation)
            launch = started
            try {
                base.evaluate()
            } finally {
                launch = null
                started.close(instrumentation)
            }
        }
    }
}

internal fun createScoresActivityComposeRule(): androidx.compose.ui.test.junit4.AndroidComposeTestRule<ScoresActivityHostRule, MainActivity> {
    val host = ScoresActivityHostRule()
    return androidx.compose.ui.test.junit4.v2.AndroidComposeTestRule(host, ComposeUiTestConfig()) { rule ->
        requireNotNull(rule.launch).activity
    }
}
