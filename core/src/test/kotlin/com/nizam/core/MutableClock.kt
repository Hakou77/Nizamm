package com.nizam.core

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** Test clock: every timing rule in the enforcer is verified without waiting a second. */
class MutableClock(
    private var current: Instant,
    private val zone: ZoneId = ZoneId.of("Africa/Algiers"),
) : Clock() {
    override fun getZone(): ZoneId = zone
    override fun withZone(zone: ZoneId): Clock = MutableClock(current, zone)
    override fun instant(): Instant = current
    fun advance(by: Duration) { current = current.plus(by) }
    fun set(to: Instant) { current = to }
}
