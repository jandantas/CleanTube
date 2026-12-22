package com.cleantube.app

import com.cleantube.app.core.auth.InnerTubeParser
import com.cleantube.app.core.auth.SapisidHashGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InnerTubeAuthTest {

    @Test
    fun `sapisid hash generates deterministic authorization header`() {
        val cookie = "PREF=hl=pt; SAPISID=abc123/xyz; __Secure-1PAPISID=p1val; __Secure-3PAPISID=p3val"
        assertTrue(SapisidHashGenerator.hasAuthCookies(cookie))

        val header = SapisidHashGenerator.buildAuthorizationHeader(cookie, epochSeconds = 1700000000L)
        assertNotNull(header)
        assertTrue(header!!.startsWith("SAPISIDHASH 1700000000_"))
        assertTrue(header.contains("SAPISID1PHASH 1700000000_"))
        assertTrue(header.contains("SAPISID3PHASH 1700000000_"))

        val sameHeader = SapisidHashGenerator.buildAuthorizationHeader(cookie, epochSeconds = 1700000000L)
        assertEquals(header, sameHeader)
    }

    @Test
    fun `hasAuthCookies returns false when auth cookies are missing`() {
        assertFalse(SapisidHashGenerator.hasAuthCookies("VISITOR_INFO1_LIVE=xyz; SOCS=CAI"))
        assertNull(SapisidHashGenerator.buildAuthorizationHeader("SOCS=CAI"))
    }

    @Test
    fun `parseBrowseVideos keeps regular videos and blocks all Shorts renderers`() {
        val sampleJson = """
            {
              "contents": {
                "twoColumnBrowseResultsRenderer": {
                  "tabs": [
                    {
                      "tabRenderer": {
                        "content": {
                          "richGridRenderer": {
                            "contents": [
                              {
                                "richItemRenderer": {
                                  "content": {
                                    "videoRenderer": {
                                      "videoId": "dQw4w9WgXcQ",
                                      "title": { "runs": [{ "text": "Video Longo Oficial" }] },
                                      "ownerText": { "runs": [{ "text": "Canal Teste", "navigationEndpoint": { "browseEndpoint": { "browseId": "UC12345678901234567890" } } }] },
                                      "lengthText": { "simpleText": "12:34" },
                                      "viewCountText": { "simpleText": "150 mil visualizações" },
                                      "publishedTimeText": { "simpleText": "há 2 dias" },
                                      "thumbnail": { "thumbnails": [{ "url": "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg", "width": 480 }] }
                                    }
                                  }
                                }
                              },
                              {
                                "reelShelfRenderer": {
                                  "title": { "simpleText": "Shorts" },
                                  "items": [
                                    {
                                      "videoRenderer": {
                                        "videoId": "shortInsideShelf",
                                        "title": { "simpleText": "Should Be Dropped" },
                                        "lengthText": { "simpleText": "0:30" }
                                      }
                                    }
                                  ]
                                }
                              },
                              {
                                "richItemRenderer": {
                                  "content": {
                                    "videoRenderer": {
                                      "videoId": "shortByUrl",
                                      "title": { "simpleText": "Short URL Video" },
                                      "navigationEndpoint": { "commandMetadata": { "webCommandMetadata": { "url": "/shorts/shortByUrl" } } },
                                      "lengthText": { "simpleText": "0:45" }
                                    }
                                  }
                                }
                              },
                              {
                                "continuationItemRenderer": {
                                  "continuationEndpoint": {
                                    "continuationCommand": { "token": "CONT_TOKEN_123" }
                                  }
                                }
                              }
                            ]
                          }
                        }
                      }
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val result = InnerTubeParser.parseBrowseVideos(sampleJson, strictShortDurationEnabled = false)
        assertEquals(1, result.items.size)
        assertEquals("dQw4w9WgXcQ", result.items.first().id)
        assertEquals("Video Longo Oficial", result.items.first().title)
        assertEquals(754L, result.items.first().durationSeconds)
        assertEquals("CONT_TOKEN_123", result.nextPageToken)
    }

    @Test
    fun `parseAccountProfile extracts activeAccountHeaderRenderer`() {
        val json = """
            {
              "actions": [
                {
                  "openPopupAction": {
                    "popup": {
                      "multiPageMenuRenderer": {
                        "header": {
                          "activeAccountHeaderRenderer": {
                            "accountName": { "simpleText": "Janderson" },
                            "channelHandle": { "simpleText": "@janderson" },
                            "email": { "simpleText": "user@example.com" },
                            "accountPhoto": { "thumbnails": [{ "url": "//yt3.ggpht.com/avatar=s88", "width": 88 }] }
                          }
                        }
                      }
                    }
                  }
                }
              ]
            }
        """.trimIndent()

        val account = InnerTubeParser.parseAccountProfile(json)
        assertNotNull(account)
        assertTrue(account!!.isSignedIn)
        assertEquals("Janderson", account.displayName)
        assertEquals("@janderson", account.handle)
        assertEquals("user@example.com", account.email)
        assertEquals("https://yt3.ggpht.com/avatar=s88", account.avatarUrl)
    }

    @Test
    fun `parseSubscribedChannels extracts channel renderers`() {
        val json = """
            {
              "contents": [
                {
                  "channelRenderer": {
                    "channelId": "UCabcdefghijklmnopqrstuv",
                    "title": { "simpleText": "Canal Dev BR" },
                    "subscriberCountText": { "simpleText": "@canaldevbr" },
                    "videoCountText": { "simpleText": "500 mil inscritos" },
                    "thumbnail": { "thumbnails": [{ "url": "//yt3.ggpht.com/dev=s176", "width": 176 }] }
                  }
                }
              ]
            }
        """.trimIndent()

        val channels = InnerTubeParser.parseSubscribedChannels(json)
        assertEquals(1, channels.size)
        assertEquals("UCabcdefghijklmnopqrstuv", channels.first().id)
        assertEquals("Canal Dev BR", channels.first().name)
        assertEquals("@canaldevbr", channels.first().handle)
        assertEquals("https://yt3.ggpht.com/dev=s176", channels.first().avatarUrl)
    }

    @Test
    fun `parseBrowseVideos parses lockupViewModel and skips playlists and shorts`() {
        val sampleJson = """
            {
              "contents": {
                "richGridRenderer": {
                  "contents": [
                    {
                      "richItemRenderer": {
                        "content": {
                          "lockupViewModel": {
                            "contentId": "aDdOnl0bHO4",
                            "contentType": "LOCKUP_CONTENT_TYPE_VIDEO",
                            "contentImage": {
                              "thumbnailViewModel": {
                                "image": {
                                  "sources": [
                                    { "url": "https://i.ytimg.com/vi/aDdOnl0bHO4/hqdefault.jpg", "width": 336 }
                                  ]
                                },
                                "overlays": [
                                  {
                                    "thumbnailBottomOverlayViewModel": {
                                      "badges": [
                                        {
                                          "thumbnailBadgeViewModel": {
                                            "text": "4:51",
                                            "badgeStyle": "THUMBNAIL_OVERLAY_BADGE_STYLE_DEFAULT"
                                          }
                                        }
                                      ]
                                    }
                                  }
                                ]
                              }
                            },
                            "metadata": {
                              "lockupMetadataViewModel": {
                                "title": { "content": "Joan Osborne - One Of Us" },
                                "image": {
                                  "decoratedAvatarViewModel": {
                                    "avatar": {
                                      "avatarViewModel": {
                                        "image": {
                                          "sources": [
                                            { "url": "https://yt3.ggpht.com/joan=s68", "width": 68 }
                                          ]
                                        }
                                      }
                                    },
                                    "rendererContext": {
                                      "commandContext": {
                                        "onTap": {
                                          "innertubeCommand": {
                                            "commandMetadata": {
                                              "webCommandMetadata": {
                                                "url": "/@joanosborne"
                                              }
                                            }
                                          }
                                        }
                                      }
                                    }
                                  }
                                },
                                "metadata": {
                                  "contentMetadataViewModel": {
                                    "metadataRows": [
                                      {
                                        "metadataParts": [
                                          { "text": { "content": "Joan Osborne" } }
                                        ]
                                      },
                                      {
                                        "metadataParts": [
                                          { "text": { "content": "144\u00A0mi" }, "accessibilityLabel": "144 milhões de visualizações" },
                                          { "text": { "content": "há 5 anos" }, "accessibilityLabel": "há 5 anos" }
                                        ]
                                      }
                                    ]
                                  }
                                }
                              }
                            },
                            "rendererContext": {
                              "commandContext": {
                                "onTap": {
                                  "innertubeCommand": {
                                    "commandMetadata": {
                                      "webCommandMetadata": {
                                        "url": "/watch?v=aDdOnl0bHO4"
                                      }
                                    },
                                    "watchEndpoint": { "videoId": "aDdOnl0bHO4" }
                                  }
                                }
                              }
                            }
                          }
                        }
                      }
                    },
                    {
                      "richItemRenderer": {
                        "content": {
                          "lockupViewModel": {
                            "contentId": "PLplaylist123",
                            "contentType": "LOCKUP_CONTENT_TYPE_PLAYLIST",
                            "metadata": {
                              "lockupMetadataViewModel": {
                                "title": { "content": "Mix de Músicas" }
                              }
                            }
                          }
                        }
                      }
                    },
                    {
                      "richItemRenderer": {
                        "content": {
                          "lockupViewModel": {
                            "contentId": "shortLockup",
                            "contentType": "LOCKUP_CONTENT_TYPE_VIDEO",
                            "metadata": {
                              "lockupMetadataViewModel": {
                                "title": { "content": "Short Ignorado" }
                              }
                            },
                            "rendererContext": {
                              "commandContext": {
                                "onTap": {
                                  "innertubeCommand": {
                                    "commandMetadata": {
                                      "webCommandMetadata": {
                                        "url": "/shorts/shortLockup"
                                      }
                                    }
                                  }
                                }
                              }
                            }
                          }
                        }
                      }
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val result = InnerTubeParser.parseBrowseVideos(sampleJson, strictShortDurationEnabled = false)
        assertEquals(1, result.items.size)
        val item = result.items.first()
        assertEquals("aDdOnl0bHO4", item.id)
        assertEquals("Joan Osborne - One Of Us", item.title)
        assertEquals("Joan Osborne", item.channelName)
        assertEquals("https://www.youtube.com/@joanosborne", item.channelUrl)
        assertEquals(291L, item.durationSeconds)
        assertEquals(144_000_000L, item.viewCount)
        assertEquals("há 5 anos", item.uploadDateText)
    }

    @Test
    fun `extractYtInitialDataJson extracts balanced json object from html`() {
        val html = """
            <html><head></head><body>
            <script nonce="abc">var ytInitialData = {"contents":{"label":"a}b"},"num":1};</script>
            </body></html>
        """.trimIndent()

        val extracted = InnerTubeParser.extractYtInitialDataJson(html)
        assertEquals("""{"contents":{"label":"a}b"},"num":1}""", extracted)
    }

    @Test
    fun `mergeCookies deduplicates duplicate keys keeping latest value`() {
        val merged = SapisidHashGenerator.mergeCookies(
            "SAPISID=old; PREF=hl=pt",
            "SAPISID=new; SID=sidval"
        )
        val map = SapisidHashGenerator.parseCookies(merged)
        assertEquals(3, map.size)
        assertEquals("new", map["SAPISID"])
        assertEquals("hl=pt", map["PREF"])
        assertEquals("sidval", map["SID"])
        assertTrue(SapisidHashGenerator.hasFullSessionCookies(merged))
    }

    @Test
    fun `parseBrowseVideos prefers continuationItemRenderer token over chip token`() {
        val json = """
            {
              "header": {
                "feedFilterChipBarRenderer": {
                  "contents": [
                    {
                      "chipCloudChipRenderer": {
                        "navigationEndpoint": {
                          "continuationCommand": { "token": "WRONG_CHIP_TOKEN" }
                        }
                      }
                    }
                  ]
                }
              },
              "contents": {
                "richGridRenderer": {
                  "contents": [
                    {
                      "continuationItemRenderer": {
                        "continuationEndpoint": {
                          "continuationCommand": { "token": "REAL_GRID_CONTINUATION" }
                        }
                      }
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val result = InnerTubeParser.parseBrowseVideos(json, strictShortDurationEnabled = false)
        assertEquals("REAL_GRID_CONTINUATION", result.nextPageToken)
    }
}
