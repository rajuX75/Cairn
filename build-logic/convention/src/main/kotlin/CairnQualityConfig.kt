import dev.detekt.gradle.extensions.DetektExtension
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.withType
import org.jlleitschuh.gradle.ktlint.KtlintExtension
import org.jlleitschuh.gradle.ktlint.tasks.BaseKtLintCheckTask

internal val Project.libs: VersionCatalog
    get() = extensions.getByType<VersionCatalogsExtension>().named("libs")

internal fun Project.configureCairnQuality() {
    pluginManager.apply("org.jlleitschuh.gradle.ktlint")
    pluginManager.apply("dev.detekt")

    extensions.configure<KtlintExtension> {
        android.set(true)
        ignoreFailures.set(false)
        filter {
            exclude("**/generated/**")
            exclude("**/build/**")
            exclude { element -> element.file.path.contains("/third_party/") }
        }
    }

    afterEvaluate {
        tasks.withType<org.gradle.api.tasks.SourceTask>()
            .matching { it.name.contains("ktlint", ignoreCase = true) }
            .configureEach {
                if (name.contains("KotlinScript", ignoreCase = true)) {
                    setSource(
                        fileTree(".") {
                            include("*.gradle.kts")
                        },
                    )
                } else {
                    setSource(
                        fileTree("src") {
                            include(
                                "main/kotlin/**/*.kt",
                                "main/java/**/*.kt",
                                "test/kotlin/**/*.kt",
                                "test/java/**/*.kt",
                                "androidTest/kotlin/**/*.kt",
                                "androidTest/java/**/*.kt",
                            )
                            exclude("**/third_party/**", "**/generated/**", "**/build/**")
                        },
                    )
                }
            }
    }

    extensions.configure<DetektExtension> {
        buildUponDefaultConfig.set(true)
        allRules.set(false)
        parallel.set(true)
        config.setFrom(rootProject.file("config/detekt/detekt.yml"))
        source.setFrom(files("src/main/java", "src/main/kotlin"))
    }
}
