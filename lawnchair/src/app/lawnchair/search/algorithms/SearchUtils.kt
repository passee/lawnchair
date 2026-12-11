package app.lawnchair.search.algorithms

import android.content.Context
import android.content.pm.ShortcutInfo
import app.lawnchair.launcher
import app.lawnchair.ui.preferences.components.HiddenAppsInSearch
import com.android.launcher3.model.data.AppInfo
import com.android.launcher3.popup.PopupPopulator
import com.android.launcher3.search.StringMatcherUtility
import com.android.launcher3.shortcuts.ShortcutRequest
import java.util.Locale
import me.xdrop.fuzzywuzzy.FuzzySearch
import me.xdrop.fuzzywuzzy.algorithms.WeightedRatio

object SearchUtils {
    fun normalSearch(apps: List<AppInfo>, query: String, maxResultsCount: Int, hiddenApps: Set<String>, hiddenAppsInSearch: String): List<AppInfo> {
        // Do an intersection of the words in the query and each title, and filter out all the
        // apps that don't match all of the words in the query.
        val queryTextLower = query.lowercase(Locale.getDefault())
        val matcher = StringMatcherUtility.StringMatcher.getInstance()
        return apps.asSequence()
            .filter { StringMatcherUtility.matches(queryTextLower, it.title.toString(), matcher) }
            .filterHiddenApps(queryTextLower, hiddenApps, hiddenAppsInSearch)
            .sortedByTitleMatch(queryTextLower) { it.title.toString() }
            .take(maxResultsCount)
            .toList()
    }

    fun fuzzySearch(apps: List<AppInfo>, query: String, maxResultsCount: Int, hiddenApps: Set<String>, hiddenAppsInSearch: String): List<AppInfo> {
        val queryTextLower = query.lowercase(Locale.getDefault())
        val filteredApps = apps.asSequence()
            .filterHiddenApps(queryTextLower, hiddenApps, hiddenAppsInSearch)
            .toList()
        val matches = FuzzySearch.extractSorted(
            queryTextLower,
            filteredApps,
            { it.title.toString() },
            WeightedRatio(),
            65,
        )

        return matches
            .sortedWith(
                compareBy(
                    { matchTier(it.referent.title.toString(), queryTextLower) },
                    { -it.score },
                ),
            )
            .take(maxResultsCount)
            .map { it.referent }
    }

    /**
     * Ranks how well [title] matches [query]: 0 exact, 1 title starts with the query,
     * 2 a word starts with the query, 3 anything else. Lower is better.
     */
    fun matchTier(title: String, query: String): Int {
        val t = title.lowercase(Locale.getDefault()).trim()
        val q = query.lowercase(Locale.getDefault()).trim()
        return when {
            t == q -> 0
            t.startsWith(q) -> 1
            t.split(WORD_SEPARATORS).any { it.startsWith(q) } -> 2
            else -> 3
        }
    }

    private val WORD_SEPARATORS = Regex("[\\s\\-_.:]+")

    fun getShortcuts(app: AppInfo, context: Context): List<ShortcutInfo> {
        val shortcuts = ShortcutRequest(context.launcher, app.user)
            .withContainer(app.targetComponent)
            .query(ShortcutRequest.PUBLISHED)
        return PopupPopulator.sortAndFilterShortcuts(shortcuts)
    }
}

/**
 * Puts the best title matches first so that the result limit doesn't cut off e.g.
 * "Home Assistant" in favour of "Govee Home" when searching for "home".
 */
fun <T> Sequence<T>.sortedByTitleMatch(query: String, title: (T) -> String): Sequence<T> =
    sortedWith(
        compareBy(
            { SearchUtils.matchTier(title(it), query) },
            { title(it).length },
        ),
    )

fun Sequence<AppInfo>.filterHiddenApps(
    query: String,
    hiddenApps: Set<String>,
    hiddenAppsInSearch: String,
): Sequence<AppInfo> {
    return when (hiddenAppsInSearch) {
        HiddenAppsInSearch.ALWAYS -> {
            this
        }

        HiddenAppsInSearch.IF_NAME_TYPED -> {
            filter {
                it.toComponentKey().toString() !in hiddenApps ||
                    it.title.toString().lowercase(Locale.getDefault()) == query
            }
        }

        else -> {
            filter { it.toComponentKey().toString() !in hiddenApps }
        }
    }
}
