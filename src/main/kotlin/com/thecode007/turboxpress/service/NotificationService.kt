package com.thecode007.turboxpress.service

import com.google.firebase.messaging.AndroidConfig
import com.google.firebase.messaging.AndroidNotification
import com.google.firebase.messaging.ApnsConfig
import com.google.firebase.messaging.Aps
import com.google.firebase.messaging.ApsAlert
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.Message
import com.google.firebase.messaging.Notification
import com.thecode007.turboxpress.repository.UserRepository
import org.springframework.context.MessageSource
import org.springframework.stereotype.Service
import java.util.Locale

@Service
class NotificationService(
    private val userRepository: UserRepository,
    private val messageSource: MessageSource
) {

    private fun getUserLocale(phoneNumber: String): Locale {
        val user = userRepository.findByPhoneNumber(phoneNumber).orElse(null)
        val rawLang = user?.preferredLanguage?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: "en"
        val normalizedLang = when {
            rawLang.startsWith("ar") -> "ar"
            else -> "en"
        }
        return Locale.forLanguageTag(normalizedLang)
    }

    private fun getLocalizedMessage(key: String, locale: Locale, vararg args: Any): String {
        return try {
            messageSource.getMessage(key, args, locale)
        } catch (e: Exception) {
            key
        }
    }

    private fun resolveDriverName(driverName: String?, locale: Locale): String {
        val trimmed = driverName?.trim()
        return if (trimmed.isNullOrEmpty() || trimmed.equals("Unknown", ignoreCase = true)) {
            getLocalizedMessage("notification.unknown_driver", locale).let {
                if (it == "notification.unknown_driver") "Unknown" else it
            }
        } else {
            trimmed
        }
    }

    private fun getLocalizedStatus(status: String, locale: Locale): String {
        val key = "notification.status.${status.uppercase()}"
        val localized = getLocalizedMessage(key, locale)
        return if (localized == key) status else localized
    }

    private fun buildAlertApnsConfig(title: String, body: String): ApnsConfig {
        return ApnsConfig.builder()
            .putHeader("apns-push-type", "alert")
            .putHeader("apns-priority", "10")
            .setAps(
                Aps.builder()
                    .setAlert(
                        ApsAlert.builder()
                            .setTitle(title)
                            .setBody(body)
                            .build()
                    )
                    .setSound("dispatch_chime.caf")
                    .setContentAvailable(true)
                    .build()
            )
            .build()
    }

    private fun buildBackgroundApnsConfig(): ApnsConfig {
        return ApnsConfig.builder()
            .putHeader("apns-push-type", "background")
            .putHeader("apns-priority", "5")
            .setAps(
                Aps.builder()
                    .setContentAvailable(true)
                    .build()
            )
            .build()
    }

    fun notifyFrontend(orderId: Long?, ownerPhoneNumber: String?) {
        if (orderId == null || ownerPhoneNumber == null) return
        try {
            val sanitizedPhone = ownerPhoneNumber.replace(Regex("[^a-zA-Z0-9-_.~%]"), "")
            val topic = "owner_$sanitizedPhone"
            val locale = getUserLocale(ownerPhoneNumber)
            val title = getLocalizedMessage("notification.DRIVER_ASSIGNED.title", locale)
            val body = getLocalizedMessage("notification.DRIVER_ASSIGNED.body", locale, orderId.toString())

            val androidConfig = AndroidConfig.builder()
                .setPriority(AndroidConfig.Priority.HIGH)
                .build()
            val apnsConfig = buildAlertApnsConfig(title, body)

            val message = Message.builder()
                .setTopic(topic)
                .setAndroidConfig(androidConfig)
                .setApnsConfig(apnsConfig)
                .putData("orderId", orderId.toString())
                .putData("type", "DRIVER_ASSIGNED")
                .build()

            FirebaseMessaging.getInstance().send(message)
        } catch (e: Exception) {
            println("Failed to send driver assignment notification for order $orderId: ${e.message}")
        }
    }

    fun notifyOwnerDriverRejected(orderId: Long?, ownerPhoneNumber: String?, driverName: String?) {
        if (orderId == null || ownerPhoneNumber == null) return
        try {
            val sanitizedPhone = ownerPhoneNumber.replace(Regex("[^a-zA-Z0-9-_.~%]"), "")
            val topic = "owner_$sanitizedPhone"
            val locale = getUserLocale(ownerPhoneNumber)
            val resolvedDriver = resolveDriverName(driverName, locale)
            val title = getLocalizedMessage("notification.DRIVER_REJECTED.title", locale)
            val body = getLocalizedMessage("notification.DRIVER_REJECTED.body", locale, orderId.toString(), resolvedDriver)

            val androidConfig = AndroidConfig.builder()
                .setPriority(AndroidConfig.Priority.HIGH)
                .build()
            val apnsConfig = buildAlertApnsConfig(title, body)

            val messageBuilder = Message.builder()
                .setTopic(topic)
                .setAndroidConfig(androidConfig)
                .setApnsConfig(apnsConfig)
                .putData("orderId", orderId.toString())
                .putData("type", "DRIVER_REJECTED")
            val trimmedDriver = driverName?.trim()
            if (!trimmedDriver.isNullOrEmpty() && !trimmedDriver.equals("Unknown", ignoreCase = true)) {
                messageBuilder.putData("driverName", trimmedDriver)
            }

            FirebaseMessaging.getInstance().send(messageBuilder.build())
        } catch (e: Exception) {
            println("Failed to send driver rejection notification for order $orderId: ${e.message}")
        }
    }

    fun notifyOwnerOrderStatusChanged(
        orderId: Long?,
        ownerPhoneNumber: String?,
        status: String,
        driverName: String? = null
    ) {
        if (orderId == null || ownerPhoneNumber == null) return
        try {
            val sanitizedPhone = ownerPhoneNumber.replace(Regex("[^a-zA-Z0-9-_.~%]"), "")
            val topic = "owner_$sanitizedPhone"
            val locale = getUserLocale(ownerPhoneNumber)
            val statusKey = "notification.DELIVERY_STATUS_${status.uppercase()}"
            val title = getLocalizedMessage("$statusKey.title", locale).let {
                if (it == "$statusKey.title") getLocalizedMessage("notification.DELIVERY_STATUS_CHANGED.title", locale) else it
            }
            val localizedStatus = getLocalizedStatus(status, locale)
            val body = getLocalizedMessage("$statusKey.body", locale, orderId.toString(), resolveDriverName(driverName, locale)).let {
                if (it == "$statusKey.body") getLocalizedMessage("notification.DELIVERY_STATUS_CHANGED.body", locale, orderId.toString(), localizedStatus) else it
            }

            val androidConfig = AndroidConfig.builder()
                .setPriority(AndroidConfig.Priority.HIGH)
                .build()
            val apnsConfig = buildAlertApnsConfig(title, body)

            val messageBuilder = Message.builder()
                .setTopic(topic)
                .setAndroidConfig(androidConfig)
                .setApnsConfig(apnsConfig)
                .putData("orderId", orderId.toString())
                .putData("type", "DELIVERY_STATUS_CHANGED")
                .putData("status", status)
            if (!driverName.isNullOrBlank()) {
                messageBuilder.putData("driverName", driverName)
            }

            FirebaseMessaging.getInstance().send(messageBuilder.build())
        } catch (e: Exception) {
            println("Failed to send owner status notification for order $orderId ($status): ${e.message}")
        }
    }

    fun notifyOwnerDeliveryFeeCalculated(orderId: Long?, ownerPhoneNumber: String?, deliveryFee: Double) {
        if (orderId == null || ownerPhoneNumber == null) return
        try {
            val sanitizedPhone = ownerPhoneNumber.replace(Regex("[^a-zA-Z0-9-_.~%]"), "")
            val topic = "owner_$sanitizedPhone"
            val locale = getUserLocale(ownerPhoneNumber)
            val feeFormatted = String.format(Locale.US, "%.2f", deliveryFee)
            val title = getLocalizedMessage("notification.DELIVERY_FEE_CALCULATED.title", locale)
            val body = getLocalizedMessage("notification.DELIVERY_FEE_CALCULATED.body", locale, orderId.toString(), feeFormatted)

            val androidConfig = AndroidConfig.builder()
                .setPriority(AndroidConfig.Priority.HIGH)
                .build()
            val apnsConfig = buildAlertApnsConfig(title, body)

            val message = Message.builder()
                .setTopic(topic)
                .setAndroidConfig(androidConfig)
                .setApnsConfig(apnsConfig)
                .putData("orderId", orderId.toString())
                .putData("deliveryFee", feeFormatted)
                .putData("type", "DELIVERY_FEE_CALCULATED")
                .build()

            FirebaseMessaging.getInstance().send(message)
        } catch (e: Exception) {
            println("Failed to send delivery fee calculated notification for order $orderId: ${e.message}")
        }
    }

    fun notifyDriver(orderId: Long?, driverPhoneNumber: String?) {
        if (orderId == null || driverPhoneNumber == null) return
        try {
            val sanitizedPhone = driverPhoneNumber.replace(Regex("[^a-zA-Z0-9-_.~%]"), "")
            val topic = "driver_$sanitizedPhone"
            val locale = getUserLocale(driverPhoneNumber)
            val title = getLocalizedMessage("notification.NEW_DELIVERY_REQUEST.title", locale)
            val body = getLocalizedMessage("notification.NEW_DELIVERY_REQUEST.body", locale, orderId.toString())

            val androidConfig = AndroidConfig.builder()
                .setPriority(AndroidConfig.Priority.HIGH)
                .build()
            val apnsConfig = buildAlertApnsConfig(title, body)

            val message = Message.builder()
                .setTopic(topic)
                .setAndroidConfig(androidConfig)
                .setApnsConfig(apnsConfig)
                .putData("orderId", orderId.toString())
                .putData("type", "NEW_DELIVERY_REQUEST")
                .build()

            FirebaseMessaging.getInstance().send(message)
        } catch (e: Exception) {
            println("Failed to send delivery request notification for driver $driverPhoneNumber: ${e.message}")
        }
    }

    fun notifyDriverBatch(orderIds: List<Long>, driverPhoneNumber: String?) {
        if (orderIds.isEmpty() || driverPhoneNumber.isNullOrBlank()) return
        if (orderIds.size == 1) {
            notifyDriver(orderIds.first(), driverPhoneNumber)
            return
        }
        try {
            val sanitizedPhone = driverPhoneNumber.replace(Regex("[^a-zA-Z0-9-_.~%]"), "")
            val topic = "driver_$sanitizedPhone"
            val locale = getUserLocale(driverPhoneNumber)
            val idsLabel = orderIds.joinToString(", ") { "#$it" }
            val title = getLocalizedMessage("notification.NEW_BULK_DELIVERY_REQUEST.title", locale).let {
                if (it == "notification.NEW_BULK_DELIVERY_REQUEST.title") {
                    getLocalizedMessage("notification.NEW_DELIVERY_REQUEST.title", locale)
                } else it
            }
            val body = getLocalizedMessage(
                "notification.NEW_BULK_DELIVERY_REQUEST.body",
                locale,
                orderIds.size.toString(),
                idsLabel
            ).let {
                if (it == "notification.NEW_BULK_DELIVERY_REQUEST.body") {
                    "You have a new delivery request for ${orderIds.size} orders ($idsLabel)"
                } else it
            }

            val androidConfig = AndroidConfig.builder()
                .setPriority(AndroidConfig.Priority.HIGH)
                .build()
            val apnsConfig = buildAlertApnsConfig(title, body)

            val message = Message.builder()
                .setTopic(topic)
                .setAndroidConfig(androidConfig)
                .setApnsConfig(apnsConfig)
                .putData("orderId", orderIds.first().toString())
                .putData("orderIds", orderIds.joinToString(","))
                .putData("orderCount", orderIds.size.toString())
                .putData("type", "NEW_DELIVERY_REQUEST")
                .build()

            FirebaseMessaging.getInstance().send(message)
        } catch (e: Exception) {
            println("Failed to send bulk delivery request notification for driver $driverPhoneNumber: ${e.message}")
        }
    }

    fun notifyDriverOrderReady(orderId: Long?, driverPhoneNumber: String?) {
        if (orderId == null || driverPhoneNumber == null) return
        try {
            val sanitizedPhone = driverPhoneNumber.replace(Regex("[^a-zA-Z0-9-_.~%]"), "")
            val topic = "driver_$sanitizedPhone"
            val locale = getUserLocale(driverPhoneNumber)
            val title = getLocalizedMessage("notification.ORDER_READY.title", locale)
            val body = getLocalizedMessage("notification.ORDER_READY.body", locale, orderId.toString())

            val androidConfig = AndroidConfig.builder()
                .setPriority(AndroidConfig.Priority.HIGH)
                .build()
            val apnsConfig = buildAlertApnsConfig(title, body)

            val message = Message.builder()
                .setTopic(topic)
                .setAndroidConfig(androidConfig)
                .setApnsConfig(apnsConfig)
                .putData("orderId", orderId.toString())
                .putData("type", "ORDER_READY")
                .build()

            FirebaseMessaging.getInstance().send(message)
        } catch (e: Exception) {
            println("Failed to send order ready notification for driver $driverPhoneNumber: ${e.message}")
        }
    }

    fun notifyDriverUnassigned(orderId: Long?, driverPhoneNumber: String?) {
        if (orderId == null || driverPhoneNumber == null) return
        try {
            val sanitizedPhone = driverPhoneNumber.replace(Regex("[^a-zA-Z0-9-_.~%]"), "")
            val topic = "driver_$sanitizedPhone"
            val locale = getUserLocale(driverPhoneNumber)
            val title = getLocalizedMessage("notification.DRIVER_UNASSIGNED.title", locale)
            val body = getLocalizedMessage("notification.DRIVER_UNASSIGNED.body", locale, orderId.toString())

            val androidConfig = AndroidConfig.builder()
                .setPriority(AndroidConfig.Priority.HIGH)
                .build()
            val apnsConfig = buildAlertApnsConfig(title, body)

            val message = Message.builder()
                .setTopic(topic)
                .setAndroidConfig(androidConfig)
                .setApnsConfig(apnsConfig)
                .putData("orderId", orderId.toString())
                .putData("type", "DRIVER_UNASSIGNED")
                .build()

            FirebaseMessaging.getInstance().send(message)
        } catch (e: Exception) {
            println("Failed to send driver unassigned notification for driver $driverPhoneNumber: ${e.message}")
        }
    }

    fun notifyDriverOrderCancelled(orderId: Long?, driverPhoneNumber: String?) {
        if (orderId == null || driverPhoneNumber == null) return
        try {
            val sanitizedPhone = driverPhoneNumber.replace(Regex("[^a-zA-Z0-9-_.~%]"), "")
            val topic = "driver_$sanitizedPhone"
            val locale = getUserLocale(driverPhoneNumber)
            val title = getLocalizedMessage("notification.ORDER_CANCELLED.title", locale)
            val body = getLocalizedMessage("notification.ORDER_CANCELLED.body", locale, orderId.toString())

            val androidConfig = AndroidConfig.builder()
                .setPriority(AndroidConfig.Priority.HIGH)
                .build()
            val apnsConfig = buildAlertApnsConfig(title, body)

            val message = Message.builder()
                .setTopic(topic)
                .setAndroidConfig(androidConfig)
                .setApnsConfig(apnsConfig)
                .putData("orderId", orderId.toString())
                .putData("type", "ORDER_CANCELLED")
                .build()

            FirebaseMessaging.getInstance().send(message)
        } catch (e: Exception) {
            println("Failed to send order cancelled notification for driver $driverPhoneNumber: ${e.message}")
        }
    }

    fun broadcastOrderToDrivers(orderId: Long?, driverPhoneNumbers: List<String>) {
        if (orderId == null || driverPhoneNumbers.isEmpty()) return
        try {
            val messages = driverPhoneNumbers.map { phone ->
                val sanitizedPhone = phone.replace(Regex("[^a-zA-Z0-9-_.~%]"), "")
                val topic = "driver_$sanitizedPhone"
                val locale = getUserLocale(phone)
                val title = getLocalizedMessage("notification.BROADCAST_ORDER.title", locale)
                val body = getLocalizedMessage("notification.BROADCAST_ORDER.body", locale, orderId.toString())

                val androidConfig = AndroidConfig.builder()
                    .setPriority(AndroidConfig.Priority.HIGH)
                    .build()
                val apnsConfig = buildAlertApnsConfig(title, body)

                Message.builder()
                    .setTopic(topic)
                    .setAndroidConfig(androidConfig)
                    .setApnsConfig(apnsConfig)
                    .putData("orderId", orderId.toString())
                    .putData("type", "BROADCAST_ORDER")
                    .build()
            }
            val batchResponse = FirebaseMessaging.getInstance().sendEach(messages)
            val failed = batchResponse.responses.filter { !it.isSuccessful }
            if (failed.isEmpty()) {
                println("Broadcasted order #$orderId to ${messages.size} driver(s) successfully.")
            } else {
                println("Broadcasted order #$orderId: ${batchResponse.successCount} succeeded, ${failed.size} failed.")
                failed.forEach { println("  FCM send failure: ${it.exception?.message}") }
            }
        } catch (e: Exception) {
            println("Failed to broadcast order $orderId: ${e.message}")
        }
    }

    fun notifyOfferExpired(orderId: Long?, driverPhoneNumber: String?) {
        if (orderId == null || driverPhoneNumber.isNullOrBlank()) return
        try {
            val sanitizedPhone = driverPhoneNumber.replace(Regex("[^a-zA-Z0-9-_.~%]"), "")
            val topic = "driver_$sanitizedPhone"

            val androidConfig = AndroidConfig.builder()
                .setPriority(AndroidConfig.Priority.HIGH)
                .build()
            val apnsConfig = buildBackgroundApnsConfig()

            val message = Message.builder()
                .setTopic(topic)
                .setAndroidConfig(androidConfig)
                .setApnsConfig(apnsConfig)
                .putData("orderId", orderId.toString())
                .putData("type", "BROADCAST_ORDER_TAKEN")
                .build()

            FirebaseMessaging.getInstance().send(message)
        } catch (e: Exception) {
            println("Failed to notify driver $driverPhoneNumber of expired offer for order $orderId: ${e.message}")
        }
    }

    fun notifyBroadcastOrderTaken(orderId: Long, excludePhone: String, otherDriverPhones: List<String>) {
        val targets = otherDriverPhones.filter { it != excludePhone }
        if (targets.isEmpty()) return
        try {
            val messages = targets.map { phone ->
                val sanitizedPhone = phone.replace(Regex("[^a-zA-Z0-9-_.~%]"), "")
                val topic = "driver_$sanitizedPhone"

                val androidConfig = AndroidConfig.builder()
                    .setPriority(AndroidConfig.Priority.HIGH)
                    .build()
                val apnsConfig = buildBackgroundApnsConfig()

                Message.builder()
                    .setTopic(topic)
                    .setAndroidConfig(androidConfig)
                    .setApnsConfig(apnsConfig)
                    .putData("orderId", orderId.toString())
                    .putData("type", "BROADCAST_ORDER_TAKEN")
                    .build()
            }
            val batchResponse = FirebaseMessaging.getInstance().sendEach(messages)
            val failed = batchResponse.responses.filter { !it.isSuccessful }
            if (failed.isEmpty()) {
                println("Notified ${messages.size} driver(s) that order #$orderId was taken.")
            } else {
                println("Order taken notify: ${batchResponse.successCount} succeeded, ${failed.size} failed.")
                failed.forEach { println("  FCM send failure: ${it.exception?.message}") }
            }
        } catch (e: Exception) {
            println("Failed to notify drivers of taken order $orderId: ${e.message}")
        }
    }
}
