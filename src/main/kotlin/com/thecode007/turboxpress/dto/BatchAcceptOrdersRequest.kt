package com.thecode007.turboxpress.dto

data class BatchAcceptOrdersRequest(
    val orderIds: List<Long> = emptyList()
)
