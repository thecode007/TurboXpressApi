package com.thecode007.turboxpress.service

import com.thecode007.turboxpress.entity.VerificationStatus
import com.thecode007.turboxpress.repository.*
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.multipart.MultipartFile
import java.util.*

@Service
class ProfileService(
    private val customerProfileRepository: CustomerProfileRepository,
    private val driverProfileRepository: DriverProfileRepository,
    private val ownerProfileRepository: OwnerProfileRepository,
    private val userRepository: UserRepository,
    private val mediaService: MediaService,
    private val driverLocationService: DriverLocationService,
    private val driverOnlineTrackingService: DriverOnlineTrackingService,
    private val orderEventBroadcaster: OrderEventBroadcaster,
    @org.springframework.context.annotation.Lazy private val orderService: OrderService,
    @org.springframework.beans.factory.annotation.Value("\${driver.online.stale-threshold-seconds:45}")
    private val staleThresholdSeconds: Long = 45
) {
    private val logger = LoggerFactory.getLogger(ProfileService::class.java)

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    fun getStatus(userId: UUID, role: String): String {
        return when (role.uppercase()) {
            "CUSTOMER" -> customerProfileRepository.findById(userId).map { it.verificationStatus.name }.orElse("PENDING")
            "COURIER" -> driverProfileRepository.findById(userId).map { it.verificationStatus.name }.orElse("PENDING")
            "MERCHANT" -> ownerProfileRepository.findById(userId).map { it.verificationStatus.name }.orElse("PENDING")
            else -> "PENDING"
        }
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    fun getMyProfile(userId: UUID, role: String): com.thecode007.turboxpress.dto.ProfileResponseDto {
        return when (role.uppercase()) {
            "CUSTOMER" -> {
                val profile = customerProfileRepository.findById(userId).orElseThrow { Exception("Customer profile not found") }
                val parts = profile.displayName?.split(" ", limit = 2) ?: listOf("", "")
                val firstName = parts.getOrNull(0) ?: ""
                val lastName = parts.getOrNull(1) ?: ""
                com.thecode007.turboxpress.dto.CustomerProfileResponseDto(
                    firstName = firstName,
                    lastName = lastName,
                    profilePicUrl = profile.profilePictureUrl
                )
            }
            "COURIER" -> {
                val profile = driverProfileRepository.findById(userId).orElseThrow { Exception("Driver profile not found") }
                val parts = profile.displayName?.split(" ", limit = 2) ?: listOf("", "")
                val firstName = parts.getOrNull(0) ?: ""
                val lastName = parts.getOrNull(1) ?: ""
                com.thecode007.turboxpress.dto.DriverProfileResponseDto(
                    firstName = firstName,
                    lastName = lastName,
                    nationality = "Lebanese", // Defaulting to Lebanese as requested by app design previously
                    profilePicUrl = profile.profilePictureUrl,
                    document1Url = profile.idDocumentUrl,
                    document2Url = profile.criminalRecordUrl
                )
            }
            "MERCHANT" -> {
                val profile = ownerProfileRepository.findById(userId).orElseThrow { Exception("Owner profile not found") }
                com.thecode007.turboxpress.dto.OwnerProfileResponseDto(
                    businessName = profile.businessName ?: "",
                    profilePicUrl = profile.profilePictureUrl
                )
            }
            else -> throw IllegalArgumentException("Invalid role")
        }
    }

    @Transactional
    fun uploadDocuments(
        userId: UUID,
        role: String,
        firstName: String,
        lastName: String,
        profilePic: MultipartFile?,
        doc1: MultipartFile?,
        doc2: MultipartFile?,
        additionalData: Map<String, String>
    ) {
        val normalizedRole = role.uppercase()
        val displayName = "$firstName $lastName"

        logger.info("Processing $normalizedRole profile update for user $userId")

        when (normalizedRole) {
            "CUSTOMER" -> {
                val profile = customerProfileRepository.findById(userId).orElseThrow { Exception("Customer profile not found") }
                profile.displayName = displayName
                
                profilePic?.let {
                    logger.info("Uploading profile picture for customer $userId")
                    val url = mediaService.uploadProfilePicture(it)
                    profile.profilePictureUrl = url
                }

                // Save the location label sent from the mobile sign-up form
                additionalData["location"]?.takeIf { it.isNotBlank() }?.let { loc ->
                    logger.info("Saving location label for customer $userId: $loc")
                    profile.defaultAddressLabel = loc
                }

                customerProfileRepository.save(profile)
                logger.info("Customer profile updated for $userId")
            }
            "COURIER" -> {
                val profile = driverProfileRepository.findById(userId).orElseThrow { Exception("Driver profile not found") }
                profile.displayName = displayName
                
                profilePic?.let {
                    logger.info("Uploading profile picture for driver $userId")
                    val url = mediaService.uploadProfilePicture(it)
                    profile.profilePictureUrl = url
                }
                
                doc1?.let {
                    logger.info("Uploading ID document for driver $userId")
                    val url = mediaService.uploadProfilePicture(it)
                    profile.idDocumentUrl = url
                }
                
                doc2?.let {
                    logger.info("Uploading criminal record document for driver $userId")
                    val url = mediaService.uploadProfilePicture(it)
                    profile.criminalRecordUrl = url
                }
                
                profile.verificationStatus = VerificationStatus.PENDING
                profile.goOffline()
                driverLocationService.evictPresence(userId)
                driverProfileRepository.save(profile)
                logger.info("Driver profile submitted for verification for $userId")
            }
            "MERCHANT" -> {
                val profile = ownerProfileRepository.findById(userId).orElseThrow { Exception("Owner profile not found") }
                profile.businessName = additionalData["restaurantName"] ?: displayName
                profile.locationDescription = additionalData["locationDescription"]

                // Save the coordinate/address string picked from the map
                additionalData["location"]?.takeIf { it.isNotBlank() }?.let { loc ->
                    logger.info("Saving restaurant location for merchant $userId: $loc")
                    profile.restaurantLocation = loc
                }
                
                profilePic?.let {
                    logger.info("Uploading profile picture for merchant $userId")
                    val url = mediaService.uploadProfilePicture(it)
                    profile.profilePictureUrl = url
                }
                
                doc1?.let {
                    logger.info("Uploading business ID document for merchant $userId")
                    val url = mediaService.uploadProfilePicture(it)
                    profile.idDocumentUrl = url
                }
                
                doc2?.let {
                    logger.info("Uploading business license document for merchant $userId")
                    val url = mediaService.uploadProfilePicture(it)
                    profile.criminalRecordUrl = url
                }
                
                profile.verificationStatus = VerificationStatus.PENDING
                ownerProfileRepository.save(profile)
                logger.info("Merchant profile submitted for verification for $userId")
            }
        }
    }

    @Transactional
    fun getOnlineStatus(userId: UUID): String {
        val profile = driverProfileRepository.findById(userId).orElse(null)
            ?: return "OFFLINE"

        val cutoff = java.time.Instant.now().minusSeconds(staleThresholdSeconds)
        if (!profile.isEffectivelyOnline(cutoff)) {
            if (profile.onlineStatus == com.thecode007.turboxpress.entity.OnlineStatus.ONLINE) {
                profile.goOffline()
                driverProfileRepository.save(profile)
                driverLocationService.evictPresence(userId)
            }
            return "OFFLINE"
        }

        driverLocationService.recordHeartbeat(userId)
        return profile.onlineStatus.name
    }

    @Transactional
    fun updateOnlineStatus(userId: UUID, status: String) {
        val profile = driverProfileRepository.findByUserIdWithUser(userId)
            .orElseThrow { com.thecode007.turboxpress.exception.ResourceNotFoundException("Driver profile not found") }
        val cutoff = java.time.Instant.now().minusSeconds(staleThresholdSeconds)
        val wasEffectivelyOnline = profile.isEffectivelyOnline(cutoff)
        val targetStatus = com.thecode007.turboxpress.entity.OnlineStatus.fromString(status)

        when (targetStatus) {
            com.thecode007.turboxpress.entity.OnlineStatus.ONLINE -> {
                profile.goOnline()
                driverProfileRepository.save(profile)
                driverLocationService.recordHeartbeat(userId)
                if (!wasEffectivelyOnline) {
                    driverOnlineTrackingService.onDriverGoOnline(userId)
                    logger.info("Updated online status to ONLINE for driver $userId")
                    orderEventBroadcaster.broadcast(
                        type = "DRIVER_STATUS_CHANGED",
                        orderId = 0L,
                        status = "ONLINE",
                        driverName = profile.displayName ?: profile.user.fullName
                    )
                    orderService.broadcastNextPendingOrder()
                }
            }
            com.thecode007.turboxpress.entity.OnlineStatus.OFFLINE -> {
                val wasMarkedOnline = profile.onlineStatus == com.thecode007.turboxpress.entity.OnlineStatus.ONLINE
                profile.goOffline()
                driverProfileRepository.save(profile)
                driverLocationService.evictPresence(userId)
                driverOnlineTrackingService.onDriverGoOffline(userId)
                if (wasMarkedOnline || wasEffectivelyOnline) {
                    logger.info("Updated online status to OFFLINE for driver $userId")
                    orderEventBroadcaster.broadcast(
                        type = "DRIVER_STATUS_CHANGED",
                        orderId = 0L,
                        status = "OFFLINE",
                        driverName = profile.displayName ?: profile.user.fullName
                    )
                }
            }
        }
    }

    @Transactional
    fun updateLanguage(userId: UUID, lang: String) {
        val user = userRepository.findById(userId)
            .orElseThrow { Exception("User not found") }
        user.preferredLanguage = lang.lowercase()
        userRepository.save(user)
        logger.info("Updated language preference to $lang for user $userId")
    }

    @Transactional
    fun deleteDriverAccount(userId: UUID) {
        val user = userRepository.findById(userId)
            .orElseThrow { Exception("User not found") }
        user.isActive = false
        userRepository.save(user)
        logger.info("Deactivated user account $userId to block access.")

        driverProfileRepository.findById(userId).ifPresent { profile ->
            profile.profilePictureUrl?.let { mediaService.deleteProfilePicture(it) }
            profile.idDocumentUrl?.let { mediaService.deleteProfilePicture(it) }
            profile.criminalRecordUrl?.let { mediaService.deleteProfilePicture(it) }

            profile.profilePictureUrl = null
            profile.idDocumentUrl = null
            profile.criminalRecordUrl = null
            profile.verificationStatus = VerificationStatus.REJECTED
            profile.goOffline()
            driverLocationService.evictPresence(userId)

            driverProfileRepository.save(profile)
            logger.info("Deleted driver files and reset verification status for driver $userId.")
        }
    }
}
