package it.edilmilan.ge360.core.common.economy

import android.content.Context

/** Lets Spese show what the document archive is waiting for, without depending on it. */
object ExpenseInbox {
    /** [nextDue] is yyyy-MM-dd or blank; [toPayCents] are invoices still to pay, not new expenses. */
    data class Summary(val toComplete: Int = 0, val toSquare: Int = 0, val toPay: Int = 0, val toPayCents: Long = 0L, val nextDue: String = "")

    @Volatile var reader: ((Context) -> Summary)? = null
    fun read(context: Context): Summary = runCatching { reader?.invoke(context) }.getOrNull() ?: Summary()
}
