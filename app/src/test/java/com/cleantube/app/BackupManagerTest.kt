package com.cleantube.app

import com.cleantube.app.core.database.BackupHistoryItem
import com.cleantube.app.core.database.BackupManager
import com.cleantube.app.core.database.BackupPayload
import com.cleantube.app.core.database.BackupPlaylist
import com.cleantube.app.core.database.BackupPlaylistItem
import com.cleantube.app.core.database.BackupReaction
import com.cleantube.app.core.database.BackupSubscription
import com.cleantube.app.core.model.SystemPlaylistIds
import com.cleantube.app.core.model.VideoReaction
import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BackupManagerTest {

    private lateinit var backupManager: BackupManager

    @Before
    fun setUp() {
        backupManager = BackupManager()
    }

    @Test
    fun backupPayload_roundTrip_preservesAllFields() {
        val original = BackupPayload(
            version = 1,
            exportedAt = 1_700_000_000_000L,
            subscriptions = listOf(
                BackupSubscription(
                    channelUrl = "https://www.youtube.com/channel/UC1234567890",
                    channelId = "UC1234567890",
                    name = "Tech Channel",
                    handle = "@techchannel",
                    avatarUrl = "https://img.example.com/avatar.jpg",
                    subscriberCount = 120_000L,
                    videoCount = 340L,
                    description = "All about software engineering",
                    hasNewVideos = true,
                    lastCheckedAt = 1_700_000_000_001L,
                    subscribedAt = 1_699_999_000_000L
                )
            ),
            playlists = listOf(
                BackupPlaylist(
                    id = SystemPlaylistIds.WATCH_LATER,
                    title = "Assistir mais tarde",
                    isSystem = true,
                    createdAt = 0L,
                    items = listOf(
                        BackupPlaylistItem(
                            videoId = "abc123",
                            url = "https://www.youtube.com/watch?v=abc123",
                            title = "Kotlin Coroutines Deep Dive",
                            channelName = "Tech Channel",
                            channelUrl = "https://www.youtube.com/channel/UC1234567890",
                            channelAvatarUrl = "https://img.example.com/avatar.jpg",
                            thumbnailUrl = "https://img.example.com/thumb.jpg",
                            durationSeconds = 1800L,
                            viewCount = 50_000L,
                            uploadDateText = "há 2 dias",
                            isLive = false,
                            addedAt = 1_700_000_000_500L
                        )
                    )
                ),
                BackupPlaylist(
                    id = "custom-playlist-1",
                    title = "Estudos",
                    isSystem = false,
                    createdAt = 1_700_000_000_100L,
                    items = emptyList()
                )
            ),
            watchHistory = listOf(
                BackupHistoryItem(
                    videoId = "xyz789",
                    url = "https://www.youtube.com/watch?v=xyz789",
                    title = "Room 2.8 Tips",
                    channelName = "Android Devs",
                    channelUrl = "https://www.youtube.com/channel/UCandroid",
                    thumbnailUrl = "https://img.example.com/room.jpg",
                    durationSeconds = 600L,
                    viewCount = 12_345L,
                    uploadDateText = "há 1 semana",
                    isLive = false,
                    lastPositionMs = 240_000L,
                    durationMs = 600_000L,
                    watchedAt = 1_700_000_000_900L
                )
            ),
            reactions = listOf(
                BackupReaction(
                    videoId = "abc123",
                    reaction = VideoReaction.LIKE.name,
                    updatedAt = 1_700_000_000_950L
                )
            )
        )

        val encoded = backupManager.encodeBackup(original)
        val decoded = backupManager.decodeBackup(encoded)

        assertEquals(original, decoded)
    }

    @Test
    fun parseTakeoutSubscriptions_csvWithQuotedTitlesAndBlankLines() {
        val csv = "\uFEFFChannel Id,Channel Url,Channel Title\r\n" +
            "\r\n" +
            "UCaaaa1111,http://www.youtube.com/channel/UCaaaa1111,\"Music, Sound & Art\"\r\n" +
            "UCbbbb2222,https://www.youtube.com/channel/UCbbbb2222,\"Quoted \"\"Pro\"\" Channel\"\n" +
            "   \n" +
            "UCcccc3333,https://www.youtube.com/channel/UCcccc3333,Simple Channel\n" +
            "UCcccc3333,https://www.youtube.com/channel/UCcccc3333,Duplicate Channel\n"

        val result = backupManager.parseTakeoutSubscriptions(csv, fileName = "subscriptions.csv")

        assertEquals(3, result.size)
        assertEquals("UCaaaa1111", result[0].id)
        assertEquals("https://www.youtube.com/channel/UCaaaa1111", result[0].url)
        assertEquals("Music, Sound & Art", result[0].name)

        assertEquals("UCbbbb2222", result[1].id)
        assertEquals("Quoted \"Pro\" Channel", result[1].name)

        assertEquals("UCcccc3333", result[2].id)
        assertEquals("Simple Channel", result[2].name)
    }

    @Test
    fun parseTakeoutSubscriptions_googleTakeoutJsonFormat() {
        val json = """
            [
              {
                "kind": "youtube#subscription",
                "snippet": {
                  "title": "Canal Ciência",
                  "description": "Vídeos sobre ciência",
                  "resourceId": {
                    "kind": "youtube#channel",
                    "channelId": "UCsci123456"
                  },
                  "thumbnails": {
                    "medium": {
                      "url": "https://img.example.com/sci.jpg"
                    }
                  }
                }
              },
              {
                "channelId": "UCsimple789",
                "url": "https://www.youtube.com/channel/UCsimple789",
                "title": "Simple Format Channel"
              }
            ]
        """.trimIndent()

        val result = backupManager.parseTakeoutSubscriptions(json)

        assertEquals(2, result.size)
        assertEquals("UCsci123456", result[0].id)
        assertEquals("https://www.youtube.com/channel/UCsci123456", result[0].url)
        assertEquals("Canal Ciência", result[0].name)
        assertEquals("Vídeos sobre ciência", result[0].description)
        assertEquals("https://img.example.com/sci.jpg", result[0].avatarUrl)

        assertEquals("UCsimple789", result[1].id)
        assertEquals("Simple Format Channel", result[1].name)
    }

    @Test
    fun parseTakeoutSubscriptions_invalidInputsReturnEmptyListGracefully() {
        assertTrue(backupManager.parseTakeoutSubscriptions("").isEmpty())
        assertTrue(backupManager.parseTakeoutSubscriptions("   \r\n  ").isEmpty())
        assertTrue(backupManager.parseTakeoutSubscriptions("{not valid json", "subs.json").isEmpty())
        assertTrue(backupManager.parseTakeoutSubscriptions("[{broken").isEmpty())
        assertTrue(backupManager.parseTakeoutSubscriptions("random,garbage,text\nno,valid,row").isEmpty())
    }

    @Test(expected = SerializationException::class)
    fun decodeBackup_invalidJsonThrowsSerializationException() {
        backupManager.decodeBackup("{invalid json payload")
    }
}
