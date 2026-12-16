# XDL plugin carrier packages

> **Status:** design. Tracks gradle-private #5732. Targets 9.10.0 RC1, after the XDL integration
> (gradle/gradle#40040) merges and **before** the first release ships the carrier naming rule. The
> rule is visible to plugin authors — in their generated sources, their `gradlePlugin`
> registrations and the agent skills — so it must settle before it ships. This document is the
> design; §9.3c of [`gradle-scripting-language.md`](gradle-scripting-language.md) links here and
> states the rule that the code meets once this lands.

## 1. Context

`:xdl-plugins` generates, for each plugin descriptor `<plugin-id>.xdl`, a **carrier**: a
`Plugin<Settings>` class whose `apply` does nothing and whose annotations (`@PluginDefaults`,
`@BindReaction`) hold what a consuming build reads from the plugin (§9.3c). Two paths compute a
carrier's fully-qualified name **from the plugin id alone**, and must agree without reading each
other's output:

- **codegen** — `CarrierGenerator` / `CarrierNaming`, driven by `CodegenFiles.generate`, writes the
  carrier `.java`;
- **registration** — `PluginRegistrationsSource` names the carrier as a plugin's
  `implementation-class` when the descriptor declares no explicit `implementationClass`.

Today both compute `xdl.generated.plugins.<Name>Plugin`, where `<Name>` joins the id's segments
(split on `.`, `-`, `_`), each initial-capped: `com.example.foo` → `xdl.generated.plugins.ComExampleFooPlugin`.
Gradle's own built-in carriers and third-party carriers use the same rule.

The naming rule actually lives in **three** independent copies, which must agree:

- `CarrierNaming` (production, `:xdl-plugins`) — used by `CarrierGenerator` and
  `PluginRegistrationsSource`;
- `GenerateXdlCarrierManifests.carrierFqn` (build-logic) — a **hand-rolled re-implementation** of the
  same split/PascalCase/package rule, because build-logic cannot depend on the `:xdl-plugins` project.

In the distribution build, `GenerateXdlSources` writes the carrier `.java` (by calling
`CodegenFiles.generate`, which goes through `CarrierNaming`), while `GenerateXdlCarrierManifests`
writes the descriptor's `implementation-class` from its own copy — so the package and the simple name
are each derived more than once.

### The two problems (from #5732)

1. **Gradle's built-in carrier is not under `org.gradle`.** The plugin-development ecosystem ships
   `xdl.generated.plugins.DeclarativePluginsPlugin` in `lib/plugins`. It is the only non-`org.gradle`
   class in `lib/api/gradle-public-api-legacy` (the ABI stubs Kotlin DSL scripts compile against),
   and it adds `xdl/generated/plugins` to the relocation list of the generated `gradleApi()` jar
   (`api-relocated.txt`).
2. **All third-party carriers share one package, across plugin jars**, and two distinct ids can map
   to one carrier class — e.g. `a.b` and `a-b` both give `xdl.generated.plugins.ABPlugin` (the `TODO`
   in `CarrierNaming`). A consuming build that applies two colliding plugins then loads one class for
   two ids and silently loses one plugin's annotations.

## 2. Goals and non-goals

**Goals**

- Move Gradle's built-in carriers into an `org.gradle` package, driven by a single build-logic
  setting so the two distribution tasks cannot disagree.
- Derive a third-party carrier's package from its plugin id, so carriers are grouped per author/jar
  rather than pooled in one shared package, while codegen and registration still compute the same
  name from the id alone.
- Keep the mapping a pure function of the plugin id (no cross-task or cross-jar coordination).

**Non-goals**

- Backwards compatibility with the pre-9.10 `xdl.generated.plugins` names. Nothing has shipped; this
  changes the rule before the first release that would carry it.
- Readable packages for ids with `-`, keywords or leading digits. We prioritise injectivity
  (distinct ids → distinct carriers) over aesthetics; such ids get `$`-escaped packages (§4.3).

## 3. Built-in carriers

### Decision

A built-in ecosystem module declares **one carrier package** for the whole module. Codegen writes
its carriers there; the manifest task binds the descriptors to classes there. The built-in carrier's
**simple name keeps today's full-id rule** (segments joined and initial-capped, `+ "Plugin"`), so
the plugin-development plugin id `declarative-plugins` yields `DeclarativePluginsPlugin`.

Result: `org.gradle.xdl.ecosystem.plugindev.DeclarativePluginsPlugin`.

### Mechanism — one setting, two tasks

- **`CodegenFiles.generate` gains an overload** with a nullable `carrierPackage: String`:
  - `carrierPackage == null` → third-party rule (§4): derive the package from each descriptor's id.
  - `carrierPackage != null` → built-in override: all carriers of this run go in that package.

  The existing 5-arg signature stays and delegates to the 6-arg form with `carrierPackage = null`.
  The two call sites differ in how they reach it, so the delegation direction must be explicit:
  - `XdlCodegenTask.run()` (the external plugin's task) calls `CodegenFiles.generate` **directly,
    with named Kotlin arguments, at compile time**. It is always third-party, so it keeps calling the
    5-arg form (equivalently, the 6-arg form with `null`) — no behaviour change.
  - `GenerateXdlSourcesWorkAction.execute()` calls the entry point **reflectively**, via a
    `getMethod(...)` pinned to exactly the five `File`/`List` parameter types. This reflective pin is
    what forces the new overload to be *added* rather than the existing signature *changed*. The
    worker moves to the 6-arg `getMethod` **unconditionally** (the generator jar on the worker
    classpath is `:xdl-plugins` from the same build — no version skew, so no try/fallback reflection).

- **`XdlBuiltinEcosystemExtension` gains a `carrierPackage` property** (the single source for the
  *package*), defaulting to `org.gradle.xdl.ecosystem.<module>` and set to
  `org.gradle.xdl.ecosystem.plugindev` for the plugin-development module. The
  `gradlebuild.xdl-builtin-ecosystem` convention plugin already applies `gradlebuild.xdl-codegen`
  (which registers `xdlCodegen`/`GenerateXdlSources`) and registers `GenerateXdlCarrierManifests`,
  but it does not currently configure `GenerateXdlSources` at all. Threading `carrierPackage` through
  is therefore **new wiring**, not an edit of existing wiring:
  - a new input property on `GenerateXdlSources` **and** on its `GenerateXdlSourcesWorkAction.Parameters`,
    passed to the 6-arg `generate`;
  - **new** configuration of the `GenerateXdlSources` task in the convention plugin, setting that
    property from the extension;
  - `GenerateXdlCarrierManifests` reads the same property and computes `implementation-class` as
    `<carrierPackage>.<full-id-rule-name>` instead of its hard-coded `xdl.generated.plugins`.

  Both tasks reading one property keeps the **package** aligned. The **simple name**, however, is
  still derived independently in two places with no shared code: `CarrierNaming` (production) and
  `GenerateXdlCarrierManifests`'s hand-rolled rule (build-logic cannot depend on `:xdl-plugins`).
  That duplication survives this change and can still drift. What keeps them honest is an
  end-to-end assertion that the built-in carrier's manifest `implementation-class` equals the class
  codegen actually emits — the `DeclarativePluginsDistributionIntegrationTest`s are the natural home
  for it (§6); if they do not already assert the exact FQN end-to-end, this change should make them.

### Done when

- The built-in carrier is `org.gradle.xdl.ecosystem.plugindev.DeclarativePluginsPlugin` in the
  distribution.
- `api-relocated.txt` holds no `xdl/generated/plugins`, and `lib/api/gradle-public-api-legacy` holds
  only `org.gradle` classes.

## 4. Third-party carriers

The four questions #5732 leaves open, each with the options considered and the decision.

### 4.1 How a plugin id maps to a Java package

**Options considered**

- **A — Package mirrors the id (chosen).** The carrier package is the plugin id as a package path
  (segments sanitised, §4.2), plus a reserved marker segment (§4.2). Author-grouped; mirrors how the
  built-in carrier sits in its own `org.gradle.xdl.ecosystem.plugindev` namespace.
- **B — Reserved root + id subpackage.** A single fixed root (e.g. `org.gradle.xdl.carriers`) with
  the id beneath it. One root is easy to relocate and exclude from the reserved-package check, but it
  keeps every carrier under one Gradle-owned root rather than the author's namespace.
- **C — Flat package, unique class name.** Keep one shared package; make only the class name unique.
  Rejected: it does not solve problem #2 (carriers still share one package across jars).

**Decision: A.** `com.example.foo` → package `com.example.foo.xdl`.

### 4.2 The marker segment and the reserved-package check

A descriptor's id is usually also the author's own package root, so a carrier placed *directly* in
the id package would sit among the author's classes. A **marker segment** separates them.

**Options considered**

- **A — single `.xdl` suffix (chosen):** `com.example.foo.xdl`. Short, ecosystem-branded, and
  consistent with the built-in carrier's `xdl` segment.
- **B — single `.generated` suffix:** more self-describing, but `generated` is a likelier real
  sub-package name.
- **C — two-segment `.xdl.generated`:** most defensive, longest.
- **D — no marker:** shortest, highest risk of clashing with the author's own classes.

**Decision: A.** Append one `xdl` segment after the (sanitised) id.

**Reserved-package check.** `checkCarrierPathsAreFree` in `Codegen.kt` stays an **exact-path** check:
a schema may not generate a facade at a carrier's exact path. No whole-package reservation is needed
— the marker already keeps carriers clear of author code, and the check backstops the exact carrier
file. Its message updates to name the specific carrier path (and drops the single reserved-package
constant).

### 4.3 Segment sanitisation

Each id segment must become a legal Java package identifier. Plugin ids allow ASCII alphanumerics,
`.`, `_`, `-`; a segment may contain `-`, start with a digit, or be a Java keyword.

**Options considered**

- **A — provably-injective escaping (chosen):** distinct ids never map to the same carrier, fully
  meeting the issue's done-when, at the cost of visibly escaped packages for ids with `-`, keywords
  or leading digits.
- **B — simple `-`→`_` replacement:** readable packages for the common case, but not injective —
  `a-b` and `a_b` collide, and leading-digit / keyword segments emit uncompilable Java. Rejected.

**Decision: A — a delineated `$`-marker escaping.** `$` is a legal Java identifier character that can
**never** appear in a plugin id (the id alphabet is `[A-Za-z0-9._-]`), so it serves as an unambiguous
escape introducer. Each marker is `$<code>$` — bracketed by `$` on both sides so it is
self-delimiting — applied per segment:

- `-` → `$h$` (hyphen). Applied to every `-` in the segment.
- A segment that is a **Java reserved keyword** (or a `true`/`false`/`null` literal, or the reserved
  lone `_`) is prefixed with `$k$` (keyword).
- A segment that **starts with a digit** is prefixed with `$n$` (number).
- `_` is left unchanged (it is a legal identifier character and needs no escape).

Segments are escaped independently, then rejoined with `.`, so `.` stays the package separator.

**Injectivity.** The output alphabet is `[A-Za-z0-9_$]`, and every `$` in the output belongs to a
3-character `$<code>$` marker (the code is a single letter). No literal character is ever `$`, so the
transform is reversible — and therefore injective. Two distinct plugin ids can never produce the same
carrier FQN. (A keyword never contains `-` or starts with a digit, so the three rules never conflict;
a segment starting with `-` becomes `$h$…`, needing no keyword/digit prefix. Escaping is per segment
and `.` is never emitted or consumed, so the per-segment property composes over the rejoined path.)

**Premise: the id alphabet.** Injectivity (and legality) rests on the plugin id containing only
`[A-Za-z0-9._-]`, i.e. **never `$`**. Gradle's `DefaultPluginId` enforces this, but the XDL path does
**not** reach it: `PluginDescriptor.pluginIdOf` (`PluginDescriptor.kt:70`) derives the id by stripping
`.xdl` from the descriptor's file name, with no validation. A file name containing `$` (or any
out-of-alphabet character) would break the premise and could yield an illegal or colliding carrier.
The implementation must therefore **establish this premise**: validate the descriptor-derived id
against the plugin-id grammar and raise a located codegen error otherwise (the `classRefProblem` /
`JavaNames` machinery in `Codegen.kt` is the natural home), rather than assuming `CarrierNaming`
receives a clean id.

**Examples**

| segment     | escaped       | why                         |
|-------------|---------------|-----------------------------|
| `foo`       | `foo`         | already legal               |
| `foo-bar`   | `foo$h$bar`   | hyphen                      |
| `a_b`       | `a_b`         | underscore unchanged        |
| `int`       | `$k$int`      | keyword                     |
| `9to5`      | `$n$9to5`     | leading digit               |
| `9-5`       | `$n$9$h$5`    | leading digit **and** hyphen |
| `a-b` vs `a_b` | `a$h$b` vs `a_b` | **no longer collide**   |

**Letter case.** Case is preserved, so `com.example.Foo` and `com.example.foo` give JVM-distinct
packages. Within a single project two case-only-differing ids are already impossible — their
descriptor file names `<id>.xdl` collide on a case-insensitive filesystem (macOS/Windows) before
codegen runs — so the only residual is across separate jars, where classes stay case-distinct. This
is a filesystem-path consideration, not a collision of the naming function itself (§5).

### 4.4 The carrier's simple class name

**Options considered**

- **A — fixed `GeneratedPlugin`:** the same name in every carrier package; sidesteps every
  last-segment edge case, but tells a reader nothing about which plugin a stack frame belongs to.
- **B — last segment, e.g. `FooPlugin` (chosen):** more readable in generated sources and stack
  traces. The class name need not be unique — the derived package already is (§4.3) — so a lossy
  last-segment rule is fine; it only has to produce a *legal* Java identifier.
- **C — full-id name, e.g. `ComExampleFooPlugin`:** redundant with the package.
- **D — `Carrier`:** like A, names the concept.

**Decision: B.** The simple name is the id's last `.`-segment, split on `-`/`_` and PascalCased, plus
`Plugin`. So `com.example.foo` → `com.example.foo.xdl.FooPlugin`, and `a-b` → `a$h$b.xdl.ABPlugin`.

Because the name need not be injective, its edge cases are handled by simple sanitisation rather than
the `$`-marker escaping of §4.3:

- a **keyword** last segment becomes a legal class name once its first letter is capitalised
  (`int` → `IntPlugin`); no escape needed;
- a **`-` or `_`** in the last segment splits it (`foo-bar` → `FooBarPlugin`);
- a **leading-digit** last segment would start the class name with a digit, which Java forbids, so the
  name is prefixed with `_` (`9to5` → `_9to5Plugin`).

> Note the deliberate asymmetry with §3: **built-in** carriers keep the full-id simple-name rule
> (to land exactly on `DeclarativePluginsPlugin` per the issue's done-when), while **third-party**
> carriers use the last segment. For the only built-in id, `declarative-plugins` (no `.`), the two
> rules coincide — its last segment is the whole id — so unifying them later is low-risk (§8).

### 4.5 Plugin ids without a namespace (no `.`)

**Options considered**

- **A — uniform rule (chosen):** `greeting` → `greeting.xdl.GreetingPlugin`. The `.xdl` marker
  already makes a valid two-segment package, distinct from the author's own top-level `greeting`
  package. Consistent with every other id.
- **B — fixed synthetic root** for namespaceless ids: avoids a top-level package named like the id,
  at the cost of an inconsistent rule.
- **C — reject at build:** strictest; blocks legal (if discouraged) ids and diverges from how
  Gradle's own core plugins (`java`, `application`) are named.

**Decision: A.**

### 4.6 Mapping examples

| plugin id          | carrier FQN                                  |
|--------------------|----------------------------------------------|
| `com.example.foo`  | `com.example.foo.xdl.FooPlugin`              |
| `a.b`              | `a.b.xdl.BPlugin`                            |
| `a-b`              | `a$h$b.xdl.ABPlugin`                         |
| `a_b`              | `a_b.xdl.ABPlugin`                           |
| `com.foo-bar`      | `com.foo$h$bar.xdl.FooBarPlugin`             |
| `com.int.9to5`     | `com.$k$int.$n$9to5.xdl._9to5Plugin`         |
| `com.example.Foo`  | `com.example.Foo.xdl.FooPlugin`              |
| `greeting`         | `greeting.xdl.GreetingPlugin`                |
| *(built-in)* `declarative-plugins` | `org.gradle.xdl.ecosystem.plugindev.DeclarativePluginsPlugin` |

(`a-b` and `a_b` share the simple name `ABPlugin` but differ in package, so the FQNs stay distinct.)

## 5. Collisions and edge cases

The `$`-marker escaping (§4.3) is **injective**: distinct plugin ids always produce distinct carrier
FQNs. The #5732 done-when *"two distinct plugin ids no longer give the same carrier class"* is fully
met — the `a.b` vs `a-b` collision it names, the `a-b` vs `a_b` within-segment case, and the
case-only families are all resolved. Two *identical* ids across jars (a project descriptor `a.b`
beside a dependency `a.b`) are the intended sibling-replaces-dependency case, not a collision.

Escaping also removes the other failure mode: a leading-digit or keyword segment now produces a
**valid** Java package (`$n$9to5`, `$k$int`), so the carrier always compiles. There is no
uncompilable-Java gap and no need for a separate located-error check.

The one remaining consideration is **not** a collision of the naming function:

- **Case on case-insensitive filesystems.** `com.example.Foo` and `com.example.foo` are
  JVM-distinct packages, but their generated `.java` file paths collide on macOS/Windows. Within one
  project this is already impossible — the descriptor file names `<id>.xdl` collide on disk first —
  so the residual is only across separate jars, where the compiled classes stay case-distinct. No
  special handling; documented here for completeness.

## 6. Affected code, tests and docs

**Production (`platforms/dsl/xdl-plugins`)**

- `CarrierNaming` — new package derivation (`<escaped-id>.xdl` via the `$`-marker escaping),
  last-segment `<Name>Plugin` simple name for the derived path (`thirdPartySimpleName`), the built-in
  override path (`builtInSimpleName`), and the `pluginIdProblem` grammar guard; drop the `PACKAGE`
  constant and the old `carrierSimpleName`.
- `CarrierGenerator` — honour an optional carrier-package override; emit the new package/name.
- `Codegen.kt` — `checkCarrierPathsAreFree` message and exact-path behaviour; the duplicate-carrier
  error (and the `TODO` at `Codegen.generate` about an unlocated `IllegalStateException`).
- `CodegenFiles.generate` — the new `carrierPackage` overload (5-arg kept, delegating with `null`).
- `XdlGradlePlugin` — the doc comment at `XdlGradlePlugin.kt:67` cites
  `xdl.generated.plugins.ComExampleFooPlugin`; update it to the new rule.

**Build logic (`build-logic/packaging`)**

- `GenerateXdlSources` — a new carrier-package input property **and** a matching
  `GenerateXdlSourcesWorkAction.Parameters` property; the worker's reflective `getMethod` moves to the
  6-arg signature unconditionally and passes the value through.
- `GenerateXdlCarrierManifests` — read the configured package; compute `implementation-class` from
  it; drop the duplicated `xdl.generated.plugins` `carrierFqn`. (The simple-name rule stays
  hand-rolled here — see §3.)
- `XdlBuiltinEcosystemExtension` + `gradlebuild.xdl-builtin-ecosystem.gradle.kts` — add
  `carrierPackage` and add the new `GenerateXdlSources` task configuration that feeds it.

**Tests asserting carrier paths**

- `platforms/dsl/xdl-plugins`: `CarrierGeneratorSpec`, `CodegenFilesSpec`, `XdlGradlePluginSpec`,
  `XdlCodegenTaskSpec`, `CodegenGoldenSpec`, the `codegen-scenarios` resources, plus
  `DefaultsValidationSpec` / `PresetValidationSpec` where they assert the reserved package.
- `platforms/dsl/xdl-integ-tests`: `DeclarativePluginsDistributionIntegrationTest`,
  `DeclarativePluginsKotlinDistributionIntegrationTest`.
- `platforms/dsl/xdl-provider`: `PresetsFixture`.

New coverage to add:
- a unit test asserting the escaping is **injective and reversible** over the tricky cases (`a-b` vs
  `a_b`, keyword, leading-digit, `9-5`, multiple/leading/trailing hyphens) — a round-trip
  decode, or a distinctness assertion over a representative id set;
- a test that a descriptor id with an out-of-alphabet character (e.g. `$` in the file name) raises the
  located codegen error (§4.3 premise);
- an end-to-end assertion (in the `DeclarativePluginsDistributionIntegrationTest`s) that the built-in
  carrier's manifest `implementation-class` equals the class codegen emits (§3).

**Docs and skills**

- `gradle-scripting-language.md` §9.3c — restate the rule and link here.
- `platforms/dsl/xdl-plugins/README.md`.
- `xdl-gradle-plugin-authoring` skill references `plugin-descriptor.md` and `reactions.md`, plus the
  skill's example/eval files that mention `xdl.generated.plugins`. Note the eval at
  `evals.json:264-268` asserts the *semantics* ("the package codegen writes each plugin's generated
  carrier into"), which is false for third-party plugins after this change — it needs its expected
  answer rewritten, not just a string swap.

Note: `CarrierNaming` and `CodegenFiles` are in package `xdl.gradleplugin[.internal]`, **not**
`org.gradle.*`, so they are internal API — no `accepted-public-api-changes.json` entry is needed.

## 7. Done-when checklist (maps to #5732)

- [ ] Built-in carrier is `org.gradle.xdl.ecosystem.plugindev.DeclarativePluginsPlugin` in the
      distribution.
- [ ] `api-relocated.txt` holds no `xdl/generated/plugins`; `lib/api/gradle-public-api-legacy` holds
      only `org.gradle` classes.
- [ ] A third-party carrier is in a package derived from its id (`<escaped-id>.xdl.<Name>Plugin`).
- [ ] Two distinct ids no longer give the same carrier class — fully met, by the injective
      `$`-marker escaping (§4.3, §5).

## 8. Open questions

- Whether to unify the built-in (full-id) and third-party (last-segment) simple-name rules later.
  They already coincide for the only built-in id (`declarative-plugins` has no `.`), so a built-in
  could adopt the last-segment rule with no change to its carrier name.
- Whether the escaped packages (`foo$h$bar`, `$k$int`) are acceptable in author-visible generated
  sources and `gradlePlugin` registrations, or whether common ids deserve a cleaner rendering while
  keeping injectivity. The `$` renders unusually in some tooling (it is the JVM nested-class
  separator), though it is legal in package names.
