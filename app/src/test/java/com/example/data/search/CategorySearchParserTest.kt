package com.example.data.search

import com.example.data.constants.SearchCategory
import com.example.data.model.BrowseItemType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CategorySearchParserTest {

    @Test
    fun testCorrectTypeMappingForSongs() {
        val rawJson = """
        {
          "contents": {
            "tabbedSearchResultsRenderer": {
              "tabs": [
                {
                  "tabRenderer": {
                    "content": {
                      "sectionListRenderer": {
                        "contents": [
                          {
                            "musicShelfRenderer": {
                              "title": { "runs": [{ "text": "Songs" }] },
                              "contents": [
                                {
                                  "musicResponsiveListItemRenderer": {
                                    "playlistItemData": { "videoId": "track_123" },
                                    "flexColumns": [
                                      {
                                        "musicResponsiveListItemFlexColumnRenderer": {
                                          "text": { "runs": [{ "text": "Espresso" }] }
                                        }
                                      },
                                      {
                                        "musicResponsiveListItemFlexColumnRenderer": {
                                          "text": {
                                            "runs": [
                                              {
                                                "text": "Sabrina Carpenter",
                                                "navigationEndpoint": {
                                                  "browseEndpoint": {
                                                    "browseId": "UC12345",
                                                    "browseEndpointContextSupportedConfigs": {
                                                      "browseEndpointContextMusicConfig": {
                                                        "pageType": "MUSIC_PAGE_TYPE_ARTIST"
                                                      }
                                                    }
                                                  }
                                                }
                                              },
                                              { "text": " • " },
                                              { "text": "Short n' Sweet" },
                                              { "text": " • " },
                                              { "text": "2:55" }
                                            ]
                                          }
                                        }
                                      }
                                    ],
                                    "thumbnail": {
                                      "musicThumbnailRenderer": {
                                        "thumbnail": {
                                          "thumbnails": [
                                            { "url": "https://lh3.googleusercontent.com/test.jpg", "width": 544, "height": 544 }
                                          ]
                                        }
                                      }
                                    }
                                  }
                                }
                              ]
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

        val results = CategorySearchParser.parseCategoryResults(rawJson, SearchCategory.SONGS)
        assertEquals(1, results.size)
        val item = results.first()
        assertEquals("track_123", item.id)
        assertEquals(BrowseItemType.SONG, item.type)
        assertEquals("Espresso", item.title)
        assertEquals("Sabrina Carpenter", item.artist)
        assertEquals("https://lh3.googleusercontent.com/test.jpg", item.thumbnail)
        assertEquals(175L, item.duration) // 2:55 = 175s
    }

    @Test
    fun testFilteringOutMismatchedTypes() {
        val rawJson = """
        {
          "contents": {
            "sectionListRenderer": {
              "contents": [
                {
                  "musicShelfRenderer": {
                    "contents": [
                      {
                        "musicResponsiveListItemRenderer": {
                          "playlistItemData": { "videoId": "song_abc" },
                          "flexColumns": [
                            {
                              "musicResponsiveListItemFlexColumnRenderer": {
                                "text": { "runs": [{ "text": "A Song" }] }
                              }
                            },
                            {
                              "musicResponsiveListItemFlexColumnRenderer": {
                                "text": { "runs": [{ "text": "Singer" }] }
                              }
                            }
                          ]
                        }
                      },
                      {
                        "musicResponsiveListItemRenderer": {
                          "navigationEndpoint": {
                            "browseEndpoint": {
                              "browseId": "MPREb_album123",
                              "browseEndpointContextSupportedConfigs": {
                                "browseEndpointContextMusicConfig": {
                                  "pageType": "MUSIC_PAGE_TYPE_ALBUM"
                                }
                              }
                            }
                          },
                          "flexColumns": [
                            {
                              "musicResponsiveListItemFlexColumnRenderer": {
                                "text": {
                                  "runs": [
                                    {
                                      "text": "An Album",
                                      "navigationEndpoint": {
                                        "browseEndpoint": {
                                          "browseId": "MPREb_album123",
                                          "browseEndpointContextSupportedConfigs": {
                                            "browseEndpointContextMusicConfig": {
                                              "pageType": "MUSIC_PAGE_TYPE_ALBUM"
                                            }
                                          }
                                        }
                                      }
                                    }
                                  ]
                                }
                              }
                            },
                            {
                              "musicResponsiveListItemFlexColumnRenderer": {
                                "text": { "runs": [{ "text": "Artist" }] }
                              }
                            }
                          ]
                        }
                      }
                    ]
                  }
                }
              ]
            }
          }
        }
        """.trimIndent()

        // When requesting SONGS, only song_abc must be returned, not MPREb_album123
        val songResults = CategorySearchParser.parseCategoryResults(rawJson, SearchCategory.SONGS)
        assertEquals(1, songResults.size)
        assertEquals("song_abc", songResults[0].id)
        assertEquals(BrowseItemType.SONG, songResults[0].type)

        // When requesting ALBUMS, only MPREb_album123 must be returned, not song_abc
        val albumResults = CategorySearchParser.parseCategoryResults(rawJson, SearchCategory.ALBUMS)
        assertEquals(1, albumResults.size)
        assertEquals("MPREb_album123", albumResults[0].id)
        assertEquals(BrowseItemType.ALBUM, albumResults[0].type)
    }

    @Test
    fun testIgnoringRecommendationShelfInResponse() {
        val rawJson = """
        {
          "contents": {
            "sectionListRenderer": {
              "contents": [
                {
                  "musicShelfRenderer": {
                    "contents": [
                      {
                        "musicResponsiveListItemRenderer": {
                          "playlistItemData": { "videoId": "real_search_result" },
                          "flexColumns": [
                            {
                              "musicResponsiveListItemFlexColumnRenderer": {
                                "text": { "runs": [{ "text": "Real Result" }] }
                              }
                            },
                            {
                              "musicResponsiveListItemFlexColumnRenderer": {
                                "text": { "runs": [{ "text": "Real Artist" }] }
                              }
                            }
                          ]
                        }
                      }
                    ]
                  }
                },
                {
                  "musicCarouselShelfRenderer": {
                    "header": {
                      "musicCarouselShelfBasicHeaderRenderer": {
                        "title": { "runs": [{ "text": "Recommended For You" }] }
                      }
                    },
                    "contents": [
                      {
                        "musicResponsiveListItemRenderer": {
                          "playlistItemData": { "videoId": "recommendation_item_ignored" },
                          "flexColumns": [
                            {
                              "musicResponsiveListItemFlexColumnRenderer": {
                                "text": { "runs": [{ "text": "Recommendation Song" }] }
                              }
                            }
                          ]
                        }
                      }
                    ]
                  }
                }
              ]
            }
          }
        }
        """.trimIndent()

        val results = CategorySearchParser.parseCategoryResults(rawJson, SearchCategory.SONGS)
        assertEquals(1, results.size)
        assertEquals("real_search_result", results[0].id)
        assertTrue(results.none { it.id == "recommendation_item_ignored" })
    }
}
