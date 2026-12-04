package com.kwentako.app.domain.logic

object DeliveryCostCalculator {
    /**
     * Net delivery cost = costs recorded for a sale's delivery (e.g. gas) − delivery fee charged.
     * Negative means the fee more than covered it.
     */
    fun netDeliveryCost(deliveryCosts: Long, deliveryFeeCharged: Long): Long = deliveryCosts - deliveryFeeCharged
}
