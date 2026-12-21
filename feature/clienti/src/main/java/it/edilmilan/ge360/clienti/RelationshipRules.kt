package it.edilmilan.ge360.clienti

object RelationshipRules {
    fun deltaFor(signal: String): Int = when (signal) {
        "Positivo" -> 10
        "Curioso" -> 5
        "Neutro" -> 0
        "Dubbioso" -> -5
        "Negativo" -> -10
        "Teso" -> -15
        else -> 0
    }

    data class Preview(val pulse: Int, val temperature: String)

    // La temperatura è una scelta manuale in Clienti.
    fun preview(pulse: Int, temperature: String, signal: String) =
        Preview((pulse + deltaFor(signal)).coerceIn(0, 100), temperature)
}
