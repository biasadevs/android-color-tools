pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); mavenCentral() } }
rootProject.name = "AndroidColorTools"
include(":batteryview", ":zoomfix", ":quietshade", ":widthkeeper")
