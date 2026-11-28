package com.thecode007.turboxpress.service

import com.google.firebase.FirebaseApp
import com.google.firebase.database.FirebaseDatabase
import com.thecode007.turboxpress.entity.OnlineStatus
import com.thecode007.turboxpress.entity.OrderStatus
import com.thecode007.turboxpress.entity.User
import com.thecode007.turboxpress.entity.VerificationStatus
import com.thecode007.turboxpress.exception.ResourceNotFoundException
import com.thecode007.turboxpress.repository.*
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.util.UUID

/**
 * Handles driver deletion using the Tombstone pattern:
 * - Preserves `users` and `driver_profiles` rows so historical `orders.driver_id`
 *   foreign keys, analytics, and financial history remain intact.
 * - Scrubs/renames unique identifiers (`phoneNumber`, `username`), clears
 *   `firebaseUid` and `passwordHash`, deactivates the user, and strips the
 *   `COURIER` role so the person can cleanly re-register as a brand-new user
 *   with the same phone number without password conflicts.
 */
@Service
class DriverDeletionService(
    private val userRepository: UserRepository,
    private val driverProfileRepository: DriverProfileRepository,
    private val systemAdminProfileRepository: SystemAdminProfileRepository,
    private val ownerProfileRepository: OwnerProfileRepository,
    private val ownerRepository: OwnerRepository,
    private val customerRepository: CustomerRepository,
    private val orderRepository: OrderRepository,
    private val mediaService: MediaService,
    private val driverLocationService: DriverLocationService,
    private val driverOnlineTrackingService: DriverOnlineTrackingService,
    private val orderEventBroadcaster: OrderEventBroadcaster,
    @Value("\${firebase.rtdb.url:https://turboxpress-b159c-default-rtdb.firebaseio.com/}")
    private val firebaseRtdbUrl: String = "https://turboxpress-b159c-default-rtdb.firebaseio.com/"
) {
    private val logger = LoggerFactory.getLogger(DriverDeletionService::class.java)

    companion object {
        const val TOMBSTONE_NOTE_PREFIX = "TOMBSTONED"

        private val ACTIVE_ORDER_STATUSES = listOf(
            OrderStatus.ACCEPTED,
            OrderStatus.PREPARING,
            OrderStatus.READY_FOR_PICKUP,
            OrderStatus.ON_THE_WAY
        )
    }

    @Transactional
    fun tombstoneDriverByPhone(phoneNumber: String, source: String = "ADMIN_DELETE") {
        val user = userRepository.findByPhoneNumber(phoneNumber)
            .orElseThrow { ResourceNotFoundException("Driver not found with phone: $phoneNumber") }
        tombstoneDriverUser(user, source)
    }

    @Transactional
    fun tombstoneDriverByUserId(userId: UUID, source: String = "DRIVER_SELF_DELETE") {
        val user = userRepository.findById(userId)
            .orElseThrow { ResourceNotFoundException("Driver user not found with id: $userId") }
        tombstoneDriverUser(user, source)
    }

    private fun tombstoneDriverUser(user: User, source: String) {
        val userId = user.id ?: throw IllegalStateException("User ID cannot be null")
        val originalPhone = user.phoneNumber
        val originalUsername = user.username

        // 1. Block deletion if the driver has active orders in progress
        val activeOrderCount = orderRepository.countByDriverIdAndStatusIn(userId, ACTIVE_ORDER_STATUSES)
        if (activeOrderCount > 0) {
            throw IllegalStateException(
                "Cannot delete driver while assigned to $activeOrderCount active order(s). " +
                    "Please complete or reassign active orders first."
            )
        }

        // 2. Release any unassigned pending order offers targeting this driver
        orderRepository.clearPendingDriverOffers(userId)

        // 3. Evict presence cache, close open online session, and remove RTDB node
        driverLocationService.evictPresence(userId)
        driverOnlineTrackingService.onDriverGoOffline(userId)
        evictFirebaseRtdbDriverNode(userId)

        // 4. Tombstone DriverProfile while preserving displayName & financial/order links
        var wasOnline = false
        var driverDisplayName = user.fullName
        driverProfileRepository.findById(userId).ifPresent { profile ->
            wasOnline = profile.onlineStatus == OnlineStatus.ONLINE
            driverDisplayName = profile.displayName ?: user.fullName

            profile.profilePictureUrl?.let { mediaService.deleteProfilePicture(it) }
            profile.idDocumentUrl?.let { mediaService.deleteProfilePicture(it) }
            profile.criminalRecordUrl?.let { mediaService.deleteProfilePicture(it) }

            profile.profilePictureUrl = null
            profile.idDocumentUrl = null
            profile.criminalRecordUrl = null
            profile.currentLocation = null
            profile.goOffline()
            profile.verificationStatus = VerificationStatus.REJECTED
            profile.adminNote =
                "$TOMBSTONE_NOTE_PREFIX ($source at ${Instant.now()}) | phone=$originalPhone | username=${originalUsername ?: ""}"

            driverProfileRepository.save(profile)
        }

        // 5. Remove COURIER role from user_roles
        user.roles.removeIf { it.roleName.equals("COURIER", ignoreCase = true) }

        // 6. Tombstone the User record unless they still hold another active role/profile
        val hasRemainingRolesOrProfiles =
            user.roles.isNotEmpty() ||
                systemAdminProfileRepository.existsById(userId) ||
                ownerProfileRepository.existsById(userId) ||
                ownerRepository.existsById(originalPhone)

        if (!hasRemainingRolesOrProfiles) {
            // Unlink desktop Customer record (keeps Customer.phoneNumber & historical orders intact)
            customerRepository.findByUserId(userId).ifPresent { customer ->
                customer.userId = null
                customerRepository.save(customer)
            }

            val shortId = userId.toString().replace("-", "").take(8)
            val epoch = Instant.now().epochSecond
            val tombstonePrefix = "deleted_${shortId}_${epoch}_"

            user.phoneNumber = (tombstonePrefix + originalPhone).take(64)
            user.username = (tombstonePrefix + (originalUsername ?: originalPhone)).take(100)
            user.firebaseUid = null
            user.passwordHash = null
            user.isActive = false

            logger.info(
                "Tombstoned driver user {} (source={}, oldPhone='{}' -> '{}')",
                userId, source, originalPhone, user.phoneNumber
            )
        } else {
            logger.info(
                "Removed COURIER role and tombstoned DriverProfile for multi-role user {} (remaining roles={})",
                userId, user.roles.map { it.roleName }
            )
        }

        userRepository.save(user)

        if (wasOnline) {
            orderEventBroadcaster.broadcast(
                type = "DRIVER_STATUS_CHANGED",
                orderId = 0L,
                status = "OFFLINE",
                driverName = driverDisplayName
            )
        }
    }

    private fun evictFirebaseRtdbDriverNode(userId: UUID) {
        runCatching {
            if (FirebaseApp.getApps().isNotEmpty() && firebaseRtdbUrl.isNotBlank()) {
                FirebaseDatabase.getInstance(firebaseRtdbUrl)
                    .getReference("drivers/active/$userId")
                    .removeValueAsync()
            }
        }.onFailure { ex ->
            logger.debug("Skipping RTDB cleanup for driver {}: {}", userId, ex.message)
        }
    }
}
