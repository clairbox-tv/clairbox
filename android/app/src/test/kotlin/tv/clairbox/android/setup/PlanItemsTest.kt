package tv.clairbox.android.setup

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.clairbox.core.catalog.CheckInternetStep
import tv.clairbox.core.catalog.DisablePackageStep
import tv.clairbox.core.catalog.InstallAppStep
import tv.clairbox.core.catalog.OpenAppStep
import tv.clairbox.core.catalog.SetSettingStep
import tv.clairbox.core.setup.PlannedStep
import tv.clairbox.core.setup.SetupPlan

class PlanItemsTest {
    @Test
    fun `groups the steps of a plan into lines`() {
        val plan = SetupPlan(
            steps = listOf(
                PlannedStep("debloat-x", DisablePackageStep("com.a")),
                PlannedStep("debloat-x", DisablePackageStep("com.b")),
                PlannedStep("install-vlc", InstallAppStep("vlc")),
                PlannedStep("home-p", InstallAppStep("projectivy")),
                PlannedStep("home-p", OpenAppStep("projectivy")),
                PlannedStep("dns-c", SetSettingStep("global", "private_dns_specifier", "security.cloudflare-dns.com")),
                PlannedStep("dns-c", SetSettingStep("global", "private_dns_mode", "hostname")),
                PlannedStep("dns-c", CheckInternetStep),
            ),
            warnings = emptySet(),
            modelLists = emptyList(),
        )

        val grouped = PlanItems.group(plan)

        assertEquals(
            listOf(
                PlanItem.TurnOff(listOf("com.a", "com.b")),
                PlanItem.StoreInstall("install-vlc", "vlc"),
                PlanItem.StoreInstall("home-p", "projectivy"),
                PlanItem.OpenApp("home-p", "projectivy"),
                PlanItem.PrivateDns("dns-c", "security.cloudflare-dns.com"),
                PlanItem.CheckInternet("dns-c"),
            ),
            grouped.items,
        )
        assertEquals(listOf(0, 0, 1, 2, 3, 4, 4, 5), grouped.lineOfStep)
        assertEquals(listOf(2, 1, 1, 1, 2, 1), grouped.stepsPerLine)
    }

    @Test
    fun `a setting that is not a private DNS is its own line`() {
        val plan = SetupPlan(
            steps = listOf(
                PlannedStep("tweak", SetSettingStep("global", "private_dns_mode", "off")),
                PlannedStep("tweak", SetSettingStep("secure", "some_key", "1")),
            ),
            warnings = emptySet(),
            modelLists = emptyList(),
        )

        val grouped = PlanItems.group(plan)

        assertEquals(
            listOf(
                PlanItem.Setting("tweak", "global", "private_dns_mode", "off"),
                PlanItem.Setting("tweak", "secure", "some_key", "1"),
            ),
            grouped.items,
        )
    }

    @Test
    fun `an empty plan has no lines`() {
        assertEquals(GroupedPlan.EMPTY, PlanItems.group(SetupPlan(emptyList(), emptySet(), emptyList())))
    }
}
