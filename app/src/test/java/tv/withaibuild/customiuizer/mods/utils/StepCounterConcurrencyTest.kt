package tv.withaibuild.customiuizer.mods.utils

import org.junit.Assert.*
import org.junit.Test
import tv.withaibuild.customiuizer.utils.runConcurrently

class StepCounterConcurrencyTest {

    @Test
    fun tryStartQueryAndInvalidateRacesAreSafe() {
        val lifecycle = StepCounterController.Lifecycle()
        lifecycle.setHasViews(true)
        lifecycle.onScreenOn()

        var lastId = 0L
        runConcurrently(
            {
                repeat(400) {
                    val ticket = requireNotNull(lifecycle.tryStartQuery())
                    assertTrue(ticket.queryId > lastId)
                    lastId = ticket.queryId
                    lifecycle.finishQuery(ticket)
                }
            },
            { repeat(400) { lifecycle.invalidate() } }
        )
        val fresh = requireNotNull(lifecycle.tryStartQuery())
        assertTrue(fresh.queryId > lastId)
        assertTrue(lifecycle.canPublish(fresh))
        assertTrue(lifecycle.finishQuery(fresh))
        lifecycle.invalidate()
        assertFalse(lifecycle.canPublish(fresh))
    }
}
