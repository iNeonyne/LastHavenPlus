package com.neonyne.build

import java.io.Serializable
import org.gradle.api.Transformer
import org.gradle.api.artifacts.Configuration
import org.gradle.api.artifacts.component.ModuleComponentIdentifier

/** Converts a configuration's resolved graph into plain, serializable coordinates. */
class ResolvedModuleCoordinates : Transformer<List<String>, Configuration>, Serializable {
  override fun transform(configuration: Configuration): List<String> =
    configuration.incoming.resolutionResult.allComponents
      .mapNotNull { component ->
        val module = component.id as? ModuleComponentIdentifier ?: return@mapNotNull null
        "${module.group}:${module.module}:${module.version}"
      }
      .sorted()
}
