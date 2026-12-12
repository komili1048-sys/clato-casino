package ru.scarlet.table

import org.junit.Assert.*
import org.junit.Test
import kotlinx.serialization.json.Json

internal class FixedChance(private val pick: Int = -1, private val fraction: Double = .7) : Chance {
    override fun int(bound: Int) = if (pick < 0) bound - 1 else pick % bound
    override fun fraction() = fraction
}

class GamesTest {
    private fun start(game: Game, pick: String = "", marks: List<Int> = emptyList(), engine: Games = Games(FixedChance())) =
        engine.play(Wallet(), Move(game, amount = "10", pick = pick, marks = marks), 1000)

    private fun dealt(vararg opening: Int, deckSize: Int = 52): Games {
        val deck = (0 until deckSize).toMutableList()
        val ordered = opening.toList() + deck.filter { it !in opening }
        val swaps = (deck.lastIndex downTo 1).map { i ->
            val index = deck.indexOf(ordered[i])
            java.util.Collections.swap(deck, i, index)
            index
        }.iterator()
        return Games(object : Chance {
            override fun int(bound: Int) = swaps.next()
            override fun fraction() = error("Only the deck determines the result")
        })
    }

    private fun check(result: Wallet, paid: String, expectedBalance: String = (990 + paid.toLong()).toString()) {
        assertTrue(result.rounds.isEmpty())
        assertEquals(paid, result.outcomes.firstOrNull()?.paid)
        assertEquals(expectedBalance, result.balance)
    }

    @Test fun slots() {
        val game = Games(FixedChance(0))
        check(start(Game.SLOTS, engine = game), "750", "1700")
        check(start(Game.SLOTS), "200", "1150")
    }

    @Test fun slotsAndPlinkoPayoutsMatchAllPossiblePaths() {
        fun sequence(vararg stops: Int) = Games(object : Chance {
            private val pending = stops.iterator()
            override fun int(bound: Int) = pending.nextInt().also { assertTrue(it in 0 until bound) }
            override fun fraction(): Double = error("Unused")
        })
        val slotsReturn = (0..4).sumOf { left ->
            (0..4).sumOf { middle ->
                (0..4).sumOf { right ->
                    val line = listOf(left, middle, right)
                    val stops = IntArray(9) { line[it % 3] }
                    start(Game.SLOTS, engine = sequence(*stops)).outcome(Game.SLOTS)!!.paid.toInt()
                }
            }
        }
        assertEquals(6150, slotsReturn)
        val plinkoReturn = (0..255).sumOf { path ->
            val steps = IntArray(8) { (path shr it) and 1 }
            start(Game.PLINKO, engine = sequence(*steps)).outcome(Game.PLINKO)!!.paid.toInt()
        }
        assertEquals(2452, plinkoReturn)
    }

    @Test fun plinkoRiskTradesMoreFrequentBreakEvenForAHighPayout() {
        for ((risk, expected) in mapOf(DrawRisk.BALANCED to Triple(186, 300, 24870),
            DrawRisk.RISKY to Triple(74, 860, 24860))) {
            val payouts = (0..255).map { pattern ->
                val game = Games(object : Chance {
                    private var step = 0
                    override fun int(bound: Int) = (pattern shr step++) and 1
                    override fun fraction() = error("Unused")
                })
                val move = Move(Game.PLINKO, amount = "100", pick = risk.key, marks = listOf(1))
                val outcome = game.play(Wallet(), move, 1000).outcome(Game.PLINKO)!!
                assertEquals(risk.key, outcome.pick)
                outcome.paid.toInt()
            }
            assertEquals(expected.first, payouts.count { it >= 100 })
            assertEquals(expected.second, payouts.maxOrNull())
            assertEquals(expected.third, payouts.sum())
        }
    }

    @Test fun slotsPaysEachDiagonalEvenWhenAllHorizontalLinesLose() {
        val grids = listOf(
            listOf(0, 1, 2, 3, 0, 4, 1, 2, 0),
            listOf(1, 2, 0, 3, 0, 4, 0, 3, 2)
        )
        for ((i, grid) in grids.withIndex()) {
            val stops = grid.iterator()
            val game = Games(object : Chance {
                override fun int(bound: Int) = stops.next()
                override fun fraction() = error("Unused")
            })
            val result = start(Game.SLOTS, engine = game)
            check(result, "150", "1100")
            val outcome = result.outcome(Game.SLOTS)!!
            assertEquals("50", outcome.stake)
            assertEquals(grid, outcome.visual)
            assertTrue(outcome.description.contains("Линий с выплатой: 1 из 5"))
            assertTrue(outcome.description.lines()[4 + i].endsWith("15×"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Games(FixedChance(0)).play(Wallet("49"), Move(Game.SLOTS, amount = "10"), 1000)
        }
    }

    @Test fun slotsRoundsOnlyAfterAddingReturnsAcrossPaylines() {
        val stops = listOf(0, 0, 1, 2, 2, 3, 4, 1, 3).iterator()
        val game = Games(object : Chance {
            override fun int(bound: Int) = stops.next()
            override fun fraction() = error("Unused")
        })
        val result = game.play(Wallet(), Move(Game.SLOTS, amount = "1"), 1000)
        check(result, "3", "998")
        val outcome = result.outcome(Game.SLOTS)!!
        assertEquals("5", outcome.stake)
        assertEquals(1, outcome.payoutRevision)
        assertEquals("50", slotLineMultiplier(listOf(0, 0, 0), historical = true).toPlainString())
    }

    @Test fun crashTrajectoryVariesBetweenFlightsAndCanBeRecreated() {
        val a = FlightTrajectory(123)
        val b = FlightTrajectory(456)
        val recreated = FlightTrajectory(123)
        fun trace(flight: FlightTrajectory) = (0..200).map { flight.heightAt(it * .05f) }
        val first = trace(a)
        assertNotEquals(first, trace(b))
        recreated.heightAt(12f)
        assertEquals(first, trace(recreated))
        assertTrue(first.all { it in 20f..100f })
        assertTrue(first.zipWithNext().any { (from, to) -> to - from > 2f })
        assertTrue(first.zipWithNext().any { (from, to) -> from - to > 2f })
        val game = Games(FixedChance())
        val wallet = start(Game.CRASH, engine = game)
        val round = wallet.round(Game.CRASH)!!
        assertNotNull(round.flightSeed)
        val cash = game.play(wallet, Move(Game.CRASH, "cash"), 2000)
        assertEquals(listOf(round.trajectorySeed), cash.outcome(Game.CRASH)!!.marks)
    }

    @Test fun roulette() {
        check(start(Game.ROULETTE, "36"), "360")
        for (pick in listOf("red", "even", "high")) check(start(Game.ROULETTE, pick), "20")
        for (pick in listOf("black", "odd", "low")) check(start(Game.ROULETTE, pick), "0")
        val zero = Games(FixedChance(0))
        check(start(Game.ROULETTE, "0", engine = zero), "360")
        check(start(Game.ROULETTE, "even", engine = zero), "0")
    }

    @Test fun rouletteDozensAndColumnsEachCoverExactlyTwelveNonzeroNumbers() {
        for (pick in listOf("dozen1", "dozen2", "dozen3", "column1", "column2", "column3")) {
            val outcomes = (0..36).map { n ->
                start(Game.ROULETTE, pick, engine = Games(FixedChance(n))).outcome(Game.ROULETTE)!!
            }
            assertEquals("0", outcomes.first().paid)
            assertEquals(12, outcomes.count { it.paid == "30" })
            assertTrue(outcomes.all { it.pick == pick && it.stake == "10" })
        }
    }

    @Test fun blackjack() {
        val game = Games(FixedChance())
        val round = start(Game.BLACKJACK, engine = game)
        assertEquals(14, blackjackTotal(round.round(Game.BLACKJACK)!!.cards))
        check(game.play(round, Move(Game.BLACKJACK, "stand"), 1001), "0")
        val doubled = game.play(round, Move(Game.BLACKJACK, "double"), 1001)
        check(doubled, "20", "1000")
        assertEquals("20", doubled.outcome(Game.BLACKJACK)!!.stake)
        assertEquals(listOf(3, 4), doubled.outcome(Game.BLACKJACK)!!.hands.map { it.cards.size })
        assertNotNull(game.play(round, Move(Game.BLACKJACK, "hit"), 1001).round(Game.BLACKJACK))
    }

    @Test fun blackjackDistinguishesNaturalsDrawnTwentyOneAndSoftSeventeen() {
        check(start(Game.BLACKJACK, engine = dealt(0, 8, 9, 6)), "25")
        check(start(Game.BLACKJACK, engine = dealt(0, 13, 9, 22)), "10")

        val soft = dealt(0, 13, 5, 18, 2)
        val push = soft.play(start(Game.BLACKJACK, engine = soft), Move(Game.BLACKJACK, "stand"), 1010)
        check(push, "10")
        assertEquals(2, push.outcome(Game.BLACKJACK)!!.hands[1].cards.size)

        val hit = dealt(8, 9, 4, 7, 6)
        val won = hit.play(start(Game.BLACKJACK, engine = hit), Move(Game.BLACKJACK, "hit"), 1010)
        check(won, "20")
        assertEquals("21", won.outcome(Game.BLACKJACK)!!.hands[0].value)
    }

    @Test fun multiPlinkoChargesEveryBallAndRoundsEachReturnSeparately() {
        val game = Games(FixedChance(0))
        val result = game.play(Wallet(), Move(Game.PLINKO, amount = "3", marks = listOf(20)), 1000)
        check(result, "180", "1120")
        val outcome = result.outcome(Game.PLINKO)!!
        assertEquals("60", outcome.stake)
        assertEquals(20, outcome.visual.chunked(PLINKO_PATH_SIZE).size)
        assertThrows(IllegalArgumentException::class.java) {
            game.play(Wallet("59"), Move(Game.PLINKO, amount = "3", marks = listOf(20)), 1000)
        }
        assertThrows(IllegalArgumentException::class.java) {
            game.play(Wallet(), Move(Game.PLINKO, amount = "3", marks = listOf(21)), 1000)
        }

        val paths = List(2) { listOf(1, 0, 1, 0, 1, 0, 1, 0) }.flatten().iterator()
        val middle = Games(object : Chance {
            override fun int(bound: Int) = paths.next()
            override fun fraction() = error("Unused")
        })
        val rounded = middle.play(Wallet(), Move(Game.PLINKO, amount = "2", marks = listOf(2)), 1000)
        check(rounded, "0", "996")
    }

    @Test fun baccaratThirdCard() {
        val outcome = start(Game.BACCARAT, "Player")
        check(outcome, "20")
        assertTrue(outcome.outcome(Game.BACCARAT)!!.description.contains("9:6"))
        assertEquals(5, outcome.outcome(Game.BACCARAT)!!.visual.size)
        assertEquals(listOf("9", "6"), outcome.outcome(Game.BACCARAT)!!.hands.map { it.value })
    }

    @Test fun baccaratNaturalTieReturnsSideBetsAndBankerStandsAgainstAnEight() {
        for ((pick, paid) in listOf("Player" to "10", "Banker" to "10", "Tie" to "90")) {
            val natural = start(Game.BACCARAT, pick, engine = dealt(0, 13, 6, 19, deckSize = 416))
            check(natural, paid)
            assertEquals(listOf(2, 2), natural.outcome(Game.BACCARAT)!!.hands.map { it.cards.size })
        }
        val banker = start(Game.BACCARAT, "Banker", engine = dealt(0, 1, 13, 26, 7, 6, deckSize = 416))
        check(banker, "19")
        assertEquals(listOf(3, 2), banker.outcome(Game.BACCARAT)!!.hands.map { it.cards.size })
        assertEquals(listOf("0", "3"), banker.outcome(Game.BACCARAT)!!.hands.map { it.value })
    }

    @Test fun crashCashAndExpiry() {
        val game = Games(FixedChance())
        val round = start(Game.CRASH, engine = game)
        val cash = game.play(round, Move(Game.CRASH, "cash"), 6000)
        check(cash, "27")
        assertEquals(listOf(271), cash.outcome(Game.CRASH)!!.visual)
        val expired = game.play(round, Move(Game.CRASH, "cash"), 8000)
        check(expired, "0")
        assertEquals(listOf(323), expired.outcome(Game.CRASH)!!.visual)
        assertEquals(game.tick(round, 8000), game.tick(game.tick(round, 8000), 9000))
        check(start(Game.CRASH, engine = Games(FixedChance(fraction = 0.0))), "0")
    }

    @Test fun autoCrashSettlesAtTheTargetEvenIfObservedAfterTheCrash() {
        val game = Games(FixedChance())
        val flying = start(Game.CRASH, "2,00", engine = game)
        val restored = Json.decodeFromString<Wallet>(Json.encodeToString(Wallet.serializer(), flying))
        val round = restored.round(Game.CRASH)!!
        assertEquals(200, round.autoCashAt)
        assertFalse(flightSettles(round, 4465))
        assertTrue(flightSettles(round, 4466))
        assertEquals(restored, game.tick(restored, 4465))

        val result = game.tick(restored, 8000)
        check(result, "20")
        val outcome = result.outcome(Game.CRASH)!!
        assertEquals(CRASH_AUTO_PICK, outcome.pick)
        assertEquals(listOf(200), outcome.visual)
        assertEquals(listOf(round.trajectorySeed), outcome.marks)
        assertEquals(result, game.tick(restored, 4466))
        assertEquals(result, game.play(restored, Move(Game.CRASH, "cash"), 8000))
        assertEquals(result, game.play(result, Move(Game.CRASH, "cash"), 9000))
    }

    @Test fun crashWinsATieAndManualCashCanBeatTheAutomaticTarget() {
        val game = Games(FixedChance())
        val automatic = start(Game.CRASH, "2.00", engine = game)
        val early = game.play(automatic, Move(Game.CRASH, "cash"), 2000)
        check(early, "12")
        assertEquals("", early.outcome(Game.CRASH)!!.pick)

        for (target in listOf("3,23", "4", "99,99")) {
            val flying = start(Game.CRASH, target, engine = game)
            assertEquals(323, flying.round(Game.CRASH)!!.crashAt)
            val loss = game.tick(flying, 8000)
            check(loss, "0")
            assertEquals(listOf(323), loss.outcome(Game.CRASH)!!.visual)
        }
        for (invalid in listOf("1,00", "100", "100.01", "2.001", "два")) {
            assertThrows(IllegalArgumentException::class.java) {
                start(Game.CRASH, invalid, engine = game)
            }
        }
        assertEquals(101, parseAutoCashTarget(" 1,01 "))
        assertEquals(9999, parseAutoCashTarget("99,99"))
    }

    @Test fun maximumAutomaticCrashTargetCanPayEvenWhenBothEventsShareAMillisecond() {
        val game = Games(FixedChance(fraction = .999))
        val flying = start(Game.CRASH, "99,99", engine = game)
        val round = flying.round(Game.CRASH)!!
        assertEquals(10000, round.crashAt)
        assertFalse(flightSettles(round, 24025))
        assertTrue(flightEnds(round, 24026))
        val result = game.tick(flying, 24026)
        check(result, "999")
        assertEquals(listOf(9999), result.outcome(Game.CRASH)!!.visual)
    }

    @Test fun previouslySavedCrashRoundsKeepManualCashout() {
        val oldWallet = Json.decodeFromString<Wallet>(
            """{"balance":"990","rounds":[{"game":"CRASH","stake":"10","started":1000,"crashAt":323}]}"""
        )
        val game = Games(FixedChance())
        assertNull(oldWallet.round(Game.CRASH)!!.autoCashAt)
        assertEquals(oldWallet, game.tick(oldWallet, 4466))
        check(game.play(oldWallet, Move(Game.CRASH, "cash"), 4466), "20")
    }

    @Test fun tournamentPaysAutoCashBeforeButNotOnItsDeadline() {
        var now = 0L
        val host = Tournament("Ведущий", Games(FixedChance())) { now }
        val guest = "00000000-0000-0000-0000-000000000001"
        assertNotNull(host.handle(Request(JOIN_ROOM, "Гость", guest)).view)
        host.configure(1, "1000")
        val deadline = host.start().deadline
        val flight = Move(Game.CRASH, amount = "10", pick = "2")
        now = deadline - 3467
        assertNull(host.handle(Request("move", token = host.hostToken, sequence = 1, move = flight)).error)
        now++
        val active = host.handle(Request("move", token = guest, sequence = 1, move = flight))
        assertNull(active.error)
        assertEquals(200, active.view?.wallet?.round(Game.CRASH)?.autoCashAt)

        now = deadline + 10000
        val before = host.handle(Request("poll", token = host.hostToken)).view!!.wallet!!
        val at = host.handle(Request("poll", token = guest)).view!!.wallet!!
        check(before, "20")
        check(at, "10")
        assertTrue(at.outcome(Game.CRASH)!!.cancelled)
    }

    @Test fun plinko() {
        val result = start(Game.PLINKO)
        check(result, "30")
        assertEquals((0..8).toList(), result.outcomes.first().visual)
    }

    @Test fun mines() {
        val game = Games(FixedChance())
        val round = start(Game.MINES, engine = game)
        val safe = game.play(round, Move(Game.MINES, "reveal", marks = listOf(3)), 1001)
        assertThrows(IllegalArgumentException::class.java) { game.play(safe, Move(Game.MINES, "reveal", marks = listOf(3)), 1002) }
        val cash = game.play(safe, Move(Game.MINES, "cash"), 1002)
        check(cash, "11")
        assertEquals(listOf(3), cash.outcome(Game.MINES)!!.marks)
        val loss = game.play(safe, Move(Game.MINES, "reveal", marks = listOf(0)), 1003)
        check(loss, "0")
        assertEquals(0, loss.outcome(Game.MINES)!!.failureCell)
        assertEquals(listOf(3), loss.outcome(Game.MINES)!!.marks)
    }

    @Test fun minesAutomaticallyPaysAfterAllSafeCellsIncludingLast() {
        val game = Games(FixedChance())
        val result = (3..24).fold(start(Game.MINES, engine = game)) { wallet, cell ->
            game.play(wallet, Move(Game.MINES, "reveal", marks = listOf(cell)), 1000L + cell)
        }
        check(result, "22310")
        assertEquals((3..24).toList(), result.outcome(Game.MINES)!!.marks)
    }

    @Test fun minesKeepsChosenDifficultyAfterSerializationAndSettlesTheLastSafeCell() {
        val game = Games(FixedChance())
        val easy = game.play(Wallet(), Move(Game.MINES, amount = "100", marks = listOf(1)), 1000)
        val restored = Json.decodeFromString<Wallet>(Json.encodeToString(Wallet.serializer(), easy))
        assertEquals(1, restored.round(Game.MINES)!!.mineCount)
        assertEquals(listOf(0), restored.round(Game.MINES)!!.deck)
        val first = game.play(restored, Move(Game.MINES, "reveal", marks = listOf(1)), 1001)
        check(game.play(first, Move(Game.MINES, "cash"), 1002), "101", "1001")
        val completed = (2 until MINE_BOARD_SIZE).fold(first) { wallet, cell ->
            game.play(wallet, Move(Game.MINES, "reveal", marks = listOf(cell)), 1002L + cell)
        }
        check(completed, "2425", "3325")
        assertEquals(24, completed.outcome(Game.MINES)!!.marks.size)

        val medium = start(Game.MINES, marks = listOf(2), engine = game)
        assertEquals(listOf(0, 1), medium.round(Game.MINES)!!.deck)
        for (marks in listOf(listOf(0), listOf(25), listOf(1, 2))) {
            assertThrows(IllegalArgumentException::class.java) { start(Game.MINES, marks = marks, engine = game) }
        }
    }

    @Test fun dice() {
        val game = Games(FixedChance(0))
        check(start(Game.DICE, "under", listOf(50), game), "19")
        check(start(Game.DICE, "under", listOf(2), Games(FixedChance(1))), "0")
        check(start(Game.DICE, "over", listOf(99)), "970")
    }

    @Test fun diceCorrectGuessesNeverLoseChipsIncludingTheEasiestThresholds() {
        for ((side, threshold) in listOf("over" to 2, "under" to 99, "over" to 50, "under" to 50)) {
            val winning = diceWinningNumbers(side, threshold)
            val payout = dicePayout("10".bi(), winning).toString()
            val results = (1..100).map { roll ->
                start(Game.DICE, side, listOf(threshold), Games(FixedChance(roll - 1))).outcome(Game.DICE)!!
            }
            assertEquals(winning, results.count { it.paid == payout })
            assertEquals("0", results[threshold - 1].paid)
            assertTrue(results.all { it.paid == "0" || it.paid.bi() >= "10".bi() })
            if (winning == 98) {
                assertEquals("10", payout)
                assertEquals("1.00", diceWinMultiplier(winning).toPlainString())
            }
        }
    }

    @Test fun pokerCompletesFourStreetsAndConservesStacks() {
        val game = Games(FixedChance())
        var wallet = start(Game.POKER, engine = game)
        val streets = linkedSetOf<Int>()
        repeat(25) {
            val table = wallet.round(Game.POKER)?.poker ?: return@repeat
            streets.add(table.visible)
            wallet = game.play(wallet, Move(Game.POKER, if (table.toCall() > zero) "call" else "check"), 2000)
        }
        assertEquals(setOf(0, 3, 4, 5), streets)
        check(wallet, "31")

        val flop = Poker.start("10".bi(), (0..51).toList())
        val shoved = Poker.act(flop, Move(Game.POKER, "allin"))
        assertTrue(shoved.done)
        assertEquals("45".bi(), shoved.seats.fold(zero) { sum, seat -> sum + seat.stack.bi() })
    }

    @Test fun pokerSidePotsAndTies() {
        val board = listOf(8, 9, 10, 11, 12)
        val royal = listOf(0, 14)
        val equal = listOf(13, 15)
        val other = listOf(3, 17)
        val table = PokerTable(
            listOf(PokerSeat("0", royal, total = "5"),
                PokerSeat("0", equal, total = "10"),
                PokerSeat("0", other, total = "10"),
                PokerSeat("0", listOf(24, 25), folded = true, total = "10")),
            board, "2", visible = 5)
        assertEquals(listOf("20", "8", "7", "0"), Poker.settle(table).seats.map { it.stack })

        val boardRoyal = listOf(0, 9, 10, 11, 12)
        val shared = table.copy(board = boardRoyal,
            seats = table.seats.mapIndexed { i, s -> s.copy(hole = listOf(13 + i, 26 + i)) })
        val settled = Poker.settle(shared)
        assertEquals(listOf("7", "15", "13", "0"), settled.seats.map { it.stack })
        assertEquals(listOf("Вы", "Бот 1", "Бот 2"), Poker.resultHands(settled).map { it.title })
        assertTrue(Poker.resultHands(settled).all { it.value == "Роял-флеш" })
        assertTrue(handValue(boardRoyal) > handValue(listOf(0, 13, 26, 39, 1)))
    }

    @Test fun pokerShortAllInsReopenRaisingOnlyAfterCumulativelyReachingTheMinimum() {
        val table = PokerTable(
            listOf(PokerSeat("400", listOf(0, 13), street = "100", total = "100", actedAt = "100"),
                PokerSeat("0", listOf(1, 14), street = "130", total = "130", actedAt = "130"),
                PokerSeat("0", listOf(2, 15), street = "160", total = "160", actedAt = "160"),
                PokerSeat("400", listOf(3, 16), street = "100", total = "100")),
            listOf(4, 5, 6, 7, 8), blind = "50", visible = 3, raiseSize = "50", pending = listOf(0, 3)
        )
        assertFalse(table.copy(price = "130").canRaise())
        val reopened = table.copy(price = "160")
        assertTrue(reopened.canRaise())
        assertEquals("210".bi(), reopened.minTarget())
        assertThrows(IllegalArgumentException::class.java) {
            Poker.act(reopened, Move(Game.POKER, "raise", amount = "209"))
        }
    }

    @Test fun wheelPaysOnSevenSectorsAndImprovesTheStakeOnFour() {
        val paid = wheelPayouts.indices.map { index ->
            start(Game.WHEEL, engine = Games(FixedChance(index))).outcome(Game.WHEEL)!!.paid.toInt()
        }
        assertEquals(7, paid.count { it > 0 })
        assertEquals(4, paid.count { it > 10 })
        assertEquals(78, paid.sum())
    }
    @Test fun riskyWheelReturnsTheSameAverageWithMoreBlankSectors() {
        val paid = wheelPayouts.indices.map { index ->
            val outcome = start(Game.WHEEL, pick = DrawRisk.RISKY.key, engine = Games(FixedChance(index)))
                .outcome(Game.WHEEL)!!
            assertEquals(DrawRisk.RISKY.key, outcome.pick)
            outcome.paid.toInt()
        }
        assertEquals(4, paid.count { it == 0 })
        assertEquals(3, paid.count { it >= 10 })
        assertEquals(40, paid.maxOrNull())
        assertEquals(78, paid.sum())
        for (game in listOf(Game.WHEEL, Game.PLINKO)) {
            assertThrows(IllegalArgumentException::class.java) { start(game, pick = "unknown") }
        }
    }

    @Test fun keno() {
        val jackpot = start(Game.KENO, marks = (1..5).toList())
        check(jackpot, "300")
        val selected = listOf(2, 3, 4, 5, 20)
        val fourHits = start(Game.KENO, marks = selected)
        check(fourHits, "100")
        assertEquals(selected, fourHits.outcome(Game.KENO)!!.marks)
        assertEquals((1..6).toList(), fourHits.outcome(Game.KENO)!!.visual)

        fun combinations(n: Int, k: Int) = (1..k).fold(1) { value, i -> value * (n - i + 1) / i }
        val weightedPaid = (0..5).sumOf { hits ->
            val picked = (1..hits).toList() + (7..(11 - hits)).toList()
            val paid = start(Game.KENO, marks = picked).outcome(Game.KENO)!!.paid.toInt()
            if (hits == 1) assertEquals(4, paid)
            if (hits == 2) assertEquals(11, paid)
            paid * combinations(5, hits) * combinations(15, 6 - hits)
        }
        assertEquals(376410, weightedPaid)
    }

    @Test fun hilo() {
        val game = Games(FixedChance())
        check(game.play(start(Game.HILO, engine = game), Move(Game.HILO, "lower"), 2000), "10")
        assertThrows(IllegalArgumentException::class.java) {
            game.play(start(Game.HILO, engine = game), Move(Game.HILO, "higher"), 2000)
        }
        val tied = Wallet("990", rounds = listOf(Round(Game.HILO, "10", cards = listOf(0), deck = listOf(13))))
        check(game.play(tied, Move(Game.HILO, "lower"), 2000), "10")
    }

    @Test fun limbo() {
        check(start(Game.LIMBO, "2,00"), "20")
        check(start(Game.LIMBO, "4"), "0")
        check(start(Game.LIMBO, " 100 ", engine = Games(FixedChance(fraction = .999))), "1000")
    }

    @Test fun dragonTiger() {
        check(start(Game.DRAGON, "Tiger"), "20")
        check(start(Game.DRAGON, "Tie"), "0")
        check(start(Game.DRAGON, "Tie", engine = dealt(0, 13)), "160")
        check(start(Game.DRAGON, "Dragon", engine = dealt(0, 13)), "0")
    }

    @Test fun validatesStakeAndDoesNotStartOverOpenRound() {
        val game = Games(FixedChance())
        for (amount in listOf("0", "-1", "1.5", "1001")) assertThrows(IllegalArgumentException::class.java) {
            game.play(Wallet(), Move(Game.SLOTS, amount = amount), 1000)
        }
        assertThrows(IllegalArgumentException::class.java) {
            game.play(start(Game.MINES), Move(Game.MINES, amount = "1"), 1001)
        }
    }

    @Test fun earlierWalletKeepsCompletedAndPendingRounds() {
        val old = Json.decodeFromString<Wallet>(
            """{"balance":"1005","rounds":[{"game":"MINES","stake":"5","deck":[0,1,2],"selected":[3]}],
                "outcomes":[{"game":"DICE","description":"18","paid":"20","visual":[18],"number":3}],"roundsPlayed":3}"""
        )
        val dice = old.outcome(Game.DICE)!!
        assertEquals(listOf(18), dice.visual)
        assertEquals("", dice.stake)
        assertTrue(dice.hands.isEmpty())

        assertEquals(3, old.round(Game.MINES)!!.mineCount)
        val settled = Games(FixedChance()).play(old, Move(Game.MINES, "cash"), 5000)
        assertEquals("1010", settled.balance)
        assertEquals(dice, settled.outcome(Game.DICE))
        assertEquals(listOf(3), settled.outcome(Game.MINES)!!.marks)
    }
}
