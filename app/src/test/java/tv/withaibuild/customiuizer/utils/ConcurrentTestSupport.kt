package tv.withaibuild.customiuizer.utils

import java.util.concurrent.Callable
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Start together and report worker failures on the JUnit thread. */
internal fun <T> runConcurrently(workers: Int, action: (Int) -> T): List<T> {
    val start = CyclicBarrier(workers)
    val pool = Executors.newFixedThreadPool(workers) { job -> Thread(job).apply { isDaemon = true } }
    try {
        val tasks = List(workers) { index ->
            Callable {
                start.await()
                action(index)
            }
        }
        return pool.invokeAll(tasks, 15, TimeUnit.SECONDS).mapIndexed { index, result ->
            if (result.isCancelled) throw AssertionError("Worker $index did not finish within 15 seconds")
            try {
                result.get()
            } catch (failure: ExecutionException) {
                throw failure.cause ?: failure
            }
        }
    } finally {
        pool.shutdownNow()
    }
}

internal fun runConcurrently(vararg actions: () -> Unit) =
    runConcurrently(actions.size) { actions[it]() }
