package com.thecode007.turboxpress.service

import com.thecode007.turboxpress.entity.OrderStatus
import com.thecode007.turboxpress.exception.ResourceNotFoundException
import com.thecode007.turboxpress.repository.DriverProfileRepository
import com.thecode007.turboxpress.repository.OrderRepository
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import java.time.Instant
import java.time.temporal.ChronoUnit

@Service
class OrderAutoAssignmentScheduler(
    private val orderRepository: OrderRepository,
    private val driverProfileRepository: DriverProfileRepository,
    private val orderService: OrderService,
    private val appSettingService: AppSettingService,
    private val orderEventBroadcaster: OrderEventBroadcaster,
    @Value("\${driver.online.stale-threshold-seconds:45}")
    private val staleThresholdSeconds: Long = 45
) {
    private val log = LoggerFactory.getLogger(OrderAutoAssignmentScheduler::class.java)

    /**
     * Periodically sweeps online drivers whose heartbeat has expired beyond [staleThresholdSeconds]
     * and marks them OFFLINE so closed/crashed apps do not remain online.
     */
    @Scheduled(fixedDelay = 15000)
    fun sweepStaleOnlineDrivers() {
        val cutoff = Instant.now().minusSeconds(staleThresholdSeconds)
        val markedOffline = driverProfileRepository.markStaleIdleDriversOffline(cutoff)
        if (markedOffline > 0) {
            log.info("Auto-offlined $markedOffline stale driver(s) with no activity since $cutoff")
            orderEventBroadcaster.broadcast(
                type = "DRIVER_STATUS_CHANGED",
                orderId = 0L,
                status = "OFFLINE"
            )
        }
    }

    @Scheduled(fixedDelay = 5000)
    fun assignDriversToAcceptedOrders() {
        if (!appSettingService.getSettings().isAutoAssignEnabled) {
            return
        }

        val targetStatuses = listOf(OrderStatus.ACCEPTED, OrderStatus.PREPARING, OrderStatus.READY_FOR_PICKUP)
        val unassignedOrderIds = orderRepository.findUnassignedFoodOrderIds(targetStatuses)

        if (unassignedOrderIds.isEmpty()) {
            return
        }

        for (orderId in unassignedOrderIds) {
            try {
                orderService.processSingleOrderAutoOffer(orderId)
            } catch (e: Exception) {
                log.warn("Auto-offer failed for order #$orderId: ${e.message}")
            }
        }
    }

}
