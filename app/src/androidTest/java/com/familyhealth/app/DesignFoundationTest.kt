package com.familyhealth.app

import androidx.core.content.res.ResourcesCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.familyhealth.app.ui.design.Formatters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

/** DESIGN-V3 slice 0 checks that need real Android resources. */
@RunWith(AndroidJUnit4::class)
class DesignFoundationTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test fun bundledPlexSansLoads() {
        assertNotNull(ResourcesCompat.getFont(context, R.font.ibm_plex_sans))
    }

    @Test fun quantitiesUsePluralResources() {
        val resources = context.resources
        assertEquals("1\u00A0tablet", Formatters.quantity(resources, 1.0, "tablet"))
        assertEquals("5\u00A0tablets", Formatters.quantity(resources, 5.0, "Tablets"))
        assertEquals("0.5\u00A0tablets", Formatters.quantity(resources, 0.5, "tablet"))
        assertEquals("1\u00A0drop", Formatters.quantity(resources, 1.0, "drops"))
        assertEquals("2.5\u00A0ml", Formatters.quantity(resources, 2.5, "ml"))
    }
}
