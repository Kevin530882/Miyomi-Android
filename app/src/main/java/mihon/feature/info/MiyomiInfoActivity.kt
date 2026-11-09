package mihon.feature.info

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.components.AppBar
import eu.kanade.tachiyomi.ui.base.activity.BaseActivity
import eu.kanade.tachiyomi.util.view.setComposeContent
import tachiyomi.presentation.core.components.material.Scaffold
import java.net.URI

enum class MiyomiPage(val title: String, val body: String) {
    PRIVACY(
        "Privacy policy",
        """
        Miyomi stores your comic and video libraries, categories, reading and watch progress, source settings, and accounts on your device. Backups can contain this information; keep them private.

        Browsing, artwork, streams, downloads, and extension repository requests connect to the sources and repositories you choose. Those services receive your IP address and request information and apply their own privacy policies. Extensions run inside the app and should only be installed from publishers you trust.

        Tracking is optional. Signing in and linking a title sends progress and account requests to the selected tracking service. Unlinking a title stops future synchronization; manage data already sent through that service.

        Incognito mode prevents new reading and watch history from being recorded. It does not hide your network activity from providers. Disabling certificate verification in a personal build reduces protection for network requests.

        Use Data and storage to manage backups and stored data. History can be cleared without removing saved titles. Uninstalling or clearing app storage removes local app data; media and backups in shared storage may remain.
        """.trimIndent(),
    ),
    CHANGELOG(
        "What's new",
        """
        Miyomi 0.21.3-miyomi.7

        Video Browse now includes Sources, Extensions, and Migrate. Search across installed video sources, filter sources, and search or refresh extensions independently.

        Create, rename, and delete video categories under More → Categories. Existing categories and saved entries are retained during upgrade.

        Comic reading and video watch history share one timeline. Statistics include watch time and video library totals. The download queue includes video download controls.

        My Library keeps bottom navigation visible. Video accents follow the selected theme. Episode details offer search, filters, and refresh, and playback extends into the full display.

        Privacy, release notes, and Miyomi guides are readable inside the app. Compiled video extension packages can use JAR, DEX, or ZIP with signed publisher metadata.
        """.trimIndent(),
    ),
    HELP(
        "Miyomi guide",
        """
        Videos and Comics

        Use Videos to discover and watch videos and Comics to read your saved comics. Open My Library to manage saved videos. Long press a title to select it for category changes, watch status, or removal.

        Sources and extensions

        Add a repository you trust in Settings → Browse. Video and comic repositories are managed separately. Install an extension under Browse → Extensions. Use its settings button for source preferences or uninstall. Swipe down to refresh the extension list.

        Global search searches installed sources by title. Extension search filters only extensions. Browse filters control visible sources and languages.

        Troubleshooting

        Check your network and the source website, update the extension, and retry. Some providers require signing in through WebView. Miyomi cannot bypass a provider's authentication, unavailable content, or access restrictions. Never share tokens, passwords, or private backups in error reports.

        Downloads

        Comic chapters and supported video streams can be saved for offline use. Manage pause, resume, retry, and cancel from More → Download queue. Some video sources cannot be downloaded.
        """.trimIndent(),
    ),
    MIGRATION(
        "Source migration",
        """
        Open Browse → Migrate and choose a saved title. Search another installed source, select the matching title, and review the migration confirmation.

        Comic migration can transfer chapter state, categories, and tracking. Video migration matches episode progress by name or unambiguous episode and season numbers. Choose which data to transfer and whether to keep the original in the library.

        Verify the target before confirming. Different source numbering can prevent a safe match. Existing video records, watch history, and downloaded files are retained; downloaded files are not reassigned to the target source.
        """.trimIndent(),
    ),
    STORAGE(
        "Storage and backups",
        """
        Select a storage folder in Settings → Data and storage. Give Miyomi access using Android's folder picker. Keep this folder available and avoid clearing it while downloads are active.

        Backups can include comic and video library metadata, categories, progress, tracking, repositories, and settings. Extension packages and downloaded videos are not embedded in the metadata backup. Test that a backup is readable before replacing or resetting a device.

        A normal app update keeps local data when the package and signing certificate match. If an update cannot be installed, check compatibility before uninstalling or clearing data.
        """.trimIndent(),
    ),
    TRACKING(
        "Tracking",
        """
        Sign in to a supported tracker under Settings → Tracking. Open a title's Tracking action, search for the correct entry, and link it.

        Comic progress synchronizes as chapters are read. Supported video trackers synchronize episode completion and status. Video playback position and local viewing time remain on your device. Pending video progress is retried when the tracking service is available.

        Check that episode counts and the selected season match the tracker entry. You can change or remove links without deleting the title from your library.
        """.trimIndent(),
    ),
    UPCOMING(
        "Upcoming releases",
        "Upcoming shows predicted releases using available source and tracking information. Schedules are estimates and may change. Refresh the library and check that titles are linked to the correct tracker entry.",
    ),
}

fun Context.openMiyomiPage(page: MiyomiPage) {
    startActivity(
        Intent(this, MiyomiInfoActivity::class.java).putExtra("page", page.name).apply {
            if (this@openMiyomiPage !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        },
    )
}

fun Context.openMiyomiLink(url: String): Boolean {
    val page = miyomiPageForUrl(url) ?: return false
    openMiyomiPage(page)
    return true
}

fun miyomiPageForUrl(url: String): MiyomiPage? {
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    val host = uri.host.orEmpty().lowercase()
    val path = uri.path.orEmpty().lowercase()
    if (host !in setOf("mihon.app", "www.mihon.app", "tachiyomi.org", "www.tachiyomi.org") &&
        !(host == "github.com" && (path == "/mihonapp" || path.startsWith("/mihonapp/")))
    ) {
        return null
    }
    return when {
        "privacy" in path -> MiyomiPage.PRIVACY
        "releases" in path -> MiyomiPage.CHANGELOG
        "migration" in path -> MiyomiPage.MIGRATION
        "storage" in path -> MiyomiPage.STORAGE
        "tracking" in path -> MiyomiPage.TRACKING
        "upcoming" in path -> MiyomiPage.UPCOMING
        else -> MiyomiPage.HELP
    }
}

class MiyomiInfoActivity : BaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val page = MiyomiPage.entries.firstOrNull { it.name == intent.getStringExtra("page") } ?: MiyomiPage.HELP
        setComposeContent {
            Scaffold(topBar = { AppBar(title = page.title, navigateUp = ::finish) }) { padding ->
                LazyColumn(contentPadding = padding) {
                    item { Text(page.body, Modifier.padding(20.dp), style = MaterialTheme.typography.bodyLarge) }
                }
            }
        }
    }
}
