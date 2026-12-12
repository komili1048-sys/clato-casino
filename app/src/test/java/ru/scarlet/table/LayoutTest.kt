package ru.scarlet.table

import android.os.Looper

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.ViewModelProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w320dp-h640dp-mdpi")
class LayoutTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Before fun waitForCatalog() {
        ui.waitUntil(8_000) {
            ui.onAllNodesWithText("ЛИЧНЫЙ БАЛАНС").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun catalogItem(text: String): androidx.compose.ui.test.SemanticsNodeInteraction {
        val catalog = ui.onNodeWithTag(HOME_CATALOG_TAG)
        if (text in listOf("Пополнить", "Кредиты", "LAN-турнир", "Статистика", "Достижения", "Подъём с нуля")) {
            catalog.performScrollToNode(hasText("Испытания"))
            if (ui.onAllNodesWithText("Меню ↓").fetchSemanticsNodes().isNotEmpty()) {
                ui.onNodeWithText("Меню ↓").performClick()
            }
        }
        catalog.performScrollToNode(hasText(text))
        return ui.onNodeWithText(text)
    }

    @Test fun changingTheHeaderReplacesTheCatalogWithTheDestination() {
        repeat(2) {
            for ((button, title, screenContent) in listOf(
                Triple("Slots", "Slots", "Правила"),
                Triple("Кредиты", "Кредиты", "Взять кредит"),
                Triple("Пополнить", "Пополнение", "Сумма в фишках"),
                Triple("LAN-турнир", "LAN-турнир", "Ник игрока")
            )) {
                catalogItem(button).performClick()
                ui.onNodeWithText(title).assertIsDisplayed()
                ui.onNodeWithText(screenContent).assertIsDisplayed()
                ui.onNodeWithTag(HOME_CATALOG_TAG).assertDoesNotExist()

                ui.onNodeWithContentDescription("Назад").performClick()
                ui.onNodeWithText("Clato Casino").assertIsDisplayed()
                ui.onNodeWithTag(HOME_CATALOG_TAG).assertIsDisplayed()
                ui.onNodeWithText(screenContent).assertDoesNotExist()
            }
        }
    }

    @Test fun personalTopUpNeedsOnlyAmountAndCreditsShowSixSlots() {
        val before = ui.runOnIdle {
            ViewModelProvider(ui.activity)[TableModel::class.java].profile.wallet.balance.bi()
        }
        catalogItem("Пополнить").performClick()
        ui.onNodeWithText("Код пополнения").assertDoesNotExist()
        ui.onNodeWithText("Сумма в фишках").performTextInput("250")
        ui.onNodeWithText("Пополнить").performClick()
        val expected = (before + "250".bi()).toString()
        ui.waitUntil(8_000) {
            ui.runOnIdle { ViewModelProvider(ui.activity)[TableModel::class.java].profile.wallet.balance == expected }
        }
        ui.onNodeWithText(expected.prettyChips()).assertIsDisplayed()
        ui.onNodeWithContentDescription("Назад").performClick()
        catalogItem("Кредиты").performClick()
        ui.onNodeWithText("Свободных слотов · 6 из 6").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("КРЕДИТ 6 · 15% В МИНУТУ").performScrollTo().assertIsDisplayed()
    }

    @Test fun missionsOpenFromHomeAndShowSavedProgress() {
        catalogItem("Испытания").performClick()
        ui.onNodeWithText("30 дней испытаний").assertIsDisplayed()
        ui.onNodeWithTag("missions_list").performScrollToNode(hasText("Первый шаг"))
        ui.onNodeWithText("Первый шаг").assertIsDisplayed()
        ui.onNodeWithTag(HOME_CATALOG_TAG).assertDoesNotExist()
        ui.onNodeWithTag("missions_list").performScrollToNode(hasText("Мастер · Dragon Tiger"))
        ui.onNodeWithText("Мастер · Dragon Tiger").assertIsDisplayed()
        ui.onNodeWithContentDescription("Назад").performClick()
        ui.onNodeWithText("Clato Casino").assertIsDisplayed()
    }

    @Test fun riseAndProfileScreensAreReachableAndKeepBalancesSeparate() {
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[TableModel::class.java] }
        val balance = ui.runOnIdle { model.profile.wallet.balance }
        catalogItem("Подъём с нуля").performClick()
        ui.onNodeWithText("Начать попытку").performScrollTo().performClick()
        ui.waitUntil(8_000) { ui.runOnIdle { model.profile.rise.status == "active" } }
        ui.onNodeWithText("Баланс попытки · 100 фишек").assertExists()
        ui.onNodeWithText("Slots").performScrollTo().performClick()
        ui.onNodeWithText("Правила").assertIsDisplayed()
        ui.onNodeWithText("Крутить барабаны").performClick()
        ui.waitUntil(8_000) { ui.runOnIdle { !model.savingPersonal } }
        ui.runOnIdle { assertEquals(balance, model.profile.wallet.balance) }
        ui.onNodeWithContentDescription("Назад").performClick()
        ui.onNodeWithText("100 → 10 000").assertIsDisplayed()
        ui.onNodeWithContentDescription("Назад").performClick()
        catalogItem("Статистика").performClick()
        ui.onNodeWithText("Итоги всех игр").assertIsDisplayed()
        ui.onNodeWithContentDescription("Назад").performClick()
        catalogItem("Достижения").performClick()
        ui.onNodeWithText("Первая ставка").performScrollTo().assertIsDisplayed()
    }

    @Test fun compactCatalogLeadsToRulesAndSettledResult() {
        ui.onNodeWithText("Clato Casino").assertIsDisplayed()
        catalogItem(Game.SLOTS.description).assertIsDisplayed()
        ui.onNodeWithText("Slots").performClick()

        ui.onNodeWithText("Правила").assertIsDisplayed().performClick()
        ui.onNodeWithText("Правила · Slots").assertIsDisplayed()
        ui.onNodeWithText("Закрыть").performClick()
        ui.onNodeWithText("Крутить барабаны").assertIsDisplayed().performClick()
        ui.waitUntil(8_000) { ui.onAllNodesWithText("Детали результата").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Детали результата").performScrollTo().assertIsDisplayed().performClick()
        ui.onNodeWithText("Результат · Slots").assertIsDisplayed()
    }

    @Test fun maxStakeUsesWholeUnitsInSlotsAndPlinko() {
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[TableModel::class.java] }
        val opening = ui.runOnIdle { model.profile.wallet }
        fun assertTotal(units: Int) {
            val unitCount = units.toBigInteger()
            val total = (opening.balance.bi() / unitCount * unitCount).toString()
            val occurrences = if (opening.balance == total) 2 else 1
            ui.onAllNodesWithText("${total.prettyChips()} фишек").assertCountEquals(occurrences)
        }

        catalogItem("Slots").performClick()
        ui.onNodeWithText("max").performScrollTo().performClick()
        assertTotal(5)
        ui.onNodeWithContentDescription("Назад").performClick()

        catalogItem("Plinko").performClick()
        ui.onNodeWithText("Количество шаров").performScrollTo().performTextReplacement("0")
        ui.onNodeWithText("max").assertIsNotEnabled()
        ui.onNodeWithText("Количество шаров").performTextReplacement("3")
        ui.onNodeWithText("max").performScrollTo().performClick()
        assertTotal(3)
        ui.runOnIdle { assertEquals(opening, model.profile.wallet) }
    }

    @Test fun compactScreenKeepsMinesControlsReachableWithLargerText() {
        RuntimeEnvironment.setFontScale(1.35f)
        ui.activityRule.scenario.recreate()
        assertEquals(1.35f, ui.activity.resources.configuration.fontScale, .001f)
        catalogItem("Mines").assertIsDisplayed().performClick()
        ui.onNodeWithText("Правила").assertIsDisplayed().performClick()
        ui.onNodeWithText("Правила · Mines").assertIsDisplayed()
        ui.onNodeWithText("Закрыть").performClick()
        ui.onNodeWithText("Открыть поле").assertIsDisplayed().performClick()
        ui.waitUntil(8_000) { ui.onAllNodesWithText("Ставка в игре · 10").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Ставка в игре · 10").performScrollTo().assertIsDisplayed()
    }

    @Test fun rapidGameActionsSettleOnlyOneRoundWhileSaving() {
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[TableModel::class.java] }
        val move = Move(Game.SLOTS, amount = "10")
        val previousCount = ui.runOnIdle {
            val count = model.profile.wallet.roundsPlayed
            model.play(false, move)
            assertTrue(model.savingPersonal)
            model.play(false, move)
            assertEquals(count, model.profile.wallet.roundsPlayed)
            count
        }
        ui.waitUntil(8_000) { ui.runOnIdle { !model.savingPersonal } }
        ui.runOnIdle { assertEquals(previousCount + 1, model.profile.wallet.roundsPlayed) }
    }

    @Test fun allGamesExposeDescriptionsAndRulesFromTheCatalog() {
        ui.onNodeWithText(Game.DRAGON.title).assertDoesNotExist()
        for (game in Game.entries) {
            catalogItem(game.title).assertIsDisplayed().performClick()
            ui.onNodeWithText(game.description).assertIsDisplayed()
            ui.onNodeWithText("Правила").assertIsDisplayed().performClick()
            ui.waitUntil(5000) { ui.onNodeWithText("Правила · ${game.title}").isDisplayed() }
            ui.onNodeWithText("Правила · ${game.title}").assertIsDisplayed()
            ui.onNodeWithText("Закрыть").performClick()
            ui.onNodeWithContentDescription("Назад").performClick()
        }
    }

    @Test fun guestCanOpenDiscoverySetNameJoinAndPlayAFullRound() {
        val host = Tournament("Ведущий", Games(FixedChance(0))) { 1_000L }
        RoomServer(host).use {
            catalogItem("LAN-турнир").performClick()
            ui.onNodeWithText("Ник игрока").assertIsDisplayed().performTextInput("Гость")
            ui.onNodeWithText("Комнаты в Wi‑Fi").performScrollTo().assertIsDisplayed()
            ui.onNodeWithText("IPv4 ведущего").performScrollTo().performTextInput("127.0.0.1")
            ui.onNodeWithText("Подключиться по IP").performScrollTo().performClick()
            ui.waitUntil(8_000) { ui.onAllNodesWithText("Гость · вы").fetchSemanticsNodes().isNotEmpty() }
            host.start()
            ui.waitUntil(8_000) {
                // The room poll is scheduled on Android's paused looper, outside Compose's frame clock.
                shadowOf(Looper.getMainLooper()).idleFor(750, TimeUnit.MILLISECONDS)
                ui.onAllNodesWithText("Slots").fetchSemanticsNodes().isNotEmpty()
            }
            ui.onNodeWithText("Кредиты матча").performScrollTo().performClick()
            ui.onNodeWithText("БАЛАНС МАТЧА").assertIsDisplayed()
            ui.onNodeWithText("Свободных слотов · 6 из 6").performScrollTo().assertIsDisplayed()
            ui.onNodeWithText("10 000").performScrollTo().performClick()
            ui.onNodeWithText("Получить фишки").performScrollTo().performClick()
            ui.waitUntil(8_000) {
                ui.onAllNodesWithText("Свободных слотов · 5 из 6").fetchSemanticsNodes().isNotEmpty() &&
                    ui.onAllNodesWithText("Погасить всё").fetchSemanticsNodes().isNotEmpty()
            }
            ui.onNodeWithText("11 000").performScrollTo().assertIsDisplayed()
            ui.onNodeWithText("Погасить всё").performScrollTo().performClick()
            ui.waitUntil(8_000) {
                ui.onAllNodesWithText("Свободных слотов · 6 из 6").fetchSemanticsNodes().isNotEmpty()
            }
            ui.onNodeWithText("1 000").performScrollTo().assertIsDisplayed()
            ui.onNodeWithContentDescription("Назад").performClick()
            ui.onNodeWithText("Slots").performScrollTo().performClick()
            ui.onNodeWithText("Крутить барабаны").assertIsDisplayed().performClick()
            ui.waitUntil(8_000) { ui.onAllNodesWithText("Линий с выплатой: 5 из 5").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("Крутить барабаны").performClick()
            ui.waitUntil(8_000) { ui.onAllNodesWithText("1 280 фишек").fetchSemanticsNodes().isNotEmpty() }
        }
    }

    @Test
    @Config(qualifiers = "w640dp-h320dp-land-mdpi")
    fun shortLandscapeScreenCanOpenRulesAtEndOfCatalog() {
        catalogItem("Dragon Tiger").assertIsDisplayed().performClick()
        ui.onNodeWithText("Правила").performScrollTo().assertIsDisplayed().performClick()
        ui.onNodeWithText("Правила · Dragon Tiger").assertIsDisplayed()
    }

    @Test fun practicePlaysWithoutChangingProfileAndResets() {
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[TableModel::class.java] }
        val before = ui.runOnIdle { model.profile }
        catalogItem("Тренировка").performClick()
        ui.onNodeWithText("Slots").performScrollTo().performClick()
        ui.onNodeWithText("Крутить барабаны").performClick()
        ui.waitUntil(8000) { ui.runOnIdle { model.practice.roundsPlayed == 1L } }
        ui.onNodeWithContentDescription("Назад").performClick()
        ui.onNodeWithText("Сбросить тренировку").performScrollTo().performClick()
        ui.onNodeWithText("Сбросить").performClick()
        ui.runOnIdle {
            assertEquals(Wallet("10000"), model.practice)
            assertEquals(before, model.profile)
        }
    }

    @Test fun favoritesAndJournalSurviveNavigation() {
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[TableModel::class.java] }
        val previous = ui.runOnIdle { model.profile }
        catalogItem("Slots").performClick()
        ui.onNodeWithContentDescription("Добавить в избранное").performClick()
        ui.onNodeWithText("Крутить барабаны").performClick()
        ui.waitUntil(8000) { ui.runOnIdle { model.profile.wallet.roundsPlayed == previous.wallet.roundsPlayed + 1 } }
        val expected = (previous.history.size + 1).coerceAtMost(50)
        ui.runOnIdle {
            assertEquals(expected, model.profile.history.size)
            assertEquals(Game.SLOTS, model.profile.history.first().game)
        }
        ui.onNodeWithContentDescription("Назад").performClick()
        catalogItem("Игры").assertIsDisplayed()
        ui.onNodeWithText("★ Избранное").performClick()
        catalogItem("Slots").assertIsDisplayed()
        ui.onNodeWithText("Roulette").assertDoesNotExist()
        catalogItem("Статистика").performClick()
        ui.onNodeWithText("Журнал раундов").performClick()
        ui.onNodeWithText("ИТОГ · РАУНДОВ $expected").assertIsDisplayed()
        ui.onNodeWithText("Подъём").performClick()
        val riseCount = ui.runOnIdle { model.profile.history.count { it.rise } }
        ui.onNodeWithText(if (riseCount == 0) "Нет раундов для выбранных условий."
            else "ИТОГ · РАУНДОВ $riseCount").assertIsDisplayed()
    }

    @Test fun missionShortcutReturnsToSameList() {
        catalogItem("Испытания").performClick()
        ui.onNodeWithTag("missions_list").performScrollToNode(hasText("Играть · Slots"))
        ui.onAllNodesWithText("Играть · Slots")[0].performClick()
        ui.onNodeWithText("Правила").assertIsDisplayed()
        ui.onNodeWithContentDescription("Назад").performClick()
        ui.onNodeWithTag("missions_list").assertIsDisplayed()
    }

    @Test fun liteGraphicsKeepsAllGameRoutesUsable() {
        ui.onNodeWithContentDescription("Настройки графики").performClick()
        ui.onNodeWithContentDescription("Лёгкий режим графики").performClick()
        ui.onNodeWithText("Готово").performClick()
        ui.runOnIdle { assertTrue(ViewModelProvider(ui.activity)[TableModel::class.java].liteMode) }
        for (game in Game.entries) {
            catalogItem(game.title).performClick()
            ui.onNodeWithText("Правила").assertIsDisplayed()
            ui.onNodeWithContentDescription("Назад").performClick()
        }
    }

    @Test fun careerUpgradeAndHallNavigationWorkOnSmallScreen() {
        ui.onNodeWithText("Меню ↓").performClick()
        catalogItem("Карьера · уровень 1").performClick()
        ui.onNodeWithText("Улучшить за 1 очко").performScrollTo().performClick()
        ui.waitUntil(8000) { ui.onAllNodesWithText("Зал 1/5 · +1 XP за раунд").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Slots").performScrollTo().performClick()
        ui.onNodeWithText("5 × 3").performScrollTo().performClick()
        ui.onNodeWithText("Активные линии · 20 из 20").performScrollTo().assertIsDisplayed()
        ui.onNodeWithContentDescription("Назад").performClick()
        ui.onNodeWithText("Карьера").assertIsDisplayed()
        ui.onNodeWithText("Неделя · до воскресенья").performScrollTo().assertIsDisplayed()
    }

    @Test fun settingsReachBackupAndPersistFps() {
        ui.onNodeWithContentDescription("Настройки графики").performClick()
        ui.onAllNodesWithText("30")[0].performScrollTo().performClick()
        ui.runOnIdle { assertEquals(30, ViewModelProvider(ui.activity)[TableModel::class.java].options.fps) }
        ui.onNodeWithText("Резервная копия").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Готово").performClick()
    }

    @Test fun firstGameAndLaunchAreVisibleWithoutScrolling() {
        ui.onNodeWithText("Slots").assertIsDisplayed().performClick()
        ui.onNodeWithText("Ставка · 10").assertIsDisplayed()
        ui.onNodeWithText("Крутить барабаны").assertIsDisplayed()
        ui.onNodeWithText("max").performScrollTo().performClick()
        ui.onNodeWithText("Крутить барабаны").assertIsDisplayed()
    }

    @Test fun personalRefillKeepsThePlayerAtTheTable() {
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[TableModel::class.java] }
        val balance = ui.runOnIdle { model.profile.wallet.balance }
        val game = ui.runOnIdle { if (model.profile.wallet.round(Game.MINES) == null) Game.MINES else Game.HILO }
        ui.runOnIdle { model.play(false, Move(game, amount = balance)) }
        ui.waitUntil(8000) { ui.runOnIdle { !model.savingPersonal } }
        val active = ui.runOnIdle {
            assertEquals("0", model.profile.wallet.balance)
            assertEquals(balance, model.profile.wallet.round(game)?.stake)
            model.profile.wallet.rounds
        }
        catalogItem("Slots").performClick()
        ui.onNodeWithText("Пополнить баланс").assertIsDisplayed().performClick()
        ui.onNodeWithText("Сколько добавить").performTextReplacement("250")
        ui.onNodeWithText("Пополнить").performClick()
        ui.waitUntil(8000) { ui.runOnIdle { model.profile.wallet.balance == "250" } }
        ui.onNodeWithText("Крутить барабаны").assertIsDisplayed()
        ui.runOnIdle { assertEquals(active, model.profile.wallet.rounds) }
    }
}
