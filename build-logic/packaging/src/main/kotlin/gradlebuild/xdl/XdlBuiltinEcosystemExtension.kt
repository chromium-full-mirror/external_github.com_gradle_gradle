/*
 * Copyright 2026 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package gradlebuild.xdl

import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property

/**
 * Configures the manifests for a built-in XDL ecosystem plugin module.
 *
 * A built-in ecosystem's plugin is applied by id (a distribution plugin), so its jar never lands on
 * the settings plugin classpath — instead the distribution's companion modules manifest (in
 * `gradle-runtime-api-info`) maps its plugin ids to the ecosystem's PUBLISHED schema library, and
 * core plugin resolution injects that library into the settings classpath resolution (served at the
 * distribution version by the image-embedded Maven repository). One entry is written per plugin
 * carrier in the module (the ids come from the `.xdl` file names, so there is nothing to declare
 * here). See `platforms/dsl/docs/xdl/builtin-ecosystem-schemas.md`.
 */
interface XdlBuiltinEcosystemExtension {

    /**
     * The published schema library module(s) of this ecosystem (`org.gradle` artifactIds; a module
     * name doubles as the distribution module name). Defaults to the carrier's lib sibling
     * (`gradle-${project.name}` minus the `-plugin` suffix); override to point at dedicated
     * schema-only modules. Transitive schema libraries (e.g. the common ecosystem) need no entry —
     * they arrive through the published metadata.
     */
    val schemaModules: ListProperty<String>

    /**
     * The `org.gradle` package every carrier of this module goes in, so a built-in carrier lands in
     * its ecosystem's namespace rather than a derived third-party package. Set it to the package of
     * the ecosystem's reactions (e.g. `org.gradle.xdl.ecosystem.plugindev`). The carrier's simple
     * name is still derived from the plugin id (`CarrierNaming`), so `declarative-plugins` gives
     * `DeclarativePluginsPlugin`. The same value feeds the generator and the manifest, so the two
     * cannot disagree. See `platforms/dsl/docs/xdl/carrier-packages.md`.
     */
    val carrierPackage: Property<String>
}
