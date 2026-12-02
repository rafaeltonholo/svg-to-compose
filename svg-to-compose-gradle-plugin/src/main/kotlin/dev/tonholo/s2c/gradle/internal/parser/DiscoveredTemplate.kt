package dev.tonholo.s2c.gradle.internal.parser

import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import java.io.File

/**
 * Task input for a template found by auto-discovery.
 *
 * @property file The discovered `s2c.template.toml` file.
 */
internal class DiscoveredTemplate(
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    val file: File,
)
