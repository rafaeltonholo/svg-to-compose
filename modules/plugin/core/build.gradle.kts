plugins {
    alias(libs.plugins.dev.tonholo.s2c.conventions.kmp)
    alias(libs.plugins.dev.tonholo.s2c.conventions.testing)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(projects.svgToCompose)
            api(libs.com.squareup.okio)
        }

        commonTest.dependencies {
            implementation(libs.com.squareup.okio.fakefilesystem)
        }
    }
}

buildConfig {
    packageName("dev.tonholo.s2c.plugin.core.config")
}

mavenPublishing {
    pom {
        name.set("SVG/XML to Compose Plugin Core")
        description.set(
            "Shared processor configuration, validation, and ParserConfig mapping for SVG-to-Compose plugins.",
        )
    }
}
