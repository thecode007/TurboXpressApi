package com.thecode007.turboxpress.entity

import jakarta.persistence.*
import org.locationtech.jts.geom.Polygon

@Entity
@Table(name = "delivery_zones")
class DeliveryZone(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0,

    @Column(nullable = false, unique = true)
    var name: String,

    @Column(name = "name_ar")
    var nameAr: String? = null,

    @Column(nullable = false)
    var isActive: Boolean = true,

    @Column(columnDefinition = "geometry(Polygon, 4326)", nullable = false)
    var polygon: Polygon
) {
    /**
     * Returns the localized zone name for [language] ("ar" -> Arabic with English fallback, otherwise English).
     */
    fun localizedName(language: String?): String {
        val normalized = language?.trim()?.lowercase() ?: "en"
        return if (normalized.startsWith("ar")) {
            nameAr?.takeIf { it.isNotBlank() } ?: name
        } else {
            name
        }
    }
}
