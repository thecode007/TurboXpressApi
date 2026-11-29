package com.thecode007.turboxpress.repository

import com.thecode007.turboxpress.entity.Order
import com.thecode007.turboxpress.entity.OrderStatus
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository

@Repository
interface OrderRepository : JpaRepository<Order, Long> {
    fun findByRestaurantIdOrderByCreatedAtDesc(restaurantId: Long): List<Order>

    @Query("""
        SELECT o FROM Order o
        LEFT JOIN FETCH o.customer c
        LEFT JOIN FETCH c.deliveryZone
        WHERE o.driver.user.phoneNumber = :phoneNumber
        ORDER BY o.createdAt DESC
    """)
    fun findByDriverUserPhoneNumberOrderByCreatedAtDesc(@Param("phoneNumber") phoneNumber: String): List<Order>
    fun findByCreatedAtAfterOrderByCreatedAtDesc(date: java.time.Instant): List<Order>
    fun findByDriverIsNullAndStatusInOrderByCreatedAtAsc(statuses: List<OrderStatus>): List<Order>
    fun findByDriverIsNullAndPendingDriverIsNullAndStatusInOrderByCreatedAtAsc(statuses: List<OrderStatus>): List<Order>

    @Query("""
        SELECT o FROM Order o
        LEFT JOIN FETCH o.customer c
        LEFT JOIN FETCH c.deliveryZone
        LEFT JOIN FETCH o.restaurant
        LEFT JOIN FETCH o.pendingDriver pd
        LEFT JOIN FETCH pd.user
        WHERE o.driver IS NULL
          AND pd.userId = :pendingDriverId
          AND o.status IN :statuses
        ORDER BY o.createdAt ASC
    """)
    fun findPendingOffersForDriver(
        @Param("pendingDriverId") pendingDriverId: java.util.UUID,
        @Param("statuses") statuses: Collection<OrderStatus>
    ): List<Order>

    @Query("""
        SELECT DISTINCT o.driver.userId
        FROM Order o
        WHERE o.driver IS NOT NULL
          AND o.status IN :statuses
    """)
    fun findActiveAssignedDriverIds(
        @Param("statuses") statuses: Collection<OrderStatus>
    ): List<java.util.UUID>

    @Query("""
        SELECT DISTINCT o.pendingDriver.userId
        FROM Order o
        WHERE o.driver IS NULL
          AND o.pendingDriver IS NOT NULL
          AND o.status IN :statuses
          AND (o.pendingDriverByAdmin = true OR o.pendingDriverRequestedAt >= :since)
    """)
    fun findActivePendingDriverIds(
        @Param("statuses") statuses: Collection<OrderStatus>,
        @Param("since") since: java.time.Instant
    ): List<java.util.UUID>

    @Query("""
        SELECT DISTINCT o.pendingDriver.userId
        FROM Order o
        WHERE o.driver IS NULL
          AND o.pendingDriver IS NOT NULL
          AND o.id <> :excludeOrderId
          AND o.status IN :statuses
          AND (o.pendingDriverByAdmin = true OR o.pendingDriverRequestedAt >= :since)
    """)
    fun findActivePendingDriverIdsExcludingOrder(
        @Param("excludeOrderId") excludeOrderId: Long,
        @Param("statuses") statuses: Collection<OrderStatus>,
        @Param("since") since: java.time.Instant
    ): List<java.util.UUID>

    @Query("""
        SELECT o.id
        FROM Order o
        WHERE o.driver IS NULL
          AND o.restaurant IS NOT NULL
          AND o.status IN :statuses
        ORDER BY o.createdAt ASC
    """)
    fun findUnassignedFoodOrderIds(
        @Param("statuses") statuses: Collection<OrderStatus>
    ): List<Long>
    fun findByDriverIdAndStatusInOrderByCreatedAtAsc(driverId: java.util.UUID, statuses: List<OrderStatus>): List<Order>
    fun findByDriverIdAndStatusInOrderByCreatedAtDesc(driverId: java.util.UUID, statuses: List<OrderStatus>): List<Order>
    fun countByDriverIdAndStatusIn(driverId: java.util.UUID, statuses: List<OrderStatus>): Long
    fun findByDriverIdOrderByCreatedAtDesc(driverId: java.util.UUID): List<Order>

    @Modifying
    @Query("""
        UPDATE Order o
        SET o.pendingDriver = null,
            o.pendingDriverRequestedAt = null,
            o.pendingDriverByAdmin = false
        WHERE o.driver IS NULL
          AND o.pendingDriver.userId = :driverId
    """)
    fun clearPendingDriverOffers(@Param("driverId") driverId: java.util.UUID): Int

    @Modifying
    @Query("""
        UPDATE Order o
        SET o.pendingDriver = null,
            o.pendingDriverRequestedAt = null,
            o.pendingDriverByAdmin = false
        WHERE o.driver IS NULL
          AND o.pendingDriver.userId = :driverId
          AND o.pendingDriverByAdmin = false
    """)
    fun clearNonAdminPendingDriverOffers(@Param("driverId") driverId: java.util.UUID): Int

    @Query("""
        SELECT o.driver.userId, COUNT(o)
        FROM Order o
        WHERE o.driver.userId IN :driverIds
          AND o.status IN :statuses
        GROUP BY o.driver.userId
    """)
    fun countActiveOrdersByDriverIds(
        @Param("driverIds") driverIds: Collection<java.util.UUID>,
        @Param("statuses") statuses: Collection<OrderStatus>
    ): List<Array<Any>>

    // ── Driver work page (iterator pattern) ──────────────────────────────────

    /**
     * Fetch all DELIVERED orders for a driver within a UTC time window.
     * Used to load a single day's work page.
     */
    @Query("""
        SELECT o FROM Order o
        WHERE o.driver.userId = :driverId
          AND o.status = :status
          AND COALESCE(o.deliveredAt, o.createdAt) >= :start
          AND COALESCE(o.deliveredAt, o.createdAt) < :end
        ORDER BY COALESCE(o.deliveredAt, o.createdAt) DESC
    """)
    fun findByDriverIdAndStatusAndDeliveredAtBetweenOrderByDeliveredAtDesc(
        @Param("driverId") driverId: java.util.UUID,
        @Param("status") status: OrderStatus,
        @Param("start") start: java.time.Instant,
        @Param("end") end: java.time.Instant
    ): List<Order>

    /**
     * Returns true when at least one DELIVERED order exists before [before].
     * Used to compute [DailyWorkPage.hasPrevious] without loading extra rows.
     */
    @Query("""
        SELECT CASE WHEN COUNT(o) > 0 THEN true ELSE false END
        FROM Order o
        WHERE o.driver.userId = :driverId
          AND o.status = :status
          AND COALESCE(o.deliveredAt, o.createdAt) < :before
    """)
    fun existsByDriverIdAndStatusAndDeliveredAtBefore(
        @Param("driverId") driverId: java.util.UUID,
        @Param("status") status: OrderStatus,
        @Param("before") before: java.time.Instant
    ): Boolean

    /**
     * Returns true when at least one DELIVERED order exists from [from] onwards.
     * Used to compute [DailyWorkPage.hasNext] without loading extra rows.
     */
    @Query("""
        SELECT CASE WHEN COUNT(o) > 0 THEN true ELSE false END
        FROM Order o
        WHERE o.driver.userId = :driverId
          AND o.status = :status
          AND COALESCE(o.deliveredAt, o.createdAt) >= :from
    """)
    fun existsByDriverIdAndStatusAndDeliveredAtGreaterThanEqual(
        @Param("driverId") driverId: java.util.UUID,
        @Param("status") status: OrderStatus,
        @Param("from") from: java.time.Instant
    ): Boolean

    /**
     * Returns all non-delivered orders created since [activeSince] (typically last 24h),
     * plus delivered orders whose deliveredAt is within the last 24 hours.
     * Eagerly joins customer, zone, restaurant, and driver to eliminate N+1 queries.
     */
    @Query("""
        SELECT o FROM Order o
        LEFT JOIN FETCH o.customer c
        LEFT JOIN FETCH c.deliveryZone
        LEFT JOIN FETCH o.restaurant
        LEFT JOIN FETCH o.driver d
        LEFT JOIN FETCH d.user
        LEFT JOIN FETCH o.pendingDriver pd
        LEFT JOIN FETCH pd.user
        WHERE (
            o.status NOT IN ('DELIVERED', 'CANCELLED', 'REJECTED')
            AND o.createdAt >= :activeSince
        ) OR (
            (o.status = 'DELIVERED' OR o.deliveryStatus = 'DELIVERED')
            AND COALESCE(o.deliveredAt, o.createdAt) >= :twentyFourHoursAgo
        ) OR (
            o.status IN ('CANCELLED', 'REJECTED')
            AND o.createdAt >= :twentyFourHoursAgo
        )
        ORDER BY o.createdAt DESC
    """)
    fun findOrdersForDesktopScreen(
        @Param("activeSince") activeSince: java.time.Instant,
        @Param("twentyFourHoursAgo") twentyFourHoursAgo: java.time.Instant
    ): List<Order>

    // ── Analytics (Merchant Dashboard) ───────────────────────────────────────
    fun findByRestaurantIdAndCreatedAtAfterOrderByCreatedAtAsc(restaurantId: Long, after: java.time.Instant): List<Order>
    fun findByRestaurantIdAndAcceptedAtIsNotNullAndReadyAtIsNotNullAndCreatedAtAfterOrderByCreatedAtAsc(restaurantId: Long, after: java.time.Instant): List<Order>

    @Query("""
        SELECT o FROM Order o
        WHERE o.restaurant.id = :restaurantId
          AND o.createdAt >= :start
          AND o.createdAt < :end
        ORDER BY o.createdAt DESC
    """)
    fun findByRestaurantIdAndCreatedAtInWindow(
        @Param("restaurantId") restaurantId: Long,
        @Param("start") start: java.time.Instant,
        @Param("end") end: java.time.Instant
    ): List<Order>

    @Query("""
        SELECT COUNT(o) FROM Order o
        WHERE o.restaurant.id = :restaurantId
          AND o.status IN :statuses
          AND o.createdAt >= :activeSince
    """)
    fun countActiveRestaurantOrdersInStatuses(
        @Param("restaurantId") restaurantId: Long,
        @Param("statuses") statuses: Collection<OrderStatus>,
        @Param("activeSince") activeSince: java.time.Instant
    ): Long

    @Query("""
        SELECT DISTINCT o FROM Order o
        LEFT JOIN FETCH o.customer c
        LEFT JOIN FETCH c.deliveryZone
        LEFT JOIN FETCH o.restaurant r
        LEFT JOIN FETCH o.driver d
        LEFT JOIN FETCH d.user
        LEFT JOIN FETCH o.pendingDriver pd
        LEFT JOIN FETCH pd.user
        WHERE r.id = :restaurantId
          AND (
              (o.status NOT IN ('DELIVERED', 'CANCELLED', 'REJECTED') AND o.createdAt >= :activeSince)
              OR (o.createdAt >= :shiftStart AND o.createdAt < :shiftEnd)
              OR ((o.status = 'DELIVERED' OR o.deliveryStatus = 'DELIVERED')
                  AND COALESCE(o.deliveredAt, o.createdAt) >= :shiftStart
                  AND COALESCE(o.deliveredAt, o.createdAt) < :shiftEnd)
          )
        ORDER BY o.createdAt DESC
    """)
    fun findLiveOrdersForRestaurant(
        @Param("restaurantId") restaurantId: Long,
        @Param("activeSince") activeSince: java.time.Instant,
        @Param("shiftStart") shiftStart: java.time.Instant,
        @Param("shiftEnd") shiftEnd: java.time.Instant
    ): List<Order>

    // ── Analytics (Admin Driver Deliveries) ──────────────────────────────────
    fun findByStatusAndDeliveredAtAfterOrderByDeliveredAtDesc(status: OrderStatus, after: java.time.Instant): List<Order>

    @Query("""
        SELECT o FROM Order o
        JOIN FETCH o.driver d
        JOIN FETCH d.user
        WHERE (o.status = com.thecode007.turboxpress.entity.OrderStatus.DELIVERED
               OR o.deliveryStatus = com.thecode007.turboxpress.entity.DeliveryStatus.DELIVERED)
          AND COALESCE(o.deliveredAt, o.createdAt) >= :after
        ORDER BY COALESCE(o.deliveredAt, o.createdAt) DESC
    """)
    fun findDeliveredOrdersWithDriverAfter(@Param("after") after: java.time.Instant): List<Order>
}


