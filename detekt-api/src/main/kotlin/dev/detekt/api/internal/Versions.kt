package dev.detekt.api.internal

import dev.detekt.detekt_api.BuildConfig

/**
 * Returns the bundled detekt version.
 */
fun whichDetekt(): String = BuildConfig.DETEKT_VERSION
