package org.sdm.panel

/**
 * Avisos en directo: lo que va mal y quien emite puede no ver (se pierden fotogramas, la conexión no da, el micro está
 * cerrado). Mira los datos que OBS da cada segundo y devuelve el aviso, o null. Solo cuenta lo que dura: un tropiezo
 * suelto no es para avisar.
 */
class Avisos {
    private class Sample(val at: Long, val dropped: Long, val total: Long)
    private val last = ArrayDeque<Sample>()
    private var usual = 0.0          // el bitrate normal de este directo
    private var since = 0L           // desde cuándo se está en directo
    private var lowAt = 0L           // desde cuándo va bajo
    private var mutedAt = 0L
    private var dropUntil = 0L

    /** [muted]: todos los micrófonos silenciados (null = no se sabe, o es a propósito). */
    fun step(now: Long, live: Boolean, dropped: Long, total: Long, kbps: Int, congestion: Double, muted: Boolean?): String? {
        if (!live) { last.clear(); usual = 0.0; since = 0; lowAt = 0; mutedAt = 0; dropUntil = 0; return null }
        if (since == 0L) since = now
        if (last.isNotEmpty() && total < last.last().total) last.clear() // otro directo: OBS vuelve a contar de cero
        last.addLast(Sample(now, dropped, total))
        while (now - last.first().at > 10_000) last.removeFirst()
        val d = last.last().dropped - last.first().dropped; val t = last.last().total - last.first().total
        if (t > 60 && d * 50 > t) dropUntil = now + 5000 // más del 2 % en los últimos 10 s
        // Los primeros segundos el bitrate está subiendo: aún no dice nada.
        if (now - since > 15_000 && kbps >= 0) {
            val low = usual > 500 && (kbps < usual * 0.05 || (kbps < usual * 0.5 && congestion > 0.2))
            if (!low) { lowAt = 0; usual = if (usual == 0.0) kbps.toDouble() else usual * 0.95 + kbps * 0.05 } else if (lowAt == 0L) lowAt = now
        }
        if (muted != true) mutedAt = 0 else if (mutedAt == 0L) mutedAt = now
        return when {
            now < dropUntil -> DROPS
            lowAt != 0L && now - lowAt >= 4000 -> SLOW
            mutedAt != 0L && now - mutedAt >= 10_000 -> MUTED
            else -> null
        }
    }

    companion object {
        const val DROPS = "Se pierden fotogramas"
        const val SLOW = "La conexión no da para el directo"
        const val MUTED = "Estás en directo con el micro silenciado"
    }
}
