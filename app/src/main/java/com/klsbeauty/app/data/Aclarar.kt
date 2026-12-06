package com.klsbeauty.app.data

import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.data.db.NotaGerente
import kotlinx.coroutines.flow.first

/**
 * Lo que el gerente todavía no tiene claro del negocio. Vive en la bitácora como notas tipo ACLARAR:
 * abiertas (vigente) hasta que se conversan o hasta que los datos de la app ya lo responden.
 * La lista base sale de los datos (funciona sin IA); el gerente puede agregar temas y cerrarlos.
 */
object Aclarar {
    const val TIPO = "ACLARAR"

    /** Un tema que la app sabe detectar por sí sola. [falta] = los datos todavía no lo responden. */
    data class Tema(val titulo: String, val porque: String, val area: String, val ruta: String, val falta: suspend (AppContainer) -> Boolean)

    val temas: List<Tema> = listOf(
        Tema("En qué punto está el negocio", "Cambia todo el plan: no es lo mismo preparar la apertura que conseguir más clientas.", "GENERAL", "ruta") { c ->
            c.settings.etapa.first().isBlank()
        },
        Tema("Tus precios reales", "La app trae los precios de referencia del manual; con los tuyos se calculan bien la meta y los márgenes.", "FINANZAS", "servicios") { c ->
            val porCodigo = Seed.services.associateBy { it.code }
            c.repo.services.list().all { s -> porCodigo[s.code]?.price == s.price }
        },
        Tema("Tus gastos fijos del mes", "Arriendo, servicios, publicidad: sin ellos el punto de equilibrio sale mal.", "FINANZAS", "finanzas") { c ->
            val base = Seed.fixedCosts.map { it.concept to it.monthly }.toSet()
            c.repo.fixedCosts.list().map { it.concept to it.monthly }.toSet() == base
        },
        Tema("Cuánto quieres ganar al mes", "Es tu sueldo objetivo: de ahí sale la meta de ventas y los servicios por día.", "FINANZAS", "ajustes") { c ->
            c.settings.current().profitGoal == BusinessSettings().profitGoal
        },
        Tema("Tus días y horas de trabajo", "Con eso mido cuánta agenda te queda libre y cuándo conviene contratar.", "OPERACION", "ajustes") { c ->
            val s = c.settings.current(); val d = BusinessSettings()
            s.workDaysMonth == d.workDaysMonth && s.productiveHoursDay == d.productiveHoursDay
        },
        Tema("Quién trabaja contigo", "Si tienes manicuristas, la comisión cambia la ganancia de cada servicio.", "EQUIPO", "equipo") { c ->
            c.repo.staff.list().isEmpty()
        },
        Tema("Tus clientas de hoy", "Con tus clientas puedo seguir a las que se atrasan y medir la retención.", "CLIENTAS", "clientas") { c ->
            c.repo.clients.list().isEmpty()
        },
        Tema("Lo que tienes en inventario", "Para avisarte qué comprar antes de que se acabe, sin comprar de más.", "INVENTARIO", "inventario") { c ->
            c.repo.products.list().all { it.stock <= 0.0 }
        },
        Tema("Lo que ya compraste para montar el salón", "Así sé cuánto falta de la inversión y cuándo la recuperas.", "FINANZAS", "inversion") { c ->
            c.repo.investment.list().none { it.purchased || it.alreadyHave }
        },
        Tema("El WhatsApp e Instagram del negocio", "Salen en los anuncios y en los mensajes a clientas.", "MARKETING", "estudio") { c ->
            c.ia.contacto.first().let { (tel, ig) -> tel.isBlank() && ig.isBlank() }
        }
    )

    fun tema(titulo: String) = temas.firstOrNull { it.titulo == titulo }

    /**
     * Abre los temas que faltan (sin repetir los que ya se cerraron) y cierra solos los que los datos ya responden.
     * Se llama al arrancar, al entrar al panel y antes de que el gerente hable.
     */
    suspend fun revisar(c: AppContainer) {
        val notas = c.repo.notas.listDeTipo(TIPO).associateBy { it.texto }
        for (t in temas) {
            val n = notas[t.titulo]
            val falta = runCatching { t.falta(c) }.getOrDefault(false)
            when {
                n == null && falta -> c.repo.notas.upsert(NotaGerente(tipo = TIPO, area = t.area, texto = t.titulo))
                n != null && n.vigente && !falta -> c.repo.notas.upsert(n.copy(vigente = false))
            }
        }
    }

    /** El gerente (o la dueña) agrega algo que no está claro. */
    suspend fun agregar(c: AppContainer, titulo: String, area: String = "GENERAL"): Long {
        val t = titulo.trim().trimEnd('.', '?').take(90)
        c.repo.notas.listDeTipo(TIPO).firstOrNull { it.texto.equals(t, true) }?.let {
            if (!it.vigente) c.repo.notas.upsert(it.copy(vigente = true))
            return it.id
        }
        return c.repo.notas.upsert(NotaGerente(tipo = TIPO, area = area, texto = t))
    }

    /** Cierra un tema y guarda en la bitácora lo que quedó claro. */
    suspend fun cerrar(c: AppContainer, id: Long, loQueQuedo: String): String {
        val n = c.repo.notas.get(id)?.takeIf { it.tipo == TIPO } ?: return "No existe el tema #$id."
        c.repo.notas.upsert(n.copy(vigente = false))
        if (loQueQuedo.isNotBlank()) c.repo.notas.upsert(NotaGerente(tipo = "APRENDIZAJE", area = n.area, texto = "${n.texto}: ${loQueQuedo.trim()}"))
        if (n.texto == temas.first().titulo && c.settings.etapa.first().isBlank()) c.settings.setEtapa(loQueQuedo.trim().take(120))
        val quedan = c.repo.notas.listDeTipo(TIPO).count { it.vigente }
        return "Tema cerrado. Quedan $quedan por aclarar."
    }

    suspend fun abiertos(c: AppContainer): List<NotaGerente> = c.repo.notas.listDeTipo(TIPO).filter { it.vigente }
}
