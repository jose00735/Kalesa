package com.klsbeauty.app.report

import com.klsbeauty.app.data.BusinessSettings
import com.klsbeauty.app.data.db.*

/** Datos base de los informes. */
data class ReportData(
    val s: BusinessSettings,
    val services: List<ServiceEntity>,
    val visits: List<VisitEntity>,
    val clients: List<ClientEntity>,
    val fixed: List<FixedCostEntity>,
    val expenses: List<ExpenseEntity>,
    val products: List<ProductEntity>,
    val checklist: List<ChecklistItemEntity>,
    val activeStaff: Int
)
