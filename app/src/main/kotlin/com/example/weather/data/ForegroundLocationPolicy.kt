package com.example.weather.data

/**
 * Policy object that defines the criteria for accepting a location fix
 * and for applying an asynchronous location result.
 *
 * This object is intentionally free of any Android framework imports so
 * that it can be unit-tested on the JVM without Robolectric or an
 * emulator.
 */
object ForegroundLocationPolicy {

    /**
     * Maximum acceptable horizontal accuracy, in meters.
     *
     * Any location whose reported accuracy exceeds this threshold is
     * considered too imprecise for weather use and will be rejected.
     */
    const val MAX_ACCURACY_METERS: Float = 25000f

    /**
     * Maximum acceptable age of a cached / last-known location, in
     * milliseconds.
     *
     * Locations older than this are considered stale and will be
     * rejected so that the caller is forced to obtain a fresh fix.
     */
    const val MAX_AGE_MILLIS: Long = 120000L

    /**
     * Maximum time, in milliseconds, that the caller is willing to wait
     * for a fresh location before giving up.
     *
     * This constant is exposed for consumers of the policy (e.g. a
     * repository that orchestrates location requests) and is not used
     * inside this object itself.
     */
    const val MAX_LOCATION_WAIT_MILLIS: Long = 15000L

    /**
     * Returns `true` when the supplied location sample is reasonable
     * enough to be used by the application, and `false` otherwise.
     *
     * A sample is considered reasonable when **all** of the following
     * hold:
     *
     *  - [latitude] is finite and within `[-90.0, 90.0]`.
     *  - [longitude] is finite and within `[-180.0, 180.0]`.
     *  - [accuracyMeters] is finite, strictly greater than zero, and
     *    less than or equal to [MAX_ACCURACY_METERS].
     *  - [ageMillis] is non-negative and less than or equal to
     *    [MAX_AGE_MILLIS].
     *
     * @param latitude      the latitude component of the fix, in degrees.
     * @param longitude     the longitude component of the fix, in degrees.
     * @param accuracyMeters the radius of uncertainty of the fix, in meters.
     * @param ageMillis     how old the fix is, in milliseconds, as reported
     *                      by the location provider.
     * @return `true` if the fix passes every sanity check, `false` otherwise.
     */
    fun isReasonable(
        latitude: Double,
        longitude: Double,
        accuracyMeters: Float,
        ageMillis: Long,
    ): Boolean {
        // --- Coordinate sanity -------------------------------------------------
        if (!latitude.isFinite()) return false
        if (latitude < -90.0 || latitude > 90.0) return false

        if (!longitude.isFinite()) return false
        if (longitude < -180.0 || longitude > 180.0) return false

        // --- Accuracy sanity ---------------------------------------------------
        if (!accuracyMeters.isFinite()) return false
        if (accuracyMeters <= 0f) return false
        if (accuracyMeters > MAX_ACCURACY_METERS) return false

        // --- Age sanity --------------------------------------------------------
        if (ageMillis < 0L) return false
        if (ageMillis > MAX_AGE_MILLIS) return false

        return true
    }

    /**
     * Determines whether an asynchronous location result should be
     * applied to the UI / domain layer.
     *
     * The result is applicable only when **both** of the following are
     * true:
     *
     *  1. [requestToken] is exactly equal to [activeToken] — i.e. the
     *     result belongs to the most recent request and has not been
     *     superseded by a newer one.
     *  2. [appInForeground] is `true` — the application is currently in
     *     the foreground and is allowed to consume location updates.
     *
     * @param requestToken   the token that was stamped on the request
     *                       that produced this result.
     * @param activeToken    the token of the currently active request.
     * @param appInForeground whether the application is in the foreground.
     * @return `true` if the result should be applied, `false` otherwise.
     */
    fun canApplyResult(
        requestToken: Long,
        activeToken: Long,
        appInForeground: Boolean,
    ): Boolean {
        return requestToken == activeToken && appInForeground
    }
}