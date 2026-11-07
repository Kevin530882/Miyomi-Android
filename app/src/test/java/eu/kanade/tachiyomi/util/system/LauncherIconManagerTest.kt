package eu.kanade.tachiyomi.util.system

import android.content.ComponentName
import android.content.pm.PackageManager
import eu.kanade.domain.ui.model.ThemeMode
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class LauncherIconManagerTest {
    private val manager = mockk<PackageManager>()
    private val light = mockk<ComponentName>()
    private val dark = mockk<ComponentName>()
    private var lightState = PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
    private var darkState = PackageManager.COMPONENT_ENABLED_STATE_DEFAULT

    @BeforeEach
    fun setup() {
        mockkStatic(ComponentName::class)
        every {
            ComponentName.createRelative("app.mihon.dev", "eu.kanade.tachiyomi.ui.main.LightLauncherAlias")
        } returns light
        every {
            ComponentName.createRelative("app.mihon.dev", "eu.kanade.tachiyomi.ui.main.DarkLauncherAlias")
        } returns dark
        every { manager.getComponentEnabledSetting(light) } answers { lightState }
        every { manager.getComponentEnabledSetting(dark) } answers { darkState }
        every { manager.setComponentEnabledSetting(light, any(), any()) } answers { lightState = secondArg() }
        every { manager.setComponentEnabledSetting(dark, any(), any()) } answers { darkState = secondArg() }
    }

    @AfterEach
    fun teardown() {
        unmockkStatic(ComponentName::class)
    }

    @Test
    fun `manifest light default needs no launcher broadcast`() {
        LauncherIconManager.setIcon(manager, "app.mihon.dev", false) shouldBe true
        verify(exactly = 0) { manager.setComponentEnabledSetting(any(), any(), any()) }
    }

    @Test
    fun `switch enables selected alias before disabling old alias and keeps the process alive`() {
        LauncherIconManager.setIcon(manager, "app.mihon.dev", true) shouldBe true
        verifyOrder {
            manager.setComponentEnabledSetting(
                dark,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP,
            )
            manager.setComponentEnabledSetting(
                light,
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            )
        }
        LauncherIconManager.setIcon(manager, "app.mihon.dev", false) shouldBe true
        lightState shouldBe PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        darkState shouldBe PackageManager.COMPONENT_ENABLED_STATE_DISABLED
    }

    @Test
    fun `repeated theme emissions do not toggle an already correct launcher`() {
        repeat(3) { LauncherIconManager.setIcon(manager, "app.mihon.dev", true) shouldBe true }
        verify(exactly = 1) { manager.setComponentEnabledSetting(dark, any(), any()) }
        verify(exactly = 1) { manager.setComponentEnabledSetting(light, any(), any()) }
    }

    @Test
    fun `failed enable leaves the existing launcher available`() {
        every { manager.setComponentEnabledSetting(dark, any(), any()) } throws
            SecurityException("Launcher rejected update")
        LauncherIconManager.setIcon(manager, "app.mihon.dev", true) shouldBe false
        verify(exactly = 0) { manager.setComponentEnabledSetting(light, any(), any()) }
        lightState shouldBe PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
    }

    @Test
    fun `failed disable keeps selected launcher enabled and a later retry repairs the duplicate`() {
        every { manager.setComponentEnabledSetting(light, any(), any()) } throws
            IllegalArgumentException("Temporary failure")
        LauncherIconManager.setIcon(manager, "app.mihon.dev", true) shouldBe false
        darkState shouldBe PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        every { manager.setComponentEnabledSetting(light, any(), any()) } answers { lightState = secondArg() }
        LauncherIconManager.setIcon(manager, "app.mihon.dev", true) shouldBe true
        lightState shouldBe PackageManager.COMPONENT_ENABLED_STATE_DISABLED
    }

    @Test
    fun `both disabled aliases recover by enabling the selected entry`() {
        lightState = PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        darkState = PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        LauncherIconManager.setIcon(manager, "app.mihon.dev", false) shouldBe true
        lightState shouldBe PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        darkState shouldBe PackageManager.COMPONENT_ENABLED_STATE_DISABLED
    }

    @Test
    fun `explicit themes override system mode and system preference follows it`() {
        LauncherIconManager.isDark(ThemeMode.LIGHT, true) shouldBe false
        LauncherIconManager.isDark(ThemeMode.DARK, false) shouldBe true
        LauncherIconManager.isDark(ThemeMode.SYSTEM, false) shouldBe false
        LauncherIconManager.isDark(ThemeMode.SYSTEM, true) shouldBe true
    }
}
