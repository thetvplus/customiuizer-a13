package miui.systemui.controlcenter.qs

/** Only the MIUI 14 pager members touched by the grid hook. */
class QSPager {
    val columns = 4
    var rows = 4
    var collapse = true
    val header = Header()
    val records = ArrayList<Int>()
    val pages = arrayListOf(Page())
    val adapter = Adapter()
    var pageIndicator: Any? = null
    var updates = 0
    var failCreate = false

    fun distributeTiles() = Unit
    fun createPage(): Page {
        check(!failCreate)
        return Page()
    }
    fun updatePagesPadding() { updates++ }
    fun setAdapter(value: Adapter) { check(value === adapter) }

    class Header(var row: Int = 2)
    class Adapter {
        var changes = 0
        fun notifyDataSetChanged() { changes++ }
    }
    class Page {
        val tiles = ArrayList<Int>()
        var header: Header? = null
        var removals = 0
        fun removeTiles() {
            removals++
            tiles.clear()
        }
        fun setTiles(records: Collection<Int>, group: Header?) {
            tiles.addAll(records)
            header = group
        }
    }
}
