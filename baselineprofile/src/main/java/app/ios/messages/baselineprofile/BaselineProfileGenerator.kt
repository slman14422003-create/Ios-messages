package app.ios.messages.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Generates the baseline + startup profile of the Messages app.
 *
 *   CI:      GitHub Actions > "Baseline profile" > Run workflow (uses a Gradle managed device)
 *   Locally: gradle :app:generateBaselineProfile   (with baselineProfile { useConnectedDevices = true } for a real phone)
 *
 * The journey walks the screens a person actually uses in the first minute: cold start, a long fling in both
 * directions (the list rows are the hottest code), the tabs, and a push / pop. The app is built with BENCH = true
 * for this variant only, which seeds a synthetic list (bench_items) so an empty emulator still has rows to scroll.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule
    val rule = BaselineProfileRule()

    private val target: String =
        InstrumentationRegistry.getArguments().getString("targetAppId") ?: "app.ios.messages"

    @Test
    fun generate() = rule.collect(
        packageName = target,
        includeInStartupProfile = true,
    ) {
        // Runtime permissions, so the app lands on its real screens and not on the permission gate.
        listOf("android.permission.READ_SMS", "android.permission.READ_CONTACTS", "android.permission.POST_NOTIFICATIONS", "android.permission.READ_PHONE_STATE").forEach { device.executeShellCommand("pm grant $target $it") }

        pressHome()
        startActivityAndWait { it.putExtra("bench_items", 400) }

        val list = device.wait(Until.findObject(By.scrollable(true)), 8_000)
        if (list != null) {
            list.setGestureMargin(device.displayWidth / 5)
            repeat(5) { list.fling(Direction.DOWN); device.waitForIdle() }
            repeat(3) { list.fling(Direction.UP); device.waitForIdle() }
        }
        // Open the first row (detail / conversation) and come back: the push, the shared-element hop and the pop.
        device.findObject(By.scrollable(true))?.findObject(By.clickable(true))?.click()
        device.waitForIdle()
        Thread.sleep(600)
        device.pressBack()
        device.waitForIdle()
    }
}
