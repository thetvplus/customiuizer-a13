package tv.withaibuild.customiuizer.subs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MultiActionContractTest {

    private val launcherValues = intArrayOf(
        1, 2, 3, 4, 5, 6, 7, 17, 12, 26, 8, 9, 20, 10, 13, 14, 22, 23
    )

    @Test
    fun savedZeroNormalizesToNoAction() {
        assertEquals(1, MultiActionContract.normalize(0, launcherValues))
    }

    @Test
    fun savedNegativeNormalizesToNoAction() {
        assertEquals(1, MultiActionContract.normalize(-3, launcherValues))
    }

    @Test
    fun savedUnknownIdNormalizesToNoAction() {
        assertEquals(1, MultiActionContract.normalize(99, launcherValues))
    }

    @Test
    fun validSavedActionIsUnchanged() {
        assertEquals(8, MultiActionContract.normalize(8, launcherValues))
        assertEquals(1, MultiActionContract.normalize(1, launcherValues))
        assertEquals(10, MultiActionContract.normalize(10, launcherValues))
    }

    @Test
    fun saveThenReopenKeepsNormalizedValue() {
        val first = MultiActionContract.normalize(0, launcherValues)
        assertEquals(1, first)
        assertEquals(1, MultiActionContract.normalize(first, launcherValues))
    }

    @Test
    fun noActionValueIsOne() {
        assertEquals(1, MultiActionContract.NO_ACTION)
        assertTrue(launcherValues.contains(MultiActionContract.NO_ACTION))
    }

    @Test
    fun toggleActionIsTen() {
        assertEquals(10, MultiActionContract.TOGGLE_ACTION)
        assertTrue(launcherValues.contains(MultiActionContract.TOGGLE_ACTION))
    }

}

class MultiActionArrayContractTest {

    private val repo = File("").absoluteFile.let { root ->
        if (File(root, "app/src/main/res/values/arrays.xml").isFile) root
        else File("..").canonicalFile
    }

    private fun integerArray(name: String): IntArray {
        val xml = File(repo, "app/src/main/res/values/arrays.xml").readText()
        val block = Regex(
            """<integer-array name="$name">([\s\S]*?)</integer-array>"""
        ).find(xml)?.groupValues?.get(1) ?: error("missing $name")
        return Regex("""<item>(\d+)</item>""").findAll(block)
            .map { it.groupValues[1].toInt() }
            .toList()
            .toIntArray()
    }

    private fun stringArraySize(name: String): Int {
        val xml = File(repo, "app/src/main/res/values/arrays.xml").readText()
        val block = Regex(
            """<string-array name="$name">([\s\S]*?)</string-array>"""
        ).find(xml)?.groupValues?.get(1) ?: error("missing $name")
        return Regex("""<item>""").findAll(block).count()
    }

    private fun handledActionIds(): Set<Int> {
        val src = File(repo, "app/src/main/java/tv/withaibuild/customiuizer/mods/GlobalActions.kt").readText()
        val handled = mutableSetOf<Int>()
        val media = Regex("""if \(action >= 85 && action <= 88\)""").containsMatchIn(src)
        assertTrue(media)
        handled.addAll(85..88)
        val whenBlock = Regex(
            """return when \(action\) \{([\s\S]*?)else -> false"""
        ).find(src)?.groupValues?.get(1) ?: error("handleAction when-block missing")
        Regex("""^\s+(\d+)\s+->""", RegexOption.MULTILINE).findAll(whenBlock).forEach {
            handled.add(it.groupValues[1].toInt())
        }
        return handled
    }

    private fun handledToggleIds(): Set<Int> {
        val src = File(repo, "app/src/main/java/tv/withaibuild/customiuizer/mods/GlobalActions.kt").readText()
        val block = Regex(
            """val whatStr = when \(what\) \{([\s\S]*?)else -> return false"""
        ).find(src)?.groupValues?.get(1) ?: error("toggleThis when-block missing")
        return Regex("""^\s+(\d+)\s+->""", RegexOption.MULTILINE).findAll(block)
            .map { it.groupValues[1].toInt() }
            .toSet()
    }

    @Test
    fun advertisedActionArraysMatchHandlersAndLabels() {
        val handled = handledActionIds()
        val arrays = listOf(
            "global_actions_launcher" to "global_actions_launcher_val",
            "global_actions_navbar" to "global_actions_navbar_val",
            "global_actions_controls" to "global_actions_controls_val",
            "global_actions_statusbar" to "global_actions_statusbar_val",
            "global_lockscreen_actions" to "global_lockscreen_actions_val",
            "global_launch_actions" to "global_launch_actions_val"
        )
        for ((labels, valuesName) in arrays) {
            val values = integerArray(valuesName)
            assertEquals(labels, stringArraySize(labels), values.size)
            assertEquals(labels, 1, values.first())
            for (value in values) {
                if (value == MultiActionContract.NO_ACTION) continue
                assertTrue("$labels value $value has no GlobalActions handler", handled.contains(value))
            }
            assertTrue("$valuesName must expose toggle 10", values.contains(MultiActionContract.TOGGLE_ACTION))
        }
    }

    @Test
    fun advertisedTogglesHaveExecutionPaths() {
        val labels = stringArraySize("global_toggles")
        val values = integerArray("global_toggles_val")
        assertEquals(labels, values.size)
        val handled = handledToggleIds()
        for (value in values) {
            assertTrue("toggle $value has no toggleThis path", handled.contains(value))
        }
    }
}
