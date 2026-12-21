package it.edilmilan.ge360.core.common

import android.app.Activity
import android.widget.LinearLayout

/** Il centro cantiere delega la vista all'app, che conosce tutti gli archivi. */
object JobsiteFlow {
    /** Le quattro pagine della scheda cantiere. */
    const val TODAY = "Oggi"
    const val PHASES = "Fasi"
    const val MONEY = "Soldi"
    const val FILES = "Archivio"
    val PAGES = listOf(TODAY, PHASES, MONEY, FILES)

    /** Pagina da aprire per prima: una rata da chiedere apre «Soldi», non «Oggi». */
    const val EXTRA_PAGE = "it.edilmilan.ge360.extra.JOBSITE_PAGE"

    var closing: ((Activity, String) -> Unit)? = null
    var reopen: ((Activity, String) -> Unit)? = null
    var folder: ((Activity, String) -> Unit)? = null
    /** Schermata, colonna da riempire, cantiere, pagina. */
    var page: ((Activity, LinearLayout, String, String) -> Unit)? = null
}
