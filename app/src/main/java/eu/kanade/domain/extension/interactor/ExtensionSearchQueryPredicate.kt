package eu.kanade.domain.extension.interactor

import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.source.online.HttpSource

fun extensionSearchQueryPredicate(
    query: String,
    installedSourceUrl: (eu.kanade.tachiyomi.source.Source) -> String? = { (it as? HttpSource)?.getHomeUrl() },
): (Extension) -> Boolean {
    val subqueries = query.split(",")
        .map { it.trim() }
        .filterNot { it.isBlank() }

    if (subqueries.isEmpty()) return { true }

    return { extension ->
        subqueries.any { subquery ->
            if (extension.name.contains(subquery, ignoreCase = true)) return@any true

            when (extension) {
                is Extension.Loaded -> extension.sources.any { source ->
                    source.name.contains(subquery, ignoreCase = true) ||
                        installedSourceUrl(source)?.contains(subquery, ignoreCase = true) == true ||
                        source.id == subquery.toLongOrNull()
                }

                is Extension.Available -> extension.sources.any {
                    it.name.contains(subquery, ignoreCase = true) ||
                        it.baseUrl.contains(subquery, ignoreCase = true) ||
                        it.id == subquery.toLongOrNull()
                }

                else -> false
            }
        }
    }
}
