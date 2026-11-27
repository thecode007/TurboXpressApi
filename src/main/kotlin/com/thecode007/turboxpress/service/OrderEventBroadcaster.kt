package com.thecode007.turboxpress.service

import com.google.firebase.cloud.FirestoreClient
import jakarta.annotation.PreDestroy
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Broadcasts order lifecycle events to the desktop admin app via **Cloud Firestore**.
 *
 * Order lifecycle events write to `order_events/latest`, while driver online/offline
 * presence events write to `order_events/driver_status` so presence updates never
 * overwrite or coalesce an in-flight order status event.
 *
 * When invoked inside an active Spring `@Transactional` method, the Firestore write is
 * dispatched in `afterCommit` so desktop clients refetching `/api/orders` always read
 * committed database state.
 */
@Service
class OrderEventBroadcaster {

    private val logger = LoggerFactory.getLogger(javaClass)
    private val broadcastExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "firestore-order-broadcaster").apply { isDaemon = true }
    }

    @PreDestroy
    fun shutdown() {
        broadcastExecutor.shutdown()
    }

    fun broadcast(
        type: String,
        orderId: Long,
        status: String? = null,
        customerName: String? = null,
        restaurantName: String? = null,
        driverName: String? = null
    ) {
        val dispatchTask = {
            val timestamp = System.currentTimeMillis()
            broadcastExecutor.submit {
                try {
                    val firestore = FirestoreClient.getFirestore()
                    val data = mutableMapOf<String, Any>(
                        "type" to type,
                        "orderId" to orderId,
                        "timestamp" to timestamp
                    )
                    status?.let { data["status"] = it }
                    customerName?.let { data["customerName"] = it }
                    restaurantName?.let { data["restaurantName"] = it }
                    driverName?.let { data["driverName"] = it }

                    val docId = if (type == "DRIVER_STATUS_CHANGED") "driver_status" else "latest"
                    firestore.collection("order_events").document(docId).set(data).get(5, TimeUnit.SECONDS)
                    logger.info("Firestore order event written to order_events/$docId: type=$type, orderId=$orderId, status=$status")
                } catch (e: Exception) {
                    logger.error("Failed to write order event to Firestore (type=$type, orderId=$orderId): ${e.message}", e)
                }
            }
        }

        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(object : TransactionSynchronization {
                override fun afterCommit() {
                    dispatchTask()
                }
            })
        } else {
            dispatchTask()
        }
    }
}
