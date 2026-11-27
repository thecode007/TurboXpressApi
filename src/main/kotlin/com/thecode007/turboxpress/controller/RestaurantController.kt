package com.thecode007.turboxpress.controller

import com.thecode007.turboxpress.dto.*
import com.thecode007.turboxpress.service.RestaurantItemService
import com.thecode007.turboxpress.service.RestaurantService
import jakarta.validation.Valid
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/api/restaurants")
class RestaurantController(
    private val restaurantService: RestaurantService,
    private val restaurantItemService: RestaurantItemService
) {

    @GetMapping
    fun getAllRestaurants(
        @org.springframework.security.core.annotation.AuthenticationPrincipal principal: com.thecode007.turboxpress.security.decorator.PermissionDecorator?
    ): ResponseEntity<BaseResponse<List<RestaurantResponse>>> {
        val allRestaurants = restaurantService.getAllRestaurants()
        val isStaff = principal != null && principal.getRoleNames().any { it in setOf("ADMIN", "SUPPORT", "MANAGER") }
        val adminTerritoryId = if (isStaff) {
            principal?.getTerritoryId()
        } else {
            null
        }
        val territoryFiltered = if (adminTerritoryId != null) {
            allRestaurants.filter { it.territoryId == adminTerritoryId }
        } else {
            allRestaurants
        }
        val restaurants = if (!isStaff && principal?.getRoleNames()?.contains("CUSTOMER") == true) {
            territoryFiltered.filter { it.isActive }
        } else {
            territoryFiltered
        }
        return ResponseEntity.ok(BaseResponse.success("Restaurants retrieved successfully", restaurants))
    }

    @GetMapping("/{id}")
    fun getRestaurantById(@PathVariable id: Long): ResponseEntity<BaseResponse<RestaurantResponse>> {
        val restaurant = restaurantService.getRestaurantById(id)
            return ResponseEntity.ok(BaseResponse.success("Restaurant retrieved successfully", restaurant))
    }

    @GetMapping("/my")
    fun getMyRestaurant(@org.springframework.security.core.annotation.AuthenticationPrincipal principal: com.thecode007.turboxpress.security.decorator.PermissionDecorator): ResponseEntity<BaseResponse<RestaurantResponse>> {
        val restaurant = restaurantService.getRestaurantByOwner(principal.username)
        return ResponseEntity.ok(BaseResponse.success("Restaurant retrieved successfully", restaurant))
    }

    @GetMapping("/my/availability")
    fun getMyRestaurantAvailability(
        @org.springframework.security.core.annotation.AuthenticationPrincipal principal: com.thecode007.turboxpress.security.decorator.PermissionDecorator
    ): ResponseEntity<BaseResponse<Boolean>> {
        val isAvailable = restaurantService.getAvailabilityByOwner(principal.username)
        return ResponseEntity.ok(BaseResponse.success("Restaurant availability retrieved successfully", isAvailable))
    }

    @PatchMapping("/my/availability")
    fun updateMyRestaurantAvailability(
        @org.springframework.security.core.annotation.AuthenticationPrincipal principal: com.thecode007.turboxpress.security.decorator.PermissionDecorator,
        @RequestParam isAvailable: Boolean
    ): ResponseEntity<BaseResponse<RestaurantResponse>> {
        val updated = restaurantService.updateAvailabilityByOwner(principal.username, isAvailable)
        val statusMsg = if (isAvailable) "Restaurant is now accepting orders" else "Restaurant orders are now paused"
        return ResponseEntity.ok(BaseResponse.success(statusMsg, updated))
    }

    @PutMapping("/my/availability")
    fun updateMyRestaurantAvailabilityPut(
        @org.springframework.security.core.annotation.AuthenticationPrincipal principal: com.thecode007.turboxpress.security.decorator.PermissionDecorator,
        @RequestParam isAvailable: Boolean
    ): ResponseEntity<BaseResponse<RestaurantResponse>> {
        val updated = restaurantService.updateAvailabilityByOwner(principal.username, isAvailable)
        val statusMsg = if (isAvailable) "Restaurant is now accepting orders" else "Restaurant orders are now paused"
        return ResponseEntity.ok(BaseResponse.success(statusMsg, updated))
    }

    @PostMapping
    fun createRestaurant(@Valid @RequestBody request: CreateRestaurantRequest): ResponseEntity<BaseResponse<RestaurantResponse>> {
        val restaurant = restaurantService.createRestaurant(request)
        return ResponseEntity.ok(BaseResponse.success("Restaurant created successfully", restaurant))
    }

    @PutMapping("/{id}")
    fun updateRestaurant(
        @PathVariable id: Long,
        @RequestBody request: UpdateRestaurantRequest
    ): ResponseEntity<BaseResponse<RestaurantResponse>> {
        val restaurant = restaurantService.updateRestaurant(id, request)
        return ResponseEntity.ok(BaseResponse.success("Restaurant updated successfully", restaurant))
    }

    @DeleteMapping("/{id}")
    fun deleteRestaurant(@PathVariable id: Long): ResponseEntity<BaseResponse<Unit>> {
        restaurantService.deleteRestaurant(id)
        return ResponseEntity.ok(BaseResponse.success("Restaurant deleted successfully", null))
    }

    @PostMapping("/{id}/items")
    fun addItemToRestaurant(
        @PathVariable id: Long,
        @Valid @RequestBody request: CreateRestaurantItemRequest
    ): ResponseEntity<BaseResponse<RestaurantItemResponse>> {
        val item = restaurantItemService.addItemToRestaurant(id, request)
        return ResponseEntity.ok(BaseResponse.success("Item added to restaurant successfully", item))
    }
}

@RestController
@RequestMapping("/api/merchant/restaurants")
class MerchantRestaurantController(
    private val restaurantService: RestaurantService,
    private val restaurantItemService: RestaurantItemService,
    private val restaurantCategoryService: com.thecode007.turboxpress.service.RestaurantCategoryService
) {
    @GetMapping("/my")
    fun getMyRestaurant(@org.springframework.security.core.annotation.AuthenticationPrincipal principal: com.thecode007.turboxpress.security.decorator.PermissionDecorator): ResponseEntity<BaseResponse<RestaurantResponse>> {
        val restaurant = restaurantService.getRestaurantByOwner(principal.username)
        return ResponseEntity.ok(BaseResponse.success("Restaurant retrieved successfully", restaurant))
    }

    @GetMapping("/my/availability")
    fun getMyRestaurantAvailability(
        @org.springframework.security.core.annotation.AuthenticationPrincipal principal: com.thecode007.turboxpress.security.decorator.PermissionDecorator
    ): ResponseEntity<BaseResponse<Boolean>> {
        val isAvailable = restaurantService.getAvailabilityByOwner(principal.username)
        return ResponseEntity.ok(BaseResponse.success("Restaurant availability retrieved successfully", isAvailable))
    }

    @PatchMapping("/my/availability")
    fun updateMyRestaurantAvailability(
        @org.springframework.security.core.annotation.AuthenticationPrincipal principal: com.thecode007.turboxpress.security.decorator.PermissionDecorator,
        @RequestParam isAvailable: Boolean
    ): ResponseEntity<BaseResponse<RestaurantResponse>> {
        val updated = restaurantService.updateAvailabilityByOwner(principal.username, isAvailable)
        val statusMsg = if (isAvailable) "Restaurant is now accepting orders" else "Restaurant orders are now paused"
        return ResponseEntity.ok(BaseResponse.success(statusMsg, updated))
    }

    @PutMapping("/my/availability")
    fun updateMyRestaurantAvailabilityPut(
        @org.springframework.security.core.annotation.AuthenticationPrincipal principal: com.thecode007.turboxpress.security.decorator.PermissionDecorator,
        @RequestParam isAvailable: Boolean
    ): ResponseEntity<BaseResponse<RestaurantResponse>> {
        val updated = restaurantService.updateAvailabilityByOwner(principal.username, isAvailable)
        val statusMsg = if (isAvailable) "Restaurant is now accepting orders" else "Restaurant orders are now paused"
        return ResponseEntity.ok(BaseResponse.success(statusMsg, updated))
    }

    @PostMapping("/my/items")
    fun addItemToMyRestaurant(
        @org.springframework.security.core.annotation.AuthenticationPrincipal principal: com.thecode007.turboxpress.security.decorator.PermissionDecorator,
        @Valid @RequestBody request: CreateRestaurantItemRequest
    ): ResponseEntity<BaseResponse<RestaurantItemResponse>> {
        val item = restaurantItemService.addItemToRestaurantByOwner(principal.username, request)
        return ResponseEntity.ok(BaseResponse.success("Item added to restaurant successfully", item))
    }

    @PostMapping("/my/categories")
    fun addCategoryToMyRestaurant(
        @org.springframework.security.core.annotation.AuthenticationPrincipal principal: com.thecode007.turboxpress.security.decorator.PermissionDecorator,
        @Valid @RequestBody request: CreateCategoryRequest
    ): ResponseEntity<BaseResponse<RestaurantCategoryResponse>> {
        val category = restaurantCategoryService.createCategoryForOwner(principal.username, request)
        return ResponseEntity.ok(BaseResponse.success("Category added successfully", category))
    }

    @PutMapping("/items/{itemId}")
    fun updateItem(
        @PathVariable itemId: Long,
        @RequestBody request: UpdateRestaurantItemRequest
    ): ResponseEntity<BaseResponse<RestaurantItemResponse>> {
        val item = restaurantItemService.updateItem(itemId, request)
        return ResponseEntity.ok(BaseResponse.success("Item updated successfully", item))
    }

    @DeleteMapping("/items/{itemId}")
    fun deleteItem(@PathVariable itemId: Long): ResponseEntity<BaseResponse<Unit>> {
        restaurantItemService.deleteItem(itemId)
        return ResponseEntity.ok(BaseResponse.success("Item deleted successfully", null))
    }
}
