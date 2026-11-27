package com.thecode007.turboxpress.dto

import com.fasterxml.jackson.annotation.JsonProperty
import com.thecode007.turboxpress.entity.Restaurant
import java.math.BigDecimal

data class RestaurantResponse(
    val id: Long,
    val name: String,
    val logoUrl: String?,
    val latitude: Double,
    val longitude: Double,
    val locationDescription: String?,
    val owner: OwnerResponse,
    val monthlySubFee: Double,
    val commissionRate: Double,
    val balance: BigDecimal = BigDecimal.ZERO,
    @get:JsonProperty("isActive")
    val isActive: Boolean = true,
    val nextBillingDate: java.time.LocalDate? = null,
    val territoryId: Long? = null,
    val territoryName: String? = null,
    val categories: List<RestaurantCategoryResponse> = emptyList(),
    val items: List<RestaurantItemResponse> = emptyList()
) {
    companion object {
        fun from(restaurant: Restaurant): RestaurantResponse {
            return RestaurantResponse(
                id = restaurant.id,
                name = restaurant.name,
                logoUrl = restaurant.logoUrl,
                latitude = restaurant.location.y,
                longitude = restaurant.location.x,
                locationDescription = restaurant.locationDescription,
                owner = OwnerResponse.from(restaurant.owner),
                monthlySubFee = restaurant.monthlySubFee,
                commissionRate = restaurant.commissionRate,
                balance = restaurant.balance,
                isActive = restaurant.isActive,
                nextBillingDate = restaurant.nextBillingDate,
                territoryId = restaurant.territory?.id,
                territoryName = restaurant.territory?.name,
                categories = restaurant.categories.map { RestaurantCategoryResponse.from(it) },
                items = restaurant.items.map { RestaurantItemResponse.from(it) }
            )
        }
    }
}
