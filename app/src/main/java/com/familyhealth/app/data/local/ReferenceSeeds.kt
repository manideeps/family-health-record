package com.familyhealth.app.data.local

import com.familyhealth.app.domain.model.*

internal object ReferenceSeeds {
    fun labCatalog(): List<LabTestEntity> {
        fun number(code: String, name: String, category: String, unit: String? = null, aliases: List<UnitConversion> = emptyList(), days: Int = 1, fasting: Boolean = false) =
            LabTest(code, displayName = name, category = category, canonicalUnit = unit, alternateUnits = aliases, defaultTurnaroundDays = days, fastingRequired = fasting).entity()
        fun text(code: String, name: String, category: String) = LabTest(code, displayName = name, category = category, valueType = LabValueType.TEXT, chartable = false).entity()
        fun panel(code: String, name: String, members: List<String>, days: Int = 1, fasting: Boolean = false) =
            LabTest(code, displayName = name, category = "Panel", valueType = LabValueType.TEXT, isPanel = true, panelMembers = members, defaultTurnaroundDays = days, fastingRequired = fasting, chartable = false).entity()

        val tests = listOf(
            number("HB", "Haemoglobin", "Haematology", "g/dL", listOf(UnitConversion("g/L", 0.1))),
            number("RBC", "Red blood cell count", "Haematology", "10^6/uL"),
            number("WBC", "Total leucocyte count", "Haematology", "×10³/µL", listOf(UnitConversion("/µL", 0.001), UnitConversion("×10⁹/L", 1.0))),
            number("PLT", "Platelet count", "Haematology", "×10³/µL", listOf(UnitConversion("lakh/µL", 100.0), UnitConversion("×10⁹/L", 1.0))),
            number("NEUT", "Neutrophils", "Haematology", "%"), number("LYMPH", "Lymphocytes", "Haematology", "%"),
            number("ESR", "ESR", "Inflammation", "mm/hr"),
            number("CRP", "C-reactive protein", "Inflammation", "mg/L", listOf(UnitConversion("mg/dL", 10.0))),
            number("RF", "Rheumatoid factor", "Immunology", "IU/mL"), number("ACCP", "Anti-CCP", "Immunology", "U/mL", days = 3),
            number("BILT", "Bilirubin total", "Liver", "mg/dL", listOf(UnitConversion("µmol/L", 0.0585))), number("BILI_DIRECT", "Bilirubin direct", "Liver", "mg/dL"),
            number("ALT", "ALT / SGPT", "Liver", "U/L"), number("AST", "AST / SGOT", "Liver", "U/L"),
            number("ALP", "Alkaline phosphatase", "Liver", "U/L"), number("ALB", "Albumin", "Liver", "g/dL", listOf(UnitConversion("g/L", 0.1))), number("TOTAL_PROTEIN", "Total protein", "Liver", "g/dL"),
            number("UREA", "Urea", "Kidney", "mg/dL", listOf(UnitConversion("mmol/L", 6.006))), number("CREA", "Creatinine", "Kidney", "mg/dL", listOf(UnitConversion("µmol/L", 0.0113))),
            number("UA", "Uric acid", "Kidney", "mg/dL", listOf(UnitConversion("µmol/L", 0.0168))), number("EGFR", "eGFR", "Kidney", "mL/min/1.73m2"),
            number("NA", "Sodium", "Electrolytes", "mmol/L"), number("K", "Potassium", "Electrolytes", "mmol/L"),
            number("GLUF", "Glucose fasting", "Metabolic", "mg/dL", listOf(UnitConversion("mmol/L", 18.0)), fasting = true), number("GLUCOSE_PP", "Post-prandial glucose", "Metabolic", "mg/dL"),
            number("HBA1C", "HbA1c", "Metabolic", "%", listOf(UnitConversion("mmol/mol", 1.0 / 10.929, 2.15))), number("CHOL_TOTAL", "Total cholesterol", "Lipids", "mg/dL", fasting = true),
            number("LDL", "LDL cholesterol", "Lipids", "mg/dL", fasting = true), number("HDL", "HDL cholesterol", "Lipids", "mg/dL", fasting = true),
            number("TRIG", "Triglycerides", "Lipids", "mg/dL", fasting = true),
            number("TSH", "TSH", "Thyroid", "µIU/mL", listOf(UnitConversion("mIU/L", 1.0))), number("T3", "T3", "Thyroid", "ng/dL"), number("T4", "T4", "Thyroid", "ug/dL"),
            number("VITD", "Vitamin D (25-OH)", "Vitamins", "ng/mL", listOf(UnitConversion("nmol/L", 0.4))), number("B12", "Vitamin B12", "Vitamins", "pg/mL", listOf(UnitConversion("pmol/L", 1.355))),
            number("FERRITIN", "Ferritin", "Iron", "ng/mL"), number("IRON", "Iron", "Iron", "ug/dL"), number("CALCIUM", "Calcium", "Minerals", "mg/dL"),
            text("URINE_ROUTINE", "Urine routine", "Urine"), text("HLA_B27", "HLA-B27", "Immunology"),
        )
        return tests + listOf(
            panel("CBC", "Complete blood count", listOf("HB", "RBC", "WBC", "PLT", "NEUT", "LYMPH")),
            panel("LFT", "Liver function tests", listOf("BILT", "BILI_DIRECT", "ALT", "AST", "ALP", "ALB", "TOTAL_PROTEIN"), days = 2),
            panel("RFT", "Renal function tests", listOf("UREA", "CREA", "UA", "EGFR", "NA", "K")),
            panel("LIPID", "Lipid profile", listOf("CHOL_TOTAL", "LDL", "HDL", "TRIG"), fasting = true),
            panel("THYROID", "Thyroid profile", listOf("TSH", "T3", "T4")),
            panel("RA_PROFILE", "RA profile", listOf("ESR", "CRP", "RF", "ACCP"), days = 3),
        )
    }
}
