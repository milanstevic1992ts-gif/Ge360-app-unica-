package it.edilmilan.ge360.core.common

import android.app.Activity
import android.widget.LinearLayout

/** Il centro cantiere delega la vista all'app, che conosce tutti gli archivi. */
object JobsiteFlow {
    var overview: ((Activity, LinearLayout, String) -> Unit)? = null
}
