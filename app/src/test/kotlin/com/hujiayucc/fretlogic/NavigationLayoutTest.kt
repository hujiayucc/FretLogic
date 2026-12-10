package com.hujiayucc.fretlogic

import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.data.BottomNavigationStyle
import com.hujiayucc.fretlogic.ui.navigation.navigationClearance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NavigationLayoutTest {
    @Test
    fun fixedAndFloatingStylesReserveMatchingClearance() {
        assertEquals(
            navigationClearance(BottomNavigationStyle.FIXED),
            navigationClearance(BottomNavigationStyle.FLOATING)
        )
    }

    @Test
    fun compactStyleKeepsItsSmallerNavigationFootprint() {
        assertEquals(72.dp, navigationClearance(BottomNavigationStyle.COMPACT))
        assertTrue(navigationClearance(BottomNavigationStyle.FIXED) > navigationClearance(BottomNavigationStyle.COMPACT))
    }
}
