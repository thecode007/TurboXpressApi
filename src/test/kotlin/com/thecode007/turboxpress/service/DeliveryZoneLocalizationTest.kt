package com.thecode007.turboxpress.service

import com.thecode007.turboxpress.dto.DeliveryZoneResponse
import com.thecode007.turboxpress.entity.DeliveryZone
import com.thecode007.turboxpress.entity.User
import com.thecode007.turboxpress.security.LanguageResolver
import com.thecode007.turboxpress.security.UserPrincipal
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.locationtech.jts.geom.Coordinate
import org.locationtech.jts.geom.GeometryFactory
import org.locationtech.jts.geom.PrecisionModel
import org.springframework.context.i18n.LocaleContextHolder
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import java.util.Locale

class DeliveryZoneLocalizationTest {

    private val geometryFactory = GeometryFactory(PrecisionModel(), 4326)

    private fun samplePolygon() = geometryFactory.createPolygon(
        arrayOf(
            Coordinate(31.2, 30.0),
            Coordinate(31.3, 30.0),
            Coordinate(31.3, 30.1),
            Coordinate(31.2, 30.1),
            Coordinate(31.2, 30.0)
        )
    )

    @AfterEach
    fun cleanup() {
        SecurityContextHolder.clearContext()
        LocaleContextHolder.resetLocaleContext()
    }

    @Test
    fun `localizedName returns Arabic when language is ar and English when en`() {
        val zone = DeliveryZone(
            id = 1L,
            name = "Maadi",
            nameAr = "المعادي",
            polygon = samplePolygon()
        )

        assertEquals("المعادي", zone.localizedName("ar"))
        assertEquals("المعادي", zone.localizedName("ar-EG"))
        assertEquals("المعادي", zone.localizedName("AR"))
        assertEquals("Maadi", zone.localizedName("en"))
        assertEquals("Maadi", zone.localizedName("en-US"))
        assertEquals("Maadi", zone.localizedName(null))
    }

    @Test
    fun `localizedName falls back to English when Arabic name is null or blank`() {
        val zoneNullAr = DeliveryZone(id = 1L, name = "Zamalek", nameAr = null, polygon = samplePolygon())
        val zoneBlankAr = DeliveryZone(id = 2L, name = "Dokki", nameAr = "   ", polygon = samplePolygon())

        assertEquals("Zamalek", zoneNullAr.localizedName("ar"))
        assertEquals("Dokki", zoneBlankAr.localizedName("ar"))
    }

    @Test
    fun `DeliveryZoneResponse localizes name while exposing nameEn and nameAr`() {
        val zone = DeliveryZone(
            id = 5L,
            name = "Nasr City",
            nameAr = "مدينة نصر",
            polygon = samplePolygon()
        )

        val arResponse = DeliveryZoneResponse.from(zone, "ar")
        assertEquals("مدينة نصر", arResponse.name)
        assertEquals("Nasr City", arResponse.nameEn)
        assertEquals("مدينة نصر", arResponse.nameAr)

        val enResponse = DeliveryZoneResponse.from(zone, "en")
        assertEquals("Nasr City", enResponse.name)
        assertEquals("Nasr City", enResponse.nameEn)
        assertEquals("مدينة نصر", enResponse.nameAr)
    }

    @Test
    fun `LanguageResolver uses authenticated user preferredLanguage`() {
        val user = User(
            fullName = "Test User",
            phoneNumber = "+201000000000",
            preferredLanguage = "ar"
        )
        val principal = UserPrincipal.create(user)
        SecurityContextHolder.getContext().authentication =
            UsernamePasswordAuthenticationToken(principal, null, principal.authorities)

        assertEquals("ar", LanguageResolver.resolveCurrentLanguage())
        assertEquals("en", LanguageResolver.resolveCurrentLanguage("en"))
    }

    @Test
    fun `LanguageResolver falls back to LocaleContextHolder when unauthenticated`() {
        LocaleContextHolder.setLocale(Locale.forLanguageTag("ar"))
        assertEquals("ar", LanguageResolver.resolveCurrentLanguage())

        LocaleContextHolder.setLocale(Locale.ENGLISH)
        assertEquals("en", LanguageResolver.resolveCurrentLanguage())
    }
}
