package com.deradoesstuff.wanderlens.core.sensor

/**
 * Which platform sensor produced a heading.
 *
 * [UNAVAILABLE] is a real value, not an error: a device without a magnetometer has no absolute
 * north, and the UI must say so instead of inventing a direction.
 */
enum class HeadingSource {
    /** `Sensor.TYPE_ROTATION_VECTOR`: the platform's fused accelerometer + magnetometer + gyroscope sensor. */
    ROTATION_VECTOR,

    /** Fallback built from `TYPE_ACCELEROMETER` + `TYPE_MAGNETIC_FIELD` when no rotation vector exists. */
    ACCELEROMETER_MAGNETOMETER,

    /** No sensor combination on this device can produce an absolute heading. */
    UNAVAILABLE,
}

/** Whether the device can currently produce headings at all. */
enum class HeadingAvailability {
    AVAILABLE,
    UNAVAILABLE,
}

/**
 * Confidence reported by the sensor framework for the latest reading.
 *
 * Mapped from `SensorManager.SENSOR_STATUS_*` in the data layer so this contract stays
 * framework-free and the reliability rule is unit-tested.
 */
enum class HeadingAccuracy {
    HIGH,
    MEDIUM,
    LOW,
    UNRELIABLE,
    UNKNOWN,
}
