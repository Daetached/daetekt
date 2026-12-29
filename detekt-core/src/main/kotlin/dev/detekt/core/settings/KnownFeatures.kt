package dev.detekt.core.settings

import org.jetbrains.kotlin.config.LanguageFeature
import org.jetbrains.kotlin.config.LanguageVersionSettings
import java.util.EnumMap

/** Works out once which language features are on. Kotlin asks for them again with every call that it resolves. */
internal class KnownFeatures(original: LanguageVersionSettings) : LanguageVersionSettings by original {
    private val states = LanguageFeature.entries.associateWithTo(
        EnumMap<LanguageFeature, LanguageFeature.State>(LanguageFeature::class.java),
        original::getFeatureSupport
    )

    override fun getFeatureSupport(feature: LanguageFeature): LanguageFeature.State = states.getValue(feature)

    override fun supportsFeature(feature: LanguageFeature): Boolean =
        getFeatureSupport(feature) == LanguageFeature.State.ENABLED
}
