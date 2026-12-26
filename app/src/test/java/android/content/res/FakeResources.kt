package android.content.res

import android.util.DisplayMetrics

/** The plain JVM Android stubs don't retain the constructor's metrics or configuration. */
open class FakeResources(
    private val metrics: DisplayMetrics = DisplayMetrics().apply { density = 1f },
    private val config: Configuration = Configuration()
) : Resources(AssetManager(), metrics, config) {
    override fun getDisplayMetrics() = metrics
    override fun getConfiguration() = config
}
