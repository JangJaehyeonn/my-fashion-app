package com.fashionapp.ui.home

import com.fashionapp.data.model.Clothes
import com.fashionapp.data.model.ClothesCategory
import com.fashionapp.data.model.ShareCardCreatedRequest
import com.fashionapp.data.model.Situation
import com.fashionapp.data.model.WearWeek
import com.fashionapp.data.model.WearWeekDay
import com.fashionapp.data.model.WearWeekPiece
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** FR-43: what the week and situation share cards print. */
class OutfitShareFormatterTest {

    private val nickname = "옷장주인닉네임"

    @Test
    fun `week card cells are the recorded days with Korean day labels, pieces in look order`() {
        val content = OutfitShareFormatter.week(week())

        assertEquals(listOf("월", "수", "일"), content.cells.map { it.dayLabel })
        assertEquals(listOf("top", "pants", "shoes"), content.cells[0].pieces.map { it.key })
        assertEquals("11.30 – 12.6", content.periodText)
        assertEquals("이번 주 코디", content.title)
        assertEquals("WEARON", content.logo)
    }

    @Test
    fun `footer and summary cell use distinctClothesCount and recordedDays from the API`() {
        val content = OutfitShareFormatter.week(week(recordedDays = 3, distinct = 9))

        assertEquals("옷 9벌로 3일 돌려 입었어요", content.footerText)
        assertEquals("옷 9벌로 3일", content.summaryCellText)
    }

    @Test
    fun `six or seven recorded days leave out the summary cell`() {
        assertEquals("옷 4벌로 5일", OutfitShareFormatter.week(week(recordedDays = 5, distinct = 4)).summaryCellText)
        assertNull(OutfitShareFormatter.week(week(recordedDays = 6, distinct = 4)).summaryCellText)
        assertEquals("옷 4벌로 6일 돌려 입었어요", OutfitShareFormatter.week(week(recordedDays = 6, distinct = 4)).footerText)
    }

    @Test
    fun `week card needs three recorded days`() {
        assertFalse(OutfitShareFormatter.canMakeWeekCard(2))
        assertTrue(OutfitShareFormatter.canMakeWeekCard(3))
        assertEquals("이번 주 기록 1일 · 2일 더 기록하면 주간 카드를 만들 수 있어요", OutfitShareFormatter.weekGuide(1))
    }

    @Test
    fun `situation card shows the situation, the chip, the collage and the piece names`() {
        val content = OutfitShareFormatter.situation(look(), Situation.INTERVIEW)

        assertEquals("면접 코디", content.title)
        assertEquals("내 옷장에서 고른", content.chipText)
        assertEquals("흰 셔츠 · 슬랙스 · 로퍼", content.namesText)
        assertEquals(3, content.pieces.size)
    }

    @Test
    fun `card texts never hold a nickname, location, weather or photo path`() {
        val week = OutfitShareFormatter.week(week())
        val situation = OutfitShareFormatter.situation(look(), Situation.DATE)

        listOf(week, situation).flatMap { it.printedTexts() }.forEach { text ->
            assertFalse(text, text.contains("/api/images"))
            assertFalse(text, text.contains(".jpg"))
            assertFalse(text, text.contains(nickname))
            assertFalse(text, text.contains("서울"))
            assertFalse(text, text.contains("°"))
        }
        // The card models have no field for a nickname, location or weather
        val fieldNames = listOf(OutfitShareContent.Week::class.java, OutfitShareContent.Situation::class.java)
            .flatMap { cls -> cls.declaredFields.map { it.name.lowercase() } }
        listOf("nickname", "location", "weather", "imageurl", "path").forEach { banned ->
            assertTrue(banned, fieldNames.none { it.contains(banned) })
        }
    }

    @Test
    fun `event props are kind, ratio and recordedDays only`() {
        assertEquals(
            ShareCardCreatedRequest("WEEK", "FEED", 4),
            OutfitShareFormatter.event(ShareKind.WEEK, ShareRatio.FEED, 4)
        )
        val fields = ShareCardCreatedRequest::class.java.declaredFields
            .map { it.name }.filterNot { it.startsWith("$") }.toSet()
        assertEquals(setOf("kind", "ratio", "recordedDays"), fields)
    }

    @Test
    fun `feed is 1080x1350 (4 to 5) and story is 1080x1920 (9 to 16)`() {
        assertEquals(1080 * 5, ShareRatio.FEED.height * 4)
        assertEquals(1350, ShareRatio.FEED.height)
        assertEquals(1080 * 16, ShareRatio.STORY.height * 9)
        assertEquals(1920, ShareRatio.STORY.height)
    }

    @Test
    fun `clean title keeps one line of 12 characters`() {
        assertEquals("출근룩", OutfitShareFormatter.cleanTitle("출근룩"))
        assertEquals("가나다 라마바사아자차카", OutfitShareFormatter.cleanTitle("가나다\n라마바사아자차카타파하"))
    }

    private fun look() = LookCard(
        items = listOf(
            Clothes(id = "top", imageUrl = "/api/images/clothes/top.jpg", category = ClothesCategory.TOP,
                color = "화이트", name = "흰 셔츠", createdAt = null),
            Clothes(id = "pants", imageUrl = "/api/images/clothes/pants.jpg", category = ClothesCategory.BOTTOM,
                color = "블랙", name = "슬랙스", createdAt = null),
            Clothes(id = "shoes", imageUrl = "/api/images/clothes/shoes.jpg", category = ClothesCategory.SHOES,
                color = "브라운", name = "로퍼", createdAt = null)
        ),
        reason = "깔끔",
        styleTag = "미니멀"
    )

    // 2026-11-30 is a Monday. Recorded days: Mon, Wed, Sun by default.
    private fun week(recordedDays: Int = 3, distinct: Int = 5): WearWeek {
        val monday = java.time.LocalDate.of(2026, 11, 30)
        val dates = (0L until 7L).map { monday.plusDays(it).toString() }
        val recordedIndexes = if (recordedDays == 3) listOf(0, 2, 6) else (0 until recordedDays).toList()
        val days = dates.mapIndexed { i, date ->
            val clothes = if (i in recordedIndexes) {
                listOf(
                    WearWeekPiece("shoes", "로퍼", ClothesCategory.SHOES, "/api/images/clothes/shoes.jpg"),
                    WearWeekPiece("pants", "슬랙스", ClothesCategory.BOTTOM, "/api/images/clothes/pants.jpg"),
                    WearWeekPiece("top", "셔츠", ClothesCategory.TOP, "/api/images/clothes/top.jpg")
                )
            } else {
                emptyList()
            }
            WearWeekDay(date, clothes)
        }
        return WearWeek(dates.first(), dates.last(), recordedDays, distinct, days)
    }
}
