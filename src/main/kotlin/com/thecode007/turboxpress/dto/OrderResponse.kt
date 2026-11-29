package com.thecode007.turboxpress.dto

import com.thecode007.turboxpress.entity.OrderStatus
import java.time.Instant

data class OrderResponse(
    val id: Long,
    val orderType: String = "FOOD_DELIVERY",
    val restaurantId: Long?,
    val restaurantName: String,
    val territoryId: Long? = null,
    val territoryName: String? = null,
    val driverPhoneNumber: String?,
    val driverFullName: String?,
    val driverId: String?,
    val pendingDriverPhoneNumber: String? = null,
    val pendingDriverByAdmin: Boolean = false,
    val status: OrderStatus,
    val deliveryStatus: com.thecode007.turboxpress.entity.DeliveryStatus,
    val driverArrivedAtRestaurantAt: Instant?,
    val totalAmount: Double,
    val items: List<OrderItemResponse>,
    val customDescription: String? = null,
    val customItemsCost: Double? = null,
    // Customer info (denormalised from the customers table for easy reading)
    val customerId: Long,
    val customerName: String?,
    val customerPhone: String,
    val deliveryZoneId: Long?,
    val deliveryZoneName: String?,
    val deliveryZonePolygon: List<RoutePointDto>? = null,
    val latitude: Double?,
    val longitude: Double?,
    val detailedAddress: String?,
    val locationMethod: String,
    // Geo helpers for the driver map
    val restaurantLat: Double?,
    val restaurantLng: Double?,
    val driverLat: Double?,
    val driverLng: Double?,
    val routeDistanceKm: Double?,
    val deliveryFee: Double,
    val createdAt: Instant,
    val acceptedAt: Instant? = null,
    val readyAt: Instant? = null,
    val pickedUpAt: Instant? = null,
    val deliveredAt: Instant? = null,
    val pickupPhotoUrl: String? = null,
    // ROOM_SERVICE / TAXI
    val sourceName: String? = null,
    val destinationName: String? = null
)
