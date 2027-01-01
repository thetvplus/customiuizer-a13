package miui.hardware.display

object DisplayFeatureManager {
    var effect: ((Int, Int) -> Unit)? = null

    @JvmStatic fun getInstance() = this

    fun setScreenEffect(id: Int, value: Int) {
        effect?.invoke(id, value)
    }
}
