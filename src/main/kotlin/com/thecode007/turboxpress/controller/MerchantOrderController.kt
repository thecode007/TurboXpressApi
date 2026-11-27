package com.thecode007.turboxpress.controller

import com.thecode007.turboxpress.dto.BaseResponse
import com.thecode007.turboxpress.dto.OrderResponse
import com.thecode007.turboxpress.security.decorator.PermissionDecorator
import com.thecode007.turboxpress.service.OrderService
import com.thecode007.turboxpress.service.RestaurantService
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/merchant/orders")
class MerchantOrderController(
    private val orderService: OrderService,
    private val restaurantService: RestaurantService
) {
    @GetMapping
    fun getMyOrders(
        @AuthenticationPrincipal principal: PermissionDecorator,
        @RequestParam(required = false) tzOffsetMinutes: Int? = null,
        @RequestParam(required = false, defaultValue = "false") all: Boolean = false
    ): ResponseEntity<BaseResponse<List<OrderResponse>>> {
        val restaurant = restaurantService.getRestaurantByOwner(principal.username)
        val orders = if (all) {
            orderService.getOrdersForRestaurant(restaurant.id)
        } else {
            orderService.getLiveOrdersForRestaurant(restaurant.id, tzOffsetMinutes)
        }
        return ResponseEntity.ok(BaseResponse.success("Orders retrieved successfully", orders))
    }
}

