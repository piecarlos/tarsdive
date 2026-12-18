// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.core.command

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ScreenContextTest {
    private fun item(text: String) = ScreenItem(text, 0.0, 0.0, 10.0, 10.0)

    @Test
    fun noSnapshotAttachesNothing() {
        assertEquals("", ScreenContext.of(null))
    }

    @Test
    fun textsRideAlongInOrderWithTheForegroundApp() {
        val snap = ScreenSnapshot(400.0, 900.0, listOf(item("Saldo"), item("R$ 10")), "com.example.bank")
        val context = ScreenContext.of(snap)
        assertTrue(context.contains("com.example.bank"))
        assertTrue(context.indexOf("Saldo") < context.indexOf("R$ 10"))
    }

    @Test
    fun emptyScreenSaysSoInsteadOfVanishing() {
        val context = ScreenContext.of(ScreenSnapshot(400.0, 900.0, emptyList(), "com.example.app"))
        assertTrue(context.contains("Nenhum texto legível"))
    }

    @Test
    fun hugeScreensAreCutAtTheCap() {
        val items = (1..500).map { item("linha $it " + "x".repeat(50)) }
        val context = ScreenContext.of(ScreenSnapshot(400.0, 900.0, items, "com.example.app"))
        assertTrue(context.length <= ScreenContext.MAX_CHARS + 40)
        assertTrue(context.contains("omitido"))
    }

    @Test
    fun blockedContextNamesNoAppAndCarriesNoText() {
        val context = ScreenContext.blocked()
        assertTrue(context.contains("bloqueados"))
        assertFalse(context.contains("com."))
    }

    @Test
    fun ownerPolicyStripsBlockedAppsBeforeFormatting() {
        val policy = OwnerPolicy(blockedPackages = setOf("com.example.bank"))
        val snap = ScreenSnapshot(
            400.0, 900.0,
            listOf(item("segredo").copy(app = "com.example.bank"), item("público").copy(app = "com.example.app")),
            "com.example.app",
        )
        val context = ScreenContext.of(policy.readable(snap))
        assertFalse(context.contains("segredo"))
        assertTrue(context.contains("público"))
    }
}
