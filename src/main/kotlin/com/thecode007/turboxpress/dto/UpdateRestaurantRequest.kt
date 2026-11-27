package com.thecode007.turboxpress.dto

import com.fasterxml.jackson.annotation.JsonProperty
import java.math.BigDecimal

data class UpdateRestaurantRequest(
    val name: String? = null,
    val logoUrl: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val ownerPhoneNumber: String? = null,
    val monthlySubFee: Double? = null,
    val commissionRate: Double? = null,
    @field:JsonProperty("isActive")
    val isActive: Boolean? = null
)
