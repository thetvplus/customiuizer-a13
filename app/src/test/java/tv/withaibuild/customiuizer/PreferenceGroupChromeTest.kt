package tv.withaibuild.customiuizer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PreferenceGroupChromeTest {

    @Test
    fun topLevelCategoriesBecomeHeadersOutsideCards() {
        val chrome = PreferenceGroupChrome.layout(
            listOf(
                header(),
                item(),
                item(),
                header(),
                item(),
            )
        )
        assertEquals(5, chrome.size)
        assertEquals(PreferenceGroupChrome.Kind.SECTION_HEADER, chrome[0].kind)
        assertTrue(chrome[1].cardStart)
        assertTrue(chrome[2].cardEnd)
        assertTrue(chrome[1].dividerBelow)
        assertFalse(chrome[2].dividerBelow)
        assertEquals(PreferenceGroupChrome.Kind.SECTION_HEADER, chrome[3].kind)
        assertTrue(chrome[4].cardStart && chrome[4].cardEnd)
    }

    @Test
    fun nestedCategoriesStayInsideTheCard() {
        val chrome = PreferenceGroupChrome.layout(
            listOf(
                header(),
                item(),
                innerHeader(),
                item(),
            )
        )
        assertEquals(PreferenceGroupChrome.Kind.INNER_HEADER, chrome[2].kind)
        assertTrue(chrome[1].cardStart)
        assertTrue(chrome[3].cardEnd)
        assertFalse("Inner headings have breathing room, without rules on either side", chrome[1].dividerBelow)
        assertFalse(chrome[2].dividerBelow)
    }

    @Test
    fun hiddenTopLevelTitleDoesNotSitInTheCard() {
        val chrome = PreferenceGroupChrome.layout(
            listOf(
                hiddenHeader(),
                item(),
                item(),
            )
        )
        assertEquals(PreferenceGroupChrome.Kind.HIDDEN_HEADER, chrome[0].kind)
        assertTrue(chrome[1].cardStart)
        assertTrue(chrome[2].cardEnd)
    }

    @Test
    fun emptyVisibleGroupDoesNotLeaveAnOrphanHeading() {
        val chrome = PreferenceGroupChrome.layout(listOf(header(), header(), item()))
        assertEquals(PreferenceGroupChrome.Kind.HIDDEN_HEADER, chrome[0].kind)
        assertEquals(PreferenceGroupChrome.Kind.SECTION_HEADER, chrome[1].kind)
        assertTrue(chrome[2].cardStart && chrome[2].cardEnd)
    }

    @Test
    fun ungroupedPrefixBecomesItsOwnCard() {
        val chrome = PreferenceGroupChrome.layout(
            listOf(
                item(),
                item(),
                header(),
                item(),
            )
        )
        assertTrue(chrome[0].cardStart)
        assertTrue(chrome[1].cardEnd)
        assertEquals(PreferenceGroupChrome.Kind.SECTION_HEADER, chrome[2].kind)
    }

    @Test
    fun standaloneStatusAfterASectionGetsItsOwnCard() {
        val standalone = item().copy(isTopLevel = true)
        val chrome = PreferenceGroupChrome.layout(listOf(header(), item(), standalone, standalone))
        assertTrue(chrome[1].cardStart && chrome[1].cardEnd)
        assertTrue(chrome[2].cardStart && chrome[3].cardEnd)
    }

    @Test
    fun emptyInputIsEmpty() {
        assertTrue(PreferenceGroupChrome.layout(emptyList()).isEmpty())
    }

    @Test fun flatHeadingLabelsOnlyTheFollowingSiblings() {
        val flat = header().copy(flatHeading = true)
        val sibling = item().copy(isTopLevel = true)
        val rows = listOf(flat, sibling, sibling, flat, header(), item(), sibling)
        val chrome = PreferenceGroupChrome.layout(rows)
        assertEquals(PreferenceGroupChrome.Kind.SECTION_HEADER, chrome[0].kind)
        assertTrue(chrome[1].cardStart && chrome[1].dividerBelow)
        assertTrue(chrome[2].cardEnd)
        assertEquals(PreferenceGroupChrome.Kind.HIDDEN_HEADER, chrome[3].kind)
        assertTrue(chrome[5].cardStart && chrome[5].cardEnd)
        assertTrue(chrome[6].cardStart && chrome[6].cardEnd)
    }

    private fun header() = PreferenceGroupChrome.InputRow(
        isCategory = true,
        isTopLevel = true,
        titleVisible = true,
    )

    @Test fun supportingTextStaysWithItsOwnerAndSectionIntrosDoNotGetARule() {
        val description = PreferenceGroupChrome.InputRow(false, false, true, supportingText = true)
        val chrome = PreferenceGroupChrome.layout(listOf(header(), description, item(), description, description, item()))
        assertFalse(chrome[1].dividerBelow)
        assertFalse(chrome[2].dividerBelow)
        assertFalse(chrome[3].dividerBelow)
        assertTrue("The rule follows the whole feature, including its explanation", chrome[4].dividerBelow)
        assertFalse(chrome[5].dividerBelow)
    }

    private fun hiddenHeader() = PreferenceGroupChrome.InputRow(
        isCategory = true,
        isTopLevel = true,
        titleVisible = false,
    )

    private fun innerHeader() = PreferenceGroupChrome.InputRow(
        isCategory = true,
        isTopLevel = false,
        titleVisible = true,
    )

    private fun item() = PreferenceGroupChrome.InputRow(
        isCategory = false,
        isTopLevel = false,
        titleVisible = true,
    )
}
