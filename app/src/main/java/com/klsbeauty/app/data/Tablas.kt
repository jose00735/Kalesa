package com.klsbeauty.app.data

import com.klsbeauty.app.data.db.*

/**
 * Las 14 tablas que entran al historial: cómo se llaman en pantalla, qué campos se muestran
 * y cuándo se exige una nota (o la foto de la factura) para guardar un cambio.
 */
object Tablas {

    val servicios = Tabla(
        "servicios", "Servicios", ServiceEntity::class.java,
        campos(
            "name" to t("Nombre"), "code" to t("Código"), "category" to t("Categoría"),
            "price" to dinero("Precio Kalesa"), "supplyCost" to dinero("Costo de materiales"),
            "durationMin" to t("Duración (min)"), "rangeMin" to dinero("Precio mínimo del mercado"),
            "rangeMax" to dinero("Precio máximo del mercado"), "rebuyDays" to t("Vuelve cada (días)"),
            "active" to bool("Activo"), "notes" to t("Notas"), "id" to oculto
        ),
        id = { it.id },
        titulo = { e, _ -> "Servicio · ${e.name}" },
        leer = { r, id -> r.services.get(id) },
        escribir = { r, e -> r.services.upsert(e) },
        eliminar = { r, e -> r.services.delete(e) },
        obligatorio = { a, c ->
            a == Accion.BORRAR || (a == Accion.EDITAR && c.any { it in setOf("price", "supplyCost", "active") })
        }
    )

    val clientas = Tabla(
        "clientes", "Clientas", ClientEntity::class.java,
        campos(
            "name" to t("Nombre"), "phone" to t("WhatsApp"), "source" to t("Cómo nos conoció"),
            "favoriteLine" to t("Línea favorita"), "nailShape" to t("Forma"), "nailLength" to t("Largo"),
            "colors" to t("Colores"), "style" to t("Estilo"), "birthday" to t("Cumpleaños"),
            "drink" to t("Bebida"), "attentionPref" to t("Atención"), "careNotes" to t("Cuidados"),
            "dataConsent" to bool("Autoriza datos"), "firstVisitDay" to fecha("Primera visita"),
            "createdAt" to oculto, "id" to oculto
        ),
        id = { it.id },
        titulo = { e, _ -> "Clienta · ${e.name}" },
        leer = { r, id -> r.clients.get(id) },
        escribir = { r, e -> r.clients.upsert(e) },
        eliminar = { r, e -> r.clients.delete(e) }
    )

    val ventas = Tabla(
        "visitas", "Ventas", VisitEntity::class.java,
        campos(
            "serviceId" to Campo("Servicio", TipoCampo.SERVICIO),
            "clientId" to Campo("Clienta", TipoCampo.CLIENTA),
            "day" to fecha("Fecha"), "price" to dinero("Precio cobrado"), "tip" to dinero("Propina"),
            "rating" to t("Calificación"), "staffId" to Campo("Atendió", TipoCampo.PERSONA),
            "notes" to t("Notas"), "membresiaId" to t("Membresía usada"), "id" to oculto
        ),
        id = { it.id },
        titulo = { e, n -> "Venta · ${n.servicio(e.serviceId)} · ${n.clienta(e.clientId)}" },
        leer = { r, id -> r.visits.get(id) },
        escribir = { r, e -> r.visits.upsert(e) },
        eliminar = { r, e -> r.visits.delete(e) },
        obligatorio = { a, _ -> a == Accion.BORRAR || a == Accion.EDITAR }
    )

    val citas = Tabla(
        "citas", "Agenda", AppointmentEntity::class.java,
        campos(
            "clientName" to t("Clienta"), "serviceId" to Campo("Servicio", TipoCampo.SERVICIO),
            "startMillis" to Campo("Fecha y hora", TipoCampo.FECHA_HORA),
            "durationMin" to t("Duración (min)"), "status" to t("Estado"), "notes" to t("Notas"),
            "clientId" to oculto, "id" to oculto
        ),
        id = { it.id },
        titulo = { e, n ->
            val nombre = e.clientName.ifBlank { n.clienta(e.clientId) }
            "Cita · $nombre · ${horaFmt.format(java.util.Date(e.startMillis))}"
        },
        leer = { r, id -> r.appointments.get(id) },
        escribir = { r, e -> r.appointments.upsert(e) },
        eliminar = { r, e -> r.appointments.delete(e) }
    )

    val inventario = Tabla(
        "inventario", "Inventario", ProductEntity::class.java,
        campos(
            "name" to t("Producto"), "code" to t("Código"), "category" to t("Categoría"),
            "stock" to Campo("Stock", TipoCampo.DECIMAL), "minStock" to Campo("Stock mínimo", TipoCampo.DECIMAL),
            "unitCost" to dinero("Costo por unidad"), "presentation" to t("Presentación"),
            "unit" to t("Unidad"), "yieldServices" to t("Rinde servicios"), "supplier" to t("Proveedor"),
            "purchaseDay" to fecha("Fecha de compra"), "expiryDay" to fecha("Vence"),
            "notes" to t("Notas"), "id" to oculto
        ),
        id = { it.id },
        titulo = { e, _ -> "Producto · ${e.name}" },
        leer = { r, id -> r.products.get(id) },
        escribir = { r, e -> r.products.upsert(e) },
        eliminar = { r, e -> r.products.delete(e) },
        obligatorio = { a, c ->
            a == Accion.CREAR || a == Accion.BORRAR ||
                (a == Accion.EDITAR && c.any { it in setOf("stock", "unitCost") })
        },
        factura = true
    )

    val gastosFijos = Tabla(
        "gastos_fijos", "Gastos fijos", FixedCostEntity::class.java,
        campos(
            "concept" to t("Concepto"), "monthly" to dinero("Valor mensual"),
            "type" to t("Tipo"), "notes" to t("Nota"), "id" to oculto
        ),
        id = { it.id },
        titulo = { e, _ -> "Gasto fijo · ${e.concept}" },
        leer = { r, id -> r.fixedCosts.get(id) },
        escribir = { r, e -> r.fixedCosts.upsert(e) },
        eliminar = { r, e -> r.fixedCosts.delete(e) },
        obligatorio = { _, _ -> true },
        factura = true
    )

    val gastos = Tabla(
        "gastos", "Otros gastos", ExpenseEntity::class.java,
        campos(
            "concept" to t("Concepto"), "amount" to dinero("Valor"), "day" to fecha("Fecha"),
            "category" to t("Categoría"), "id" to oculto
        ),
        id = { it.id },
        titulo = { e, _ -> "Gasto · ${e.concept}" },
        leer = { r, id -> r.expenses.get(id) },
        escribir = { r, e -> r.expenses.upsert(e) },
        eliminar = { r, e -> r.expenses.delete(e) },
        obligatorio = { _, _ -> true },
        factura = true
    )

    val inversion = Tabla(
        "inversion", "Inversión", InvestmentEntity::class.java,
        campos(
            "item" to t("Artículo"), "phase" to t("Fase"), "category" to t("Categoría"),
            "quantity" to t("Cantidad"), "unitCost" to dinero("Costo unitario"),
            "alreadyHave" to bool("Ya lo tengo"), "purchased" to bool("Comprado"),
            "priority" to t("Prioridad"), "notes" to t("Nota"), "id" to oculto
        ),
        id = { it.id },
        titulo = { e, _ -> "Inversión · ${e.item}" },
        leer = { r, id -> r.investment.get(id) },
        escribir = { r, e -> r.investment.upsert(e) },
        eliminar = { r, e -> r.investment.delete(e) },
        obligatorio = { a, c -> a == Accion.BORRAR || (a == Accion.EDITAR && "unitCost" in c) },
        factura = true
    )

    val ruta = Tabla(
        "checklist", "Ruta", ChecklistItemEntity::class.java,
        campos(
            "text" to t("Tarea"), "stage" to t("Etapa"), "done" to bool("Hecha"),
            "sortOrder" to oculto, "id" to oculto
        ),
        id = { it.id },
        titulo = { e, _ -> "Ruta · Etapa ${e.stage} · ${e.text.take(40)}" },
        leer = { r, id -> r.checklist.get(id) },
        escribir = { r, e -> r.checklist.upsert(e) },
        eliminar = { r, e -> r.checklist.delete(e) }
    )

    val precios = Tabla(
        "precios_mercado", "Mercado", MarketPriceEntity::class.java,
        campos(
            "observed" to t("Servicio observado"), "price" to dinero("Precio"),
            "serviceId" to Campo("Servicio Kalesa", TipoCampo.SERVICIO), "source" to t("Fuente"),
            "city" to t("Ciudad"), "date" to t("Fecha"), "id" to oculto
        ),
        id = { it.id },
        titulo = { e, _ -> "Precio observado · ${e.observed}" },
        leer = { r, id -> r.market.getPrice(id) },
        escribir = { r, e -> r.market.upsertPrice(e) },
        eliminar = { r, e -> r.market.deletePrice(e) }
    )

    val sueldos = Tabla(
        "mano_de_obra", "Mercado", LaborRefEntity::class.java,
        campos(
            "role" to t("Cargo"), "mode" to t("Modalidad"), "payMin" to dinero("Pago mínimo"),
            "payMax" to dinero("Pago máximo"), "city" to t("Ciudad"), "year" to t("Año"),
            "source" to t("Fuente"), "id" to oculto
        ),
        id = { it.id },
        titulo = { e, _ -> "Sueldo de referencia · ${e.role}" },
        leer = { r, id -> r.market.getLabor(id) },
        escribir = { r, e -> r.market.upsertLabor(e) },
        eliminar = { r, e -> r.market.deleteLabor(e) }
    )

    val equipo = Tabla(
        "equipo", "Equipo", StaffEntity::class.java,
        campos(
            "name" to t("Nombre"), "model" to t("Modelo de pago"), "commissionPct" to t("Comisión (%)"),
            "baseSalary" to dinero("Salario base"), "chairRentWeekly" to dinero("Arriendo semanal"),
            "active" to bool("Activa"), "phone" to t("Teléfono"), "startDay" to fecha("Inicio"),
            "notes" to t("Notas"), "id" to oculto
        ),
        id = { it.id },
        titulo = { e, _ -> "Equipo · ${e.name}" },
        leer = { r, id -> r.staff.get(id) },
        escribir = { r, e -> r.staff.upsert(e) },
        eliminar = { r, e -> r.staff.delete(e) },
        obligatorio = { a, c ->
            a == Accion.BORRAR ||
                (a == Accion.EDITAR && c.any { it in setOf("model", "commissionPct", "baseSalary", "chairRentWeekly") })
        }
    )

    val fotos = Tabla(
        "fotos", "Clientas", PhotoEntity::class.java,
        campos(
            "clientId" to Campo("Clienta", TipoCampo.CLIENTA), "caption" to t("Descripción"),
            "path" to oculto, "takenAt" to oculto, "id" to oculto
        ),
        id = { it.id },
        titulo = { e, n -> "Foto de trabajo · ${n.clienta(e.clientId)}" },
        leer = { r, id -> r.photos.get(id) },
        escribir = { r, e -> r.photos.upsert(e) },
        eliminar = { r, e -> r.photos.delete(e) }
    )

    val ajustes = Tabla(
        "ajustes", "Datos del negocio", BusinessSettings::class.java,
        campos(
            "businessName" to t("Nombre"), "city" to t("Ciudad"), "capital" to dinero("Capital inicial"),
            "profitGoal" to dinero("Meta de utilidad"), "variableCostPct" to t("Costos variables (%)"),
            "smmlv" to dinero("Salario mínimo"), "transportAid" to dinero("Auxilio de transporte"),
            "commissionPct" to t("Comisión por defecto (%)"), "workDaysMonth" to t("Días de trabajo"),
            "productiveHoursDay" to t("Horas productivas"), "people" to t("Personas"),
            "defaultFrequencyDays" to t("Frecuencia típica (días)"),
            "lostAfterDays" to t("Clienta perdida después de (días)"),
            "retentionMonths" to t("Meses de retención"),
            "expiryAlertDays" to t("Alerta de vencimiento (días)")
        ),
        id = { 1L },
        titulo = { _, _ -> "Datos del negocio" },
        leer = { r, _ -> r.settings.current() },
        escribir = { r, e -> r.settings.save(e); 1L },
        eliminar = { _, _ -> },
        obligatorio = { _, _ -> true }
    )

    val planes = Tabla(
        "planes", "Membresías", PlanEntity::class.java,
        campos(
            "nombre" to t("Plan"), "precio" to dinero("Precio por periodo"), "vigenciaDias" to t("Días por periodo"),
            "beneficio" to t("Beneficio"), "activo" to bool("Se vende"), "creado" to oculto, "id" to oculto
        ),
        id = { it.id },
        titulo = { e, _ -> "Plan · ${e.nombre}" },
        leer = { r, id -> r.planes.get(id) },
        escribir = { r, e -> r.planes.upsert(e) },
        eliminar = { r, e -> r.planes.delete(e) },
        obligatorio = { a, c -> a == Accion.BORRAR || (a == Accion.EDITAR && "precio" in c) }
    )

    val planItems = Tabla(
        "plan_items", "Membresías", PlanItemEntity::class.java,
        campos("serviceId" to Campo("Servicio", TipoCampo.SERVICIO), "cantidad" to t("Veces por periodo"), "planId" to oculto, "id" to oculto),
        id = { it.id },
        titulo = { e, n -> "Plan incluye · ${n.servicio(e.serviceId)}" },
        leer = { r, id -> r.planes.item(id) },
        escribir = { r, e -> r.planes.upsertItem(e) },
        eliminar = { r, e -> r.planes.deleteItem(e) },
        obligatorio = { _, _ -> false }
    )

    val membresias = Tabla(
        "membresias", "Membresías", MembresiaEntity::class.java,
        campos(
            "clientId" to Campo("Clienta", TipoCampo.CLIENTA), "estado" to t("Estado"), "inicio" to fecha("Inscrita desde"),
            "periodoInicio" to fecha("Periodo desde"), "vence" to fecha("Vence"), "notas" to t("Notas"), "planId" to oculto, "id" to oculto
        ),
        id = { it.id },
        titulo = { e, n -> "Membresía · ${n.clienta(e.clientId)}" },
        leer = { r, id -> r.membresias.get(id) },
        escribir = { r, e -> r.membresias.upsert(e) },
        eliminar = { r, e -> r.membresias.delete(e) }
    )

    val pagosMembresia = Tabla(
        "membresia_pagos", "Membresías", MembresiaPagoEntity::class.java,
        campos("day" to fecha("Fecha"), "monto" to dinero("Monto"), "desde" to fecha("Paga desde"), "hasta" to fecha("Hasta"), "nota" to t("Nota"), "membresiaId" to oculto, "id" to oculto),
        id = { it.id },
        titulo = { e, _ -> "Cobro de membresía · ${com.klsbeauty.app.domain.Fmt.money(e.monto)}" },
        leer = { r, id -> r.membresias.pago(id) },
        escribir = { r, e -> r.membresias.upsertPago(e) },
        eliminar = { r, e -> r.membresias.deletePago(e) },
        obligatorio = { a, _ -> a == Accion.BORRAR || a == Accion.EDITAR }
    )

    val todas: List<Tabla<*>> = listOf(
        servicios, clientas, ventas, citas, inventario, gastosFijos, gastos,
        inversion, ruta, precios, sueldos, equipo, fotos, ajustes,
        planes, planItems, membresias, pagosMembresia
    )

    private val porClave: Map<String, Tabla<*>> = todas.associateBy { it.clave }

    @Suppress("UNCHECKED_CAST")
    fun de(clave: String): Tabla<Any>? = porClave[clave] as Tabla<Any>?

    val areas: List<String> = todas.map { it.area }.distinct()
}
