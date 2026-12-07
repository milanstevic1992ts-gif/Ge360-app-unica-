package it.edilmilan.ge360.core.common

import android.content.Context
import android.content.Intent
import android.widget.Toast
import java.util.UUID

/** Explicit internal Activity, no module-to-Jarvis dependency or exported receiver.
 * Only canonical IDs cross module boundaries; no notes or prices in Intent extras. */
object JarvisContextLink {
    const val EXTRA_KIND = "ge360.jarvis.context.kind"
    const val EXTRA_UUID = "ge360.jarvis.context.uuid"
    enum class Kind(val label: String) {
        JOBSITE("Cantiere"), ESTIMATE("Preventivo"), SURVEY("Rilievo")
    }
    data class Ref(val kind: Kind, val uuid: String)
    fun parse(kind: String?, id: String?): Ref? {
        val scope = Kind.values().firstOrNull { it.name == kind } ?: return null
        val uuid = id ?: return null
        if (!runCatching { UUID.fromString(uuid).toString().equals(uuid, ignoreCase = true) }.getOrDefault(false)) return null
        return Ref(scope, uuid)
    }
    fun open(context: Context, kind: Kind, uuid: String) {
        if (parse(kind.name, uuid) == null) {
            Toast.makeText(context, "Contesto non disponibile: salva e riapri la scheda", Toast.LENGTH_LONG).show()
            return
        }
        runCatching {
            context.startActivity(Intent().setClassName(context.packageName,
                "it.edilmilan.ge360.jarvis.JarvisActivity")
                .putExtra(EXTRA_KIND, kind.name).putExtra(EXTRA_UUID, uuid))
        }.onFailure { Toast.makeText(context, "Jarvis non disponibile", Toast.LENGTH_LONG).show() }
    }
}
