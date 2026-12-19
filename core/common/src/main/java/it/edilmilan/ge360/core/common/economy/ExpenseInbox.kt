package it.edilmilan.ge360.core.common.economy

import android.content.Context

/** Lets Spese show how many documents still wait for an amount, without depending on the document archive. */
object ExpenseInbox {
    @Volatile var counter: ((Context) -> Int)? = null
    fun count(context: Context): Int = runCatching { counter?.invoke(context) ?: 0 }.getOrDefault(0)
}
