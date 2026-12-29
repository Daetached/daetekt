object Versions {

    const val DETEKT: String = "2.2.0"
    const val SNAPSHOT_NAME: String = "main"

    private val isSnapshot: Boolean
        get() = System.getProperty("snapshot")?.toBoolean() == true

    fun currentOrSnapshot(): String {
        if (isSnapshot) {
            return "$SNAPSHOT_NAME-SNAPSHOT"
        }
        return DETEKT
    }

    fun engine(release: KotlinRelease): String {
        if (isSnapshot) {
            return "$SNAPSHOT_NAME-dae.${release.number}-SNAPSHOT"
        }
        return "$DETEKT-dae.${release.number}"
    }
}
