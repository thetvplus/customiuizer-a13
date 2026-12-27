package miui.app

object MiuiFreeFormManager {
    class MiuiFreeFormStackInfo(@JvmField val packageName: String)
    var stacks = emptyList<MiuiFreeFormStackInfo>()
    @JvmStatic fun getAllFreeFormStackInfosOnDisplay(display: Int) = stacks
}
