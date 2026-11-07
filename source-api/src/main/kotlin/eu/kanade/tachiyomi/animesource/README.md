# Aniyomi source API provenance

Ported from `aniyomiorg/aniyomi` commit `97414446b8a95994c72dd33c41c971a89d4d25b8`, from `source-api/src/commonMain/kotlin/eu/kanade/tachiyomi/animesource`, under Apache 2.0. Copyright remains with the Aniyomi, Mihon, and Tachiyomi contributors; see the root LICENSE.

Local changes: Android-only `PreferenceScreen` typealias, unsupported-operation defaults replacing recursive catalog methods, and scoped response closing in the HTTP adapter. Preserve JVM package names, method signatures, legacy constructors, and consumer ProGuard rules: installed extension APKs link against this API.
