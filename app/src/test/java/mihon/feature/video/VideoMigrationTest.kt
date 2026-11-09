package mihon.feature.video

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class VideoMigrationTest {
    private fun episode(
        name: String,
        number: Float,
    ) = VideoEpisode(titleId = 1, url = name, name = name, number = number)

    @Test fun `migration matches renamed episodes by season and number`() {
        val previous = listOf(episode("S01E01", 1f), episode("S02E01", 1f))
        migrationEpisodeMatch(episode("Season 2 Episode 1 - Pilot", 1f), previous) shouldBe previous[1]
    }

    @Test fun `ambiguous and unknown episode numbers never overwrite target progress`() {
        migrationEpisodeMatch(episode("New name", 1f), listOf(episode("Dub", 1f), episode("Sub", 1f))) shouldBe null
        migrationEpisodeMatch(episode("Unknown", -1f), listOf(episode("Other", -1f))) shouldBe null
    }

    @Test fun `exact episode name can migrate unknown numbering`() {
        val previous = episode("Special", -1f).copy(position = 5000, watchedMillis = 6000, lastWatched = 123456)
        migrationEpisodeMatch(episode("SPECIAL", -1f), listOf(previous)) shouldBe previous
        val target = episode("SPECIAL", -1f).copy(id = 8, titleId = 2, duration = 20000)
        val merged = migrationEpisodeProgress(target, previous)
        merged.id shouldBe 8
        merged.titleId shouldBe 2
        merged.lastWatched shouldBe 0
        merged.duration shouldBe 20000
        merged.position shouldBe 5000
    }

    @Test
    fun `migration does not duplicate viewing time or invent a second history event`() {
        val previous = episode("Episode 1", 1f).copy(position = 5000, watchedMillis = 4000, lastWatched = 100)
        val target = episode("Episode 1", 1f).copy(position = 2000, watchedMillis = 2000, lastWatched = 200)
        val migrated = migrationEpisodeProgress(target, previous)
        migrated.position shouldBe 5000
        migrated.watchedMillis shouldBe 2000
        migrated.lastWatched shouldBe 200
        previous.watchedMillis + migrated.watchedMillis shouldBe previous.watchedMillis + target.watchedMillis
        previous.lastWatched shouldBe 100
    }
}
