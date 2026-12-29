stonecutter active "k2-5-20"

tasks.register("runWithArgsFile") {
    dependsOn(":detekt-cli:${kotlinReleases().last().node}:runWithArgsFile")
}
